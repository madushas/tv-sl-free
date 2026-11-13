package dev.madusha.sltv.core.data

import androidx.room.withTransaction
import dev.madusha.sltv.core.auth.TokenStore
import dev.madusha.sltv.core.db.AppDatabase
import dev.madusha.sltv.core.db.ChannelEntity
import dev.madusha.sltv.core.network.ApiClient
import dev.madusha.sltv.core.network.ApiException
import dev.madusha.sltv.core.network.ApiPaths
import dev.madusha.sltv.core.network.CacheTtl
import dev.madusha.sltv.core.network.dto.LiveLinkDto
import dev.madusha.sltv.core.network.parse.LiveLinkMapper
import dev.madusha.sltv.core.network.parse.bool
import dev.madusha.sltv.core.network.parse.findKey
import dev.madusha.sltv.core.network.parse.int
import dev.madusha.sltv.core.network.parse.long
import dev.madusha.sltv.core.network.parse.string
import dev.madusha.sltv.core.prefs.SettingsRepository
import dev.madusha.sltv.core.util.catching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull


/**
 * Room is the single source of truth. The network only ever writes to Room, and every screen
 * reads [channels] — one in-memory lineup, no duplicate fetches per screen.
 *
 * Lineup TTL is 24 h; the four lineup calls also sit behind the 24 h HTTP cache,
 * so even a forced refresh is mostly 304s.
 */
class ChannelRepository(
    private val api: ApiClient,
    private val tokens: TokenStore,
    private val db: AppDatabase,
    private val settings: SettingsRepository,
    scope: CoroutineScope,
) : ChannelSource {
    private val dao = db.channelDao()
    private val refreshMutex = Mutex()

    private val _channels = MutableStateFlow<List<Channel>?>(null)

    /** Entitled, not locally hidden, in lineup order. null = Room hasn't answered yet. */
    override val channels: StateFlow<List<Channel>?> = _channels.asStateFlow()

    private val _hidden = MutableStateFlow<List<Channel>>(emptyList())

    /** Locally hidden channels, for the "manage hidden" screen. */
    override val hiddenChannels: StateFlow<List<Channel>> = _hidden.asStateFlow()

    /** Ids of [channels] in lineup order — cached so zapping/EPG paths never rebuild the list. */
    @Volatile override var lineupIds: List<Long> = emptyList()
        private set

    init {
        // ONE Room observer for both views of the table (was two identical combine() collectors).
        scope.launch {
            combine(dao.observeAll(), db.hiddenDao().observeIds(), db.channelOrderDao().observeAll()) { all, hidden, order ->
                val h = hidden.toSet()
                val (hid, vis) = all.partition { it.id in h }
                val visible = vis.filter { it.isEntitled }.map { it.toDomain() }
                ChannelOrder.apply(visible, order.map { it.channelId }) to hid.map { it.toDomain() }
            }.collect { (visible, hiddenList) ->
                lineupIds = visible.map { it.id }
                _hidden.value = hiddenList
                _channels.value = visible
            }
        }
    }

    fun byId(id: Long): Channel? = _channels.value?.firstOrNull { it.id == id }
    override fun byNumber(number: Int): Channel? = _channels.value?.firstOrNull { it.number == number }
    override fun neighbor(currentId: Long?, delta: Int): Channel? = _channels.value?.neighborOf(currentId, delta)

    // ---- lineup ------------------------------------------------------------------------------

    override suspend fun refresh(force: Boolean): Result<Int> = refreshMutex.withLock {
        catching {
            // Verified lineup chain: packages and profiles, then channels and user channels.
            //   packages ‖ profiles  →  v2/channels ‖ v2/users/{uid}/channels
            // Each pair is independent, so they run in parallel (4 sequential RTTs → 2).
            val uid = (tokens.current ?: error("Not signed in")).userId
            val (meta, entitlements) = coroutineScope {
                val pk = async {
                    api.get("packages", ApiPaths.packages(uid), mapOf("device_class" to "TV"), force)
                }
                val pf = async { api.get("profiles", ApiPaths.profiles(uid), forceRefresh = force) }
                val packagesCsv = (pk.await().findKey("data") as? JsonArray)
                    ?.mapNotNull { el -> (el as? JsonObject)?.long("id") }
                    ?.sorted()?.joinToString(",").orEmpty()
                check(packagesCsv.isNotEmpty()) { "Package list empty — account has no TV packages." }
                val profileId = (pf.await().findKey("data") as? JsonArray)
                    ?.firstOrNull()?.let { (it as? JsonObject)?.long("id") }
                    ?: error("No profile in users/$uid/profiles — see Diagnostics → profiles.")
                val m = async {
                    api.get("channels", ApiPaths.CHANNELS, mapOf("packages" to packagesCsv, "translation" to "en"), force)
                }
                val e = async {
                    api.get("user-channels", ApiPaths.userChannels(uid), mapOf("packages" to packagesCsv, "profile_id" to profileId.toString()), force)
                }
                m.await() to e.await()
            }
            val parsed = withContext(Dispatchers.Default) { parseLineup(meta, entitlements) }
            check(parsed.isNotEmpty()) { "Lineup join produced no channels — see Diagnostics → channels / user-channels." }
            db.withTransaction {
                dao.clear() // replace, don't merge: channels dropped from the lineup must disappear
                dao.insertAll(parsed)
                db.favoriteDao().pruneMissing() // §5: favourites of vanished channels are pruned
            }
            settings.setChannelsRefreshedAt(System.currentTimeMillis())
            parsed.size
        }
    }

    /** Null = cache is fresh enough, nothing done. */
    override suspend fun refreshIfStale(): Result<Int>? {
        val maxAgeMs = LINEUP_TTL_MS
        val last = settings.current().channelsRefreshedAt
        // Self-heal: rows written before the images-accessKey fix carry URLs that 404.
        val needsHeal = _channels.value.orEmpty().any { val u = it.logoUrl; u != null && !u.contains("accessKey=") }
        val noCatchupMeta = _channels.value.orEmpty().let { l -> l.isNotEmpty() && l.none { it.tsHours > 0 } && last < SCHEMA_V4_MARK }
        val stale = needsHeal || noCatchupMeta || _channels.value.isNullOrEmpty() || System.currentTimeMillis() - last > maxAgeMs
        return if (stale) refresh(false) else null
    }

    // ---- live links --------------------------------------------------------------------------
    // Signed URLs are short-lived (JWT binds exp + client IP), so cached links live ~40 s and are
    // single-use. They exist to hide the round-trip when zapping; errors always fetch fresh.

    private class CachedLink(val at: Long, val link: LiveLink?, val status: String)

    private val linkCache = HashMap<String, CachedLink>()
    private val linkLock = Mutex()
    private var batchWarmed = false

    /** ONE batch call returns links for the whole account (§2). Called once per app start. */
    override suspend fun warmBatch(): Result<Int> = catching {
        if (batchWarmed) return@catching 0
        val session = tokens.current ?: error("Not signed in")
        val root = api.get("live-batch", ApiPaths.liveBatch(session.userId))
        val items = withContext(Dispatchers.Default) { LiveLinkMapper.parseBatch(root) }
        val now = System.currentTimeMillis()
        linkLock.withLock {
            items.forEach { linkCache[it.channelUid] = CachedLink(now, it.link?.toLink(session.accessToken), it.status) }
        }
        batchWarmed = true
        items.size
    }

    override suspend fun liveLink(channel: Channel, allowCached: Boolean): LiveLink {
        if (allowCached) {
            val hit = linkLock.withLock { linkCache.remove(channel.uid) }
            if (hit != null && System.currentTimeMillis() - hit.at < LINK_TTL_MS) {
                hit.link?.let { return it }
                throw StreamUnavailableException("This channel isn't playable right now (${hit.status.lowercase()}).")
            }
        }
        return fetchSingle(channel)
    }

    /** Fire-and-forget: warm the links of the channels the user is most likely to zap to next. */
    override suspend fun prefetch(channels: List<Channel>) {
        coroutineScope {
            for (ch in channels) launch { // neighbours are independent: fetch them in parallel
                val fresh = linkLock.withLock { linkCache[ch.uid]?.let { System.currentTimeMillis() - it.at < LINK_TTL_MS } == true }
                if (fresh) return@launch
                catching { fetchSingle(ch) }.onSuccess { link ->
                    linkLock.withLock { linkCache[ch.uid] = CachedLink(System.currentTimeMillis(), link, "OK") }
                }
            }
        }
    }

    private suspend fun fetchSingle(channel: Channel): LiveLink {
        val session = tokens.current ?: error("Not signed in")
        // The endpoint keys on the channel SLUG uid ("channelone"); numeric ids → 400 "channel does not exist".
        val root = api.get("live-link", ApiPaths.liveSingle(session.userId, channel.uid))
        val dto = LiveLinkMapper.parse(root) ?: run {
            val status = (root.findKey("status") as? JsonPrimitive)?.contentOrNull
            if (status != null && !status.equals("ok", ignoreCase = true)) {
                throw StreamUnavailableException("This channel isn't playable right now (${status.lowercase()}).")
            }
            error("No manifest URL in the live-link response — see Diagnostics → live-link.")
        }
        return dto.toLink(session.accessToken)
    }

    /** §3: GET vod/channels/{slug}/shows/{showId} — same DRM/playback shape as a live link. */
    override suspend fun catchupLink(channel: Channel, entry: EpgEntry): LiveLink {
        val showId = entry.showId ?: throw StreamUnavailableException("This programme can't be replayed.")
        val session = tokens.current ?: error("Not signed in")
        val root = try {
            api.get("catchup", ApiPaths.catchup(session.userId, channel.uid, showId))
        } catch (e: ApiException) {
            throw StreamUnavailableException(
                if (e.code in 400..404) "This programme is no longer available." else "Catch-up service error (${e.code}).",
            )
        }
        val dto = LiveLinkMapper.parse(root) ?: throw StreamUnavailableException("This programme isn't available for catch-up.")
        return dto.toLink(session.accessToken, live = false)
    }

    /** One stream-slot ping (the official app calls this with the link's limit_token). */
    override suspend fun heartbeat(limitToken: String): Result<Unit> = catching {
        when (api.get("heartbeat", ApiPaths.concurrency(limitToken))) {
            else -> Unit
        }
    }

    private fun LiveLinkDto.toLink(token: String, live: Boolean = true) = LiveLink(
        streamUrl = streamUrl,
        licenseUrl = licenseUrl.takeIf { widevine },
        authToken = token,
        limitToken = limitToken,
        isLive = live,
        startMs = startMs,
        endMs = endMs,
    )

    private companion object {
        const val LINK_TTL_MS = CacheTtl.LINK_MS
        const val LINEUP_TTL_MS = CacheTtl.LINEUP_MS
        /** Rows written before v0.3 lack timeshift metadata; refresh once. (2026-11-04 UTC) */
        const val SCHEMA_V4_MARK = 1_793_750_400_000L
    }

    // ---- lineup join -------------------------------------------------------------------------

    /**
     * Joins the two verified lineup responses by numeric id:
     *  - v2/channels: {id, uid, name, position, logos{...}, timeshiftable, ts_rec_duration, ...}
     *  - v2/users/{uid}/channels: {id, position, purchased ("ISO ts"|null), parental_hidden}
     * Listed when purchased != null. `parental_hidden` channels are NEVER stored: the account's own
     * parental control hides them, and a client-side PIN must not be able to unlock them.
     */
    private fun parseLineup(meta: JsonElement, entitlements: JsonElement): List<ChannelEntity> {
        val ent = (entitlements.findKey("data") as? JsonArray)?.mapNotNull { el ->
            (el as? JsonObject)?.let { o ->
                o.long("id")?.let { id ->
                    LineupEntitlement(
                        id = id,
                        purchased = (o["purchased"] as? JsonPrimitive)?.contentOrNull != null,
                        hidden = o.bool("parental_hidden", "hidden") ?: false,
                        position = o.int("position", "channel_number", "lcn"),
                    )
                }
            }
        }?.associateBy { it.id } ?: emptyMap()

        val channels = (meta.findKey("data") as? JsonArray)?.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val id = o.long("id") ?: return@mapNotNull null
            val name = o.string("name", "title") ?: return@mapNotNull null
            val slug = o.string("uid")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val e = ent[id] ?: return@mapNotNull null
            if (!e.purchased || e.hidden) return@mapNotNull null // per-user flag only (as verified)
            val logoId = (o["logos"] as? JsonObject)?.long("NORMAL", "LEGACY", "CARD", "SHADOW")
            ChannelEntity(
                id = id,
                uid = slug,
                name = name,
                logoUrl = logoId?.let { ImageUrls.channel(it) },
                number = e.position ?: o.int("position", "channel_number", "lcn"),
                isEntitled = true,
                timeshiftable = o.bool("timeshiftable") ?: false,
                tsHours = o.int("ts_rec_duration") ?: 0,
            )
        }.orEmpty()
        return channels.distinctBy { it.id }
    }

    private data class LineupEntitlement(val id: Long, val purchased: Boolean, val hidden: Boolean, val position: Int?)

    private fun ChannelEntity.toDomain() = Channel(id, uid, name, logoUrl, number, isEntitled, timeshiftable, tsHours)
}
