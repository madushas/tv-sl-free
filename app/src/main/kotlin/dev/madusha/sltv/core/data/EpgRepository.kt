@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.madusha.sltv.core.data

import androidx.room.withTransaction
import dev.madusha.sltv.core.db.AppDatabase
import dev.madusha.sltv.core.db.EpgEntity
import dev.madusha.sltv.core.network.ApiClient
import dev.madusha.sltv.core.network.ApiException
import dev.madusha.sltv.core.network.DiagnosticsStore
import dev.madusha.sltv.core.network.ApiPaths
import dev.madusha.sltv.core.network.parse.EpgMapper
import dev.madusha.sltv.core.network.parse.ShowInfoMapper
import dev.madusha.sltv.core.util.catching
import dev.madusha.sltv.core.util.ticker
import java.io.IOException
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Guide data, built to avoid refetching immutable programme details:
 *  - window −24 h … +78 h, snapped to 6 h boundaries so request URLs repeat and the HTTP cache (6 h) hits
 *  - fetched in DETERMINISTIC chunks of 25 lineup channels (stable `channels=` keys → cache hits)
 *  - per-channel TTL ≈ 24 h, persisted: a channel is fresh while Room already reaches ≥ now+54 h
 *  - rows older than 96 h are pruned; shows/info is stored once per show id and never refetched
 */
class EpgRepository(
    private val api: ApiClient,
    private val db: AppDatabase,
    private val diagnostics: DiagnosticsStore,
) : EpgSource {
    private val dao = db.epgDao()
    private val gate = Semaphore(2)
    private val attempted = ConcurrentHashMap<Int, Long>() // chunk index -> last attempt (failure back-off)

    private val _lastError = MutableStateFlow<String?>(null)

    /** Why the last guide fetch failed (null = fine). Shown by the Guide instead of an empty grid with no explanation. */
    override val lastError: StateFlow<String?> = _lastError.asStateFlow()

    /**
     * Request shapes, widest first. If the server answers 4xx (range too wide / too many ids for this endpoint)
     * we step down and remember what worked for the rest of the session.
     */
    private data class Tier(val backH: Long, val aheadH: Long, val perRequest: Int, val snapMs: Long)

    private val tiers = listOf(
        Tier(PAST_H, AHEAD_H + 6, 25, SNAP), // −24 h … +78 h, snapped to 6 h so URLs repeat (HTTP-cache friendly)
        Tier(2, 26, 25, H),
        Tier(2, 10, 8, H),
        Tier(1, 6, 4, H),
    )

    @Volatile private var tierIdx = 0

    /** The grid window every call uses (also what the Guide draws). */
    override fun gridWindow(): Pair<Long, Long> = gridWindow(System.currentTimeMillis())

    private fun gridWindow(now: Long): Pair<Long, Long> {
        val start = Math.floorDiv(now - PAST_H * H, SNAP) * SNAP
        return start to start + (PAST_H + AHEAD_H + 6) * H
    }

    /** Cached shows overlapping [fromMs, toMs) — instant, no network. */
    override suspend fun window(ids: List<Long>, fromMs: Long, toMs: Long): List<EpgEntry> =
        if (ids.isEmpty()) emptyList() else dao.window(ids, fromMs, toMs).map { it.toDomain() }

    override fun upcoming(channelId: Long): Flow<List<EpgEntry>> =
        dao.upcoming(channelId, System.currentTimeMillis() - H, 6).map { l -> l.map { it.toDomain() } }

    /** channelId -> what is on right now (re-evaluated every minute). */
    override fun airingNow(): Flow<Map<Long, NowInfo>> =
        ticker(60_000).flatMapLatest { now -> dao.airing(now) }
            .map { l -> l.associate { it.channelId to NowInfo(it.title, it.startMs, it.endMs) } }
            .distinctUntilChanged() // most minute-ticks change nothing; don't wake the UI for them

    /** Searches the cached 3-day window. */
    override suspend fun search(query: String): List<EpgEntry> =
        dao.search(query.trim(), System.currentTimeMillis() - H).map { it.toDomain() }

    override suspend fun byShowId(showId: Long): EpgEntry? = dao.byShowId(showId)?.toDomain()
    override suspend fun byKey(channelId: Long, startMs: Long): EpgEntry? = dao.byKey(channelId, startMs)?.toDomain()

    override suspend fun ensureOne(lineup: List<Long>, channelId: Long): Result<Unit> = ensure(lineup, listOf(channelId), false)

    /** Loads (from the 24 h cache or network) the chunks that contain [needed]. */
    override suspend fun ensure(lineup: List<Long>, needed: List<Long>, force: Boolean): Result<Unit> = catching {
        val chunks = needed.mapNotNull { id -> lineup.indexOf(id).takeIf { it >= 0 }?.div(CHUNK) }.distinct()
        if (chunks.isEmpty()) return@catching
        val now = System.currentTimeMillis()
        coroutineScope {
            chunks.map { ci -> async { gate.withPermit { fetchChunk(lineup, ci, now, force) } } }.awaitAll()
        }
        dao.prune(now - PRUNE_H * H)
    }.also { r ->
        r.onSuccess { _lastError.value = null }
        r.onFailure { _lastError.value = describe(it) }
    }

    private fun describe(e: Throwable): String = when (e) {
        is ApiException -> "the server answered HTTP ${e.code}"
        is IOException -> "network error (${e.javaClass.simpleName})"
        else -> e.message ?: e.javaClass.simpleName
    }

    private suspend fun fetchChunk(lineup: List<Long>, chunk: Int, now: Long, force: Boolean) {
        val ids = lineup.subList(chunk * CHUNK, minOf(lineup.size, (chunk + 1) * CHUNK))
        if (!force) {
            val cov = dao.coverage(ids).associate { it.channelId to it.maxEnd }
            if (ids.all { (cov[it] ?: 0L) >= now + FRESH_AHEAD_H * H }) return // cache already reaches far enough
            if (now - (attempted[chunk] ?: 0L) < RETRY_MS) return
        }
        attempted[chunk] = now
        var idx = tierIdx
        while (true) {
            try {
                fetchWith(tiers[idx], idx, ids, now, force)
                tierIdx = idx // remember what the server accepts
                return
            } catch (e: ApiException) {
                // 4xx (not auth/throttle) = the server dislikes this request shape: retry with a smaller one.
                val shapeRejected = e.code in 400..499 && e.code != 401 && e.code != 403 && e.code != 429
                if (shapeRejected && idx < tiers.lastIndex) idx++ else throw e
            }
        }
    }

    private suspend fun fetchWith(t: Tier, tierNo: Int, ids: List<Long>, now: Long, force: Boolean) {
        val start = Math.floorDiv(now - t.backH * H, t.snapMs) * t.snapMs
        val end = start + (t.backH + t.aheadH) * H
        var programmes = 0
        for (sub in ids.chunked(t.perRequest)) {
            val body = api.get(
                label = "epg",
                path = ApiPaths.EPG_GRID,
                query = mapOf(
                    "start_date" to Instant.ofEpochMilli(start).toString(),
                    "end_date" to Instant.ofEpochMilli(end).toString(),
                    "channels" to sub.sorted().joinToString(","),
                    "translation" to "en",
                ),
                forceRefresh = force,
            )
            val fresh = withContext(Dispatchers.Default) { EpgMapper.parse(body) }
            programmes += fresh.size
            // Keep show/info enrichment already stored for rows that are still in the schedule.
            db.withTransaction {
                val old = dao.enriched(sub, start, end).associateBy { it.channelId to it.startMs }
                val merged = fresh.map { s ->
                    val o = old[s.channelId to s.startMs]
                    EpgEntity(
                        channelId = s.channelId, startMs = s.startMs, endMs = s.endMs, title = s.title,
                        description = if (o?.infoLoaded == true) o.description else s.description,
                        showId = s.showId ?: o?.showId,
                        showUid = o?.showUid, imageId = o?.imageId, ageRatingId = o?.ageRatingId,
                        subtitle = o?.subtitle, blocked = o?.blocked ?: false,
                        infoLoaded = o?.infoLoaded ?: false,
                    )
                }
                if (merged.isNotEmpty()) {
                    dao.deleteWindow(sub, start, end)
                    dao.upsertAll(merged)
                }
            }
        }
        diagnostics.note("epg-parse", "request tier ${tierNo + 1}/${tiers.size} (−${t.backH}h…+${t.aheadH}h, ≤${t.perRequest} ch/request): ${ids.size} channels → $programmes programmes recognised")
        check(programmes > 0) { "the guide response contained no programmes this app recognises (see Diagnostics → epg for its shape)" }
    }

    // ---- shows/info (§4) ---------------------------------------------------------------------

    /** Batch (≤50 ids/call). Show metadata is immutable per id, so it is stored once and never refetched. */
    override suspend fun ensureInfo(showIds: List<Long>): Result<Unit> = catching {
        for (chunk in showIds.distinct().chunked(INFO_CHUNK)) {
            val root = api.get(
                label = "shows-info",
                path = ApiPaths.SHOWS_INFO,
                query = mapOf("shows" to chunk.sorted().joinToString(","), "translation" to "en"),
            )
            val infos = withContext(Dispatchers.Default) { ShowInfoMapper.parse(root) }
            db.withTransaction {
                infos.forEach { dao.applyInfo(it.id, it.description, it.imageId, it.ageRatingId, it.subtitle, it.uid, it.blockedForTv) }
                dao.markInfoLoaded(chunk) // also ids the server returned nothing for — don't ask again
            }
        }
    }

    /** Enriches programmes airing now / starting within [hoursAhead] on [channelIds] (the visible/soon window). */
    override suspend fun ensureInfoSoon(channelIds: List<Long>, hoursAhead: Int): Result<Unit> = catching {
        if (channelIds.isEmpty()) return@catching
        val now = System.currentTimeMillis()
        val need = dao.needingInfo(channelIds, now - H / 2, now + hoursAhead * H, 100)
        if (need.isNotEmpty()) ensureInfo(need).getOrThrow()
    }

    private fun EpgEntity.toDomain() = EpgEntry(
        channelId = channelId, title = title, description = description, startMs = startMs, endMs = endMs,
        showId = showId, imageId = imageId, ageRatingId = ageRatingId, subtitle = subtitle,
        blocked = blocked, infoLoaded = infoLoaded,
    )

    private companion object {
        const val H = 3_600_000L
        const val SNAP = 6 * H
        const val PAST_H = 24L
        const val AHEAD_H = 72L
        const val PRUNE_H = 96L
        const val FRESH_AHEAD_H = 54L // 78 h fetched − 24 h TTL
        const val CHUNK = 25
        const val INFO_CHUNK = 50
        const val RETRY_MS = 15 * 60_000L
    }
}
