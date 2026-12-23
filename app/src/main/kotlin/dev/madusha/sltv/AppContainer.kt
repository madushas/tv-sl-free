package dev.madusha.sltv

import android.app.Application
import dev.madusha.sltv.core.auth.AuthRepository
import dev.madusha.sltv.core.auth.SessionManager
import dev.madusha.sltv.core.auth.TokenStore
import dev.madusha.sltv.core.data.AccountRepository
import dev.madusha.sltv.core.data.ChannelRepository
import dev.madusha.sltv.core.data.ChannelSource
import dev.madusha.sltv.core.data.EpgSource
import dev.madusha.sltv.core.data.NowInfo
import dev.madusha.sltv.core.provider.PreviewChannelMapping
import dev.madusha.sltv.core.provider.PreviewChannelsPublisher
import dev.madusha.sltv.core.provider.ProviderStore
import dev.madusha.sltv.core.provider.TvProvider
import dev.madusha.sltv.core.provider.WatchNextPublisher
import dev.madusha.sltv.core.provider.peo.PeoAccountStore
import dev.madusha.sltv.core.provider.peo.PeoApiConfig
import dev.madusha.sltv.core.provider.peo.PeoChannelRepository
import dev.madusha.sltv.core.provider.peo.PeoClients
import dev.madusha.sltv.core.provider.peo.PeoEpgRepository
import dev.madusha.sltv.core.data.EpgRepository
import dev.madusha.sltv.core.data.FavoritesRepository
import dev.madusha.sltv.core.data.ChannelOrderRepository
import dev.madusha.sltv.core.data.StreamHealthRepository
import dev.madusha.sltv.core.data.HiddenRepository
import dev.madusha.sltv.core.data.ReminderStore
import dev.madusha.sltv.core.data.StorageManager
import dev.madusha.sltv.core.db.AppDatabase
import dev.madusha.sltv.core.reminder.ReminderWatcher
import dev.madusha.sltv.core.tv.input.TvInputSync
import dev.madusha.sltv.core.util.ticker
import dev.madusha.sltv.core.network.ApiClient
import dev.madusha.sltv.core.network.ApiConfig
import dev.madusha.sltv.core.network.AuthInterceptor
import dev.madusha.sltv.core.network.CacheControlInterceptor
import dev.madusha.sltv.core.network.ConnectivityObserver
import dev.madusha.sltv.core.network.DiagnosticsStore
import dev.madusha.sltv.core.network.HostFailoverInterceptor
import dev.madusha.sltv.core.network.ImmutableImageInterceptor
import dev.madusha.sltv.core.network.ResilientDns
import dev.madusha.sltv.core.network.TokenAuthenticator
import dev.madusha.sltv.core.network.UserAgentInterceptor
import dev.madusha.sltv.core.parental.ParentalRepository
import dev.madusha.sltv.core.prefs.SettingsRepository
import java.io.File
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import okhttp3.Cache
import okhttp3.OkHttpClient

/** Hand-rolled DI: everything lazy, one OkHttp connection pool shared by API, Coil and Media3. */
class AppContainer(val app: Application, val provider: TvProvider) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true // LoginRequest's constant device_* fields must be sent
        explicitNulls = false
        coerceInputValues = true
    }

    val diagnostics = DiagnosticsStore()
    val baseUrlForDiagnostics get() = ApiConfig.BASE
    val tokenStore by lazy { TokenStore(app) }
    val settings by lazy { SettingsRepository(app) }
    val connectivity by lazy { ConnectivityObserver(app) }
    val database by lazy { AppDatabase.create(app) }

    /** No auth headers: safe to hand to Coil (logos) and Media3 (pre-signed CDN URLs, licence server). */
    val baseHttp: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(ResilientDns(PINNED_HOSTS))
            .addInterceptor(UserAgentInterceptor(userAgent))
            .addInterceptor(HostFailoverInterceptor(ApiConfig.HOSTS))
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    private companion object {
        /** VERIFIED cluster IPs (curl --resolve replays): any of these serves every API host. */
        val PINNED_HOSTS = mapOf(
            "api1.viu.lk" to listOf(InetAddress.getByName("123.231.2.134")),
            "api2.viu.lk" to listOf(InetAddress.getByName("123.231.2.135")),
            "api3.viu.lk" to listOf(InetAddress.getByName("123.231.2.136")),
        )
    }

    /**
     * Real-Android-TV-shaped UA (Dalvik + device model) rather than a synthetic app UA.
     * Defensive only — the middleware currently doesn't check User-Agent (verified by
     * replaying every endpoint with curl's default UA).
     */
    private val userAgent: String =
        "Dalvik/2.1.0 (Linux; U; Android ${android.os.Build.VERSION.RELEASE}; " +
            "${android.os.Build.MODEL} Build/${android.os.Build.ID})"

    private val anonApi by lazy {
        ApiClient(baseHttp.newBuilder().callTimeout(20, TimeUnit.SECONDS).build(), json, ApiConfig.BASE, diagnostics)
    }
    /** §7.1: 100 MB disk cache on the API client ONLY — never on the video client (segments are huge/live). */
    val httpCache: Cache by lazy { Cache(File(app.cacheDir, "http"), 100L * 1024 * 1024) }

    /** Coil's client: same pool/DNS, plus 30-day immutable caching for content-addressed images. */
    val imageHttp: OkHttpClient by lazy {
        baseHttp.newBuilder().addNetworkInterceptor(ImmutableImageInterceptor()).build()
    }

    val authRepository by lazy { AuthRepository(anonApi, tokenStore, database, json, onAccountCleared = { storage.clearHttpOnly() }) }
    val sessionManager by lazy {
        SessionManager(tokenStore, { authRepository.refresh(it) }, { authRepository.silentLogin() })
    }

    private val api by lazy {
        val client = baseHttp.newBuilder()
            .cache(httpCache)
            .addInterceptor(AuthInterceptor(tokenStore))
            .addNetworkInterceptor(CacheControlInterceptor())
            .authenticator(TokenAuthenticator(sessionManager))
            .callTimeout(20, TimeUnit.SECONDS)
            .build()
        ApiClient(client, json, ApiConfig.BASE, diagnostics)
    }

    /** PEO TV's catalogue/guide clients (built only when that provider is active). */
    /** The user's PEO TV account session (tokens only). Present in every mode so the Sources screen can show its state. */
    val peoAccount by lazy { PeoAccountStore(app) }
    val peo by lazy {
        val account = if (provider.usesPeoAccount) peoAccount else null
        PeoClients(
            baseHttp, httpCache, json, diagnostics, ProviderStore.peoDeviceId(app),
            if (account != null) PeoApiConfig.WEB_UA else "FreeTV-Android/${BuildConfig.VERSION_NAME}",
            account,
        )
    }

    // The ONLY place that knows which backend is active; screens see ChannelSource / EpgSource.
    val channels: ChannelSource by lazy {
        when (provider) {
            TvProvider.DIALOG -> ChannelRepository(api, tokenStore, database, settings, appScope)
            TvProvider.PEO_PUBLIC, TvProvider.PEO_ACCOUNT -> PeoChannelRepository(peo, app.filesDir, database, json, appScope)
        }
    }
    val epg: EpgSource by lazy {
        when (provider) {
            TvProvider.DIALOG -> EpgRepository(api, database, diagnostics)
            TvProvider.PEO_PUBLIC, TvProvider.PEO_ACCOUNT -> PeoEpgRepository(peo, channels, database, diagnostics)
        }
    }
    /** The one "airing now" query: Live's cards and the player's banner share it instead of each collecting their own. */
    val airingNow: StateFlow<Map<Long, NowInfo>> by lazy {
        // stateIn, not shareIn: both consumers read it as a StateFlow with an empty initial value.
        epg.airingNow().stateIn(appScope, SharingStarted.WhileSubscribed(5_000), emptyMap())
    }
    val favorites by lazy { FavoritesRepository(database.favoriteDao()) }
    val hidden by lazy { HiddenRepository(database.hiddenDao()) }
    val channelOrder by lazy { ChannelOrderRepository(database) }
    val health by lazy { StreamHealthRepository(database.channelHealthDao()) }
    val reminders by lazy { ReminderStore(database.reminderDao()) }
    val reminderWatcher by lazy { ReminderWatcher(app, reminders, appScope) }
    val account by lazy { AccountRepository(api, tokenStore) }
    val parental by lazy { ParentalRepository(database, api, settings) }
    val storage by lazy { StorageManager(app, httpCache, database, settings) }

    /** Per-account data shared by both engines: cached API responses plus guide/lineup rows. */
    suspend fun wipeAccountData() {
        database.channelDao().clear()
        database.epgDao().clear()
        storage.clearHttpOnly()
    }
    val watchNext by lazy { WatchNextPublisher(app, appScope) }
    val previewChannels by lazy { PreviewChannelsPublisher(app, appScope) }
    val tvInputSync by lazy { TvInputSync(app, this) }

    /**
     * Keeps the launcher's TV SL Free preview row in step with the lineup. The Watch Next toggle
     * governs every TV-provider write, so opting out clears the row too, and an empty lineup
     * (signed out, account data wiped) clears it as well.
     */
    fun startPreviewChannels() {
        appScope.launch {
            combine(
                channels.channels,
                settings.settings.map { it.watchNextEnabled }.distinctUntilChanged(),
            ) { lineup, enabled -> lineup to enabled }
                .distinctUntilChanged()
                .collect { (lineup, enabled) ->
                    when {
                        !enabled || lineup?.isEmpty() == true -> previewChannels.clear()
                        lineup == null -> Unit // Room has not answered yet: leave the launcher row alone.
                        else -> {
                            val top = lineup.take(PreviewChannelMapping.MAX_PROGRAMS)
                            val now = System.currentTimeMillis()
                            val guide = runCatching {
                                epg.window(top.map { it.id }, now, now + PreviewChannelMapping.LOOKAHEAD_MS)
                            }.getOrDefault(emptyList())
                            previewChannels.publish(PreviewChannelMapping.programs(top, guide, now))
                        }
                    }
                }
        }
    }

    /** Starts the reminder watcher once per process: due reminders become banners (and notifications when backgrounded). */
    fun startReminders() = reminderWatcher.start()

    /**
     * Keeps the system TV input's channel/programme rows in step with the lineup once the user has
     * added the input from its setup activity. Syncs on lineup changes and periodically, because the
     * guide is time-based and a long-running process would otherwise show a stale EPG.
     */
    fun startTvInputSync() {
        appScope.launch {
            combine(
                channels.channels.filterNotNull().distinctUntilChanged(),
                ticker(TvInputSync.REFRESH_MS),
            ) { lineup, _ -> lineup }.collect {
                if (tvInputSync.enabled) tvInputSync.sync()
            }
        }
    }
}
