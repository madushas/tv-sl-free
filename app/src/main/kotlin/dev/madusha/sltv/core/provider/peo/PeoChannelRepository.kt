package dev.madusha.sltv.core.provider.peo

import dev.madusha.sltv.core.data.Channel
import dev.madusha.sltv.core.data.ChannelOrder
import dev.madusha.sltv.core.data.ChannelSource
import dev.madusha.sltv.core.data.EpgEntry
import dev.madusha.sltv.core.data.LiveLink
import dev.madusha.sltv.core.data.StreamUnavailableException
import dev.madusha.sltv.core.data.neighborOf
import dev.madusha.sltv.core.db.AppDatabase
import dev.madusha.sltv.core.network.CacheTtl
import dev.madusha.sltv.core.util.catching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
private data class PeoLineupFile(val fetchedAtMs: Long, val channels: List<PeoEntry>)

/**
 * The account-free PEO TV lineup: `/screen/46` → free `LIVE_CHANNEL`s → `by-slug` → `cdnUrl`
 * (clear HLS under /ndrm/). The resolved lineup is stored in a small JSON file, so playback needs NO network call
 * to resolve a stream, and the verified seed set makes the first launch usable before anything loads.
 */
class PeoChannelRepository(
    private val clients: PeoClients,
    filesDir: File,
    db: AppDatabase,
    private val json: Json,
    scope: CoroutineScope,
) : ChannelSource {
    private val hiddenDao = db.hiddenDao()
    private val orderDao = db.channelOrderDao()
    private val file = File(filesDir, "peo_lineup.json")
    private val refreshLock = Mutex()

    private val entries = MutableStateFlow<List<PeoEntry>?>(null)
    private val _channels = MutableStateFlow<List<Channel>?>(null)
    private val _hidden = MutableStateFlow<List<Channel>>(emptyList())

    @Volatile private var fetchedAtMs = 0L

    override val channels: StateFlow<List<Channel>?> = _channels.asStateFlow()
    override val hiddenChannels: StateFlow<List<Channel>> = _hidden.asStateFlow()
    @Volatile override var lineupIds: List<Long> = emptyList()
        private set

    init {
        scope.launch {
            val saved = withContext(Dispatchers.IO) { readFile() }
            fetchedAtMs = saved?.fetchedAtMs ?: 0L
            entries.value = saved?.channels?.takeIf { it.isNotEmpty() } ?: PeoSeed.entries()
            combine(entries.filterNotNull(), hiddenDao.observeIds(), orderDao.observeAll()) { list, hidden, order ->
                val h = hidden.toSet()
                val all = list.mapIndexed { i, e -> e.toChannel(number = i + 1) } // numbers stay server-side
                ChannelOrder.apply(all.filter { it.id !in h }, order.map { it.channelId }) to all.filter { it.id in h }
            }.collect { (visible, hiddenList) ->
                lineupIds = visible.map { it.id }
                _hidden.value = hiddenList
                _channels.value = visible
            }
        }
    }

    override fun byNumber(number: Int): Channel? = _channels.value?.firstOrNull { it.number == number }
    override fun neighbor(currentId: Long?, delta: Int): Channel? = _channels.value?.neighborOf(currentId, delta)

    override suspend fun refresh(force: Boolean): Result<Int> = refreshLock.withLock {
        catching {
            val screen = clients.retryOn403 {
                clients.screen.get("peo-screen", "screen/${PeoApiConfig.CHANNELS_SCREEN_ID}", forceRefresh = force)
            }
            val items = withContext(Dispatchers.Default) { PeoMappers.liveChannels(screen) }
            // The free package marks the set; if the catalogue shape ever changes, fall back to "all" and let the
            // /ndrm/ check below drop anything paid.
            val candidates = items.filter { it.free }.ifEmpty { items }
            val previous = entries.value.orEmpty().associateBy { it.slug }
            val gate = Semaphore(4)
            val resolved = coroutineScope {
                candidates.map { item ->
                    async {
                        gate.withPermit {
                            // Stream URLs are stable (24 h cache, seed-verified): a background refresh only resolves channels
                            // it has never seen. An explicit "Refresh channel lineup" (force) re-resolves everything.
                            val cdn = if (!force && previous.containsKey(item.slug)) null else resolveStream(item.slug, force)
                            val stream = cdn ?: previous[item.slug]?.streamUrl ?: PeoSeed.streamFor(item.slug)
                            if (stream != null && PeoMappers.isClearHls(stream)) PeoEntry(item.slug, item.name, item.posterUrl, stream) else null
                        }
                    }
                }.awaitAll().filterNotNull()
            }
            check(resolved.isNotEmpty()) { "The PEO catalogue returned no free (clear HLS) channels." }
            fetchedAtMs = System.currentTimeMillis()
            withContext(Dispatchers.IO) { writeFile(PeoLineupFile(fetchedAtMs, resolved)) }
            entries.value = resolved
            resolved.size
        }
    }

    override suspend fun refreshIfStale(): Result<Int>? =
        if (fetchedAtMs == 0L || System.currentTimeMillis() - fetchedAtMs > LINEUP_TTL_MS) refresh(false) else null

    // Free channels are clear HLS on a public CDN: no token, no DRM, nothing short-lived to prefetch or keep alive.
    override suspend fun liveLink(channel: Channel, allowCached: Boolean): LiveLink {
        val entry = entries.value?.firstOrNull { it.slug == channel.uid }
            ?: throw StreamUnavailableException("This channel is no longer in the free lineup.")
        // allowCached=false means the stored URL just failed: re-resolve THIS channel only, then remember the new URL.
        if (!allowCached) {
            resolveStream(entry.slug, force = true)?.takeIf { it != entry.streamUrl && PeoMappers.isClearHls(it) }?.let { fresh ->
                val updated = entries.value.orEmpty().map { if (it.slug == entry.slug) it.copy(streamUrl = fresh) else it }
                entries.value = updated
                withContext(Dispatchers.IO) { writeFile(PeoLineupFile(fetchedAtMs, updated)) }
                return LiveLink(streamUrl = fresh, licenseUrl = null, mimeType = HLS_MIME)
            }
        }
        return LiveLink(streamUrl = entry.streamUrl, licenseUrl = null, mimeType = HLS_MIME)
    }

    /** `by-slug` → clear-HLS `cdnUrl`, or null (network error, missing, or a paid/DRM channel). */
    private suspend fun resolveStream(slug: String, force: Boolean): String? =
        catching {
            clients.retryOn403 {
                clients.details.get("peo-detail", "api/content-details/by-slug/$slug", forceRefresh = force)
            }
        }.getOrNull()?.let(PeoMappers::cdnUrl)

    /** A past programme's own HLS manifest (from the guide payload). Only accounts that the server allows get one. */
    override suspend fun catchupLink(channel: Channel, entry: EpgEntry): LiveLink {
        val url = entry.replayUrl ?: throw StreamUnavailableException("This programme isn't available for replay.")
        return LiveLink(streamUrl = url, licenseUrl = null, mimeType = HLS_MIME, isLive = false, startMs = entry.startMs, endMs = entry.endMs)
    }

    override suspend fun prefetch(channels: List<Channel>) = Unit
    override suspend fun warmBatch(): Result<Int> = Result.success(0)
    override suspend fun heartbeat(limitToken: String): Result<Unit> = Result.success(Unit)

    private fun PeoEntry.toChannel(number: Int) =
        Channel(id = PeoApiConfig.channelId(slug), uid = slug, name = name, logoUrl = logoUrl, number = number, isEntitled = true)

    private fun readFile(): PeoLineupFile? =
        runCatching { if (file.exists()) json.decodeFromString(PeoLineupFile.serializer(), file.readText()) else null }.getOrNull()

    private fun writeFile(data: PeoLineupFile) {
        runCatching {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(json.encodeToString(PeoLineupFile.serializer(), data))
            tmp.renameTo(file) // atomic enough: a crash never leaves a half-written lineup
        }
    }

    companion object {
        const val HLS_MIME = "application/x-mpegURL"
        private const val LINEUP_TTL_MS = CacheTtl.LINEUP_MS
    }
}
