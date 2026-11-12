@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.madusha.sltv.core.provider.peo

import androidx.room.withTransaction
import dev.madusha.sltv.core.data.ChannelSource
import dev.madusha.sltv.core.data.EpgEntry
import dev.madusha.sltv.core.data.EpgSource
import dev.madusha.sltv.core.data.NowInfo
import dev.madusha.sltv.core.db.AppDatabase
import dev.madusha.sltv.core.db.EpgEntity
import dev.madusha.sltv.core.network.ApiException
import dev.madusha.sltv.core.network.DiagnosticsStore
import dev.madusha.sltv.core.util.catching
import dev.madusha.sltv.core.util.ticker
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
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * PEO guide: one call per channel, so it is fetched lazily for visible rows only,
 * 2 at a time, and a channel is refreshed at most every 20 min. Rows go into the same Room table as Dialog's
 * (PEO channel ids are namespaced), so every read — now/next, search, Guide — is shared code.
 */
class PeoEpgRepository(
    private val clients: PeoClients,
    private val channels: ChannelSource,
    private val db: AppDatabase,
    private val diagnostics: DiagnosticsStore,
) : EpgSource {
    private val dao = db.epgDao()
    private val gate = Semaphore(2)
    private val fetchedAt = ConcurrentHashMap<Long, Long>()
    private val _lastError = MutableStateFlow<String?>(null)
    private val channelsFetched = java.util.concurrent.atomic.AtomicInteger()
    private val channelsWithReplay = java.util.concurrent.atomic.AtomicInteger()
    private val replayProbed =java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile private var probeCandidate: Triple<String, String, String>? = null // channel, title, replay manifest URL

    override val lastError: StateFlow<String?> = _lastError.asStateFlow()

    override fun gridWindow(): Pair<Long, Long> {
        val start = Math.floorDiv(System.currentTimeMillis() - PAST_H * H, SNAP) * SNAP
        return start to start + (PAST_H + AHEAD_H + 6) * H
    }

    override suspend fun window(ids: List<Long>, fromMs: Long, toMs: Long): List<EpgEntry> =
        if (ids.isEmpty()) emptyList() else dao.window(ids, fromMs, toMs).map { it.toDomain() }

    override fun upcoming(channelId: Long): Flow<List<EpgEntry>> =
        dao.upcoming(channelId, System.currentTimeMillis() - H, 6).map { l -> l.map { it.toDomain() } }

    override fun airingNow(): Flow<Map<Long, NowInfo>> =
        ticker(60_000).flatMapLatest { now -> dao.airing(now) }
            .map { l -> l.associate { it.channelId to NowInfo(it.title, it.startMs, it.endMs) } }
            .distinctUntilChanged()

    override suspend fun search(query: String): List<EpgEntry> =
        dao.search(query.trim(), System.currentTimeMillis() - H).map { it.toDomain() }

    override suspend fun byShowId(showId: Long): EpgEntry? = null // PEO programmes have no show ids; replay is keyed by the programme's own replayUrl
    override suspend fun byKey(channelId: Long, startMs: Long): EpgEntry? = dao.byKey(channelId, startMs)?.toDomain()

    // The guide payload already carries synopsis + genre, so there is nothing further to enrich.
    override suspend fun ensureInfo(showIds: List<Long>): Result<Unit> = Result.success(Unit)
    override suspend fun ensureInfoSoon(channelIds: List<Long>, hoursAhead: Int): Result<Unit> = Result.success(Unit)

    override suspend fun ensureOne(lineup: List<Long>, channelId: Long): Result<Unit> = ensure(lineup, listOf(channelId), false)

    override suspend fun ensure(lineup: List<Long>, needed: List<Long>, force: Boolean): Result<Unit> = catching {
        val now = System.currentTimeMillis()
        val todo = needed.distinct().filter { force || now - (fetchedAt[it] ?: 0L) > TTL_MS }
        if (todo.isEmpty()) return@catching
        val results = coroutineScope {
            todo.map { id -> async { gate.withPermit { catching { fetchOne(id, now, force) } } } }.awaitAll()
        }
        // One channel without guide data is normal; only report an error when EVERY channel failed.
        if (results.all { it.isFailure }) throw results.first().exceptionOrNull() ?: IllegalStateException("guide fetch failed")
        dao.prune(now - PRUNE_H * H)
        probeReplayOnce()
    }.also { r ->
        r.onSuccess { _lastError.value = null }
        r.onFailure { _lastError.value = describe(it) }
    }

    private suspend fun fetchOne(channelId: Long, now: Long, force: Boolean) {
        val channel = channels.channels.value?.firstOrNull { it.id == channelId } ?: return
        val root = clients.retryOn403 {
            clients.details.get("peo-epg", "live-channels/${channel.uid}/epg/window", forceRefresh = force)
        }
        val shows = withContext(Dispatchers.Default) { PeoMappers.epg(root) }
        fetchedAt[channelId] = now
        diagnostics.note("peo-epg-parse", "${channel.uid}: ${shows.size} programmes recognised, ${shows.count { it.replayUrl != null }} with a replay URL")
        val fetched = channelsFetched.incrementAndGet()
        val withReplay = if (shows.any { it.replayUrl != null }) channelsWithReplay.incrementAndGet() else channelsWithReplay.get()
        diagnostics.note("peo-replay-summary", "$withReplay of $fetched channels fetched so far carry replay URLs")
        if (probeCandidate == null && !replayProbed.get()) {
            shows.lastOrNull { it.replayUrl != null && it.endMs < now }?.let { s ->
                s.replayUrl?.let { probeCandidate = Triple(channel.name, s.title, it) }
            }
        }
        check(shows.isNotEmpty()) { "no programmes recognised for ${channel.name}" }
        // replace this channel's span atomically (rows are keyed by channel + start)
        db.withTransaction {
            dao.deleteWindow(listOf(channelId), shows.first().startMs, shows.last().startMs + 1)
            dao.upsertAll(
                shows.map {
                    EpgEntity(
                        channelId = channelId, startMs = it.startMs, endMs = it.endMs, title = it.title,
                        description = it.synopsis, subtitle = it.genre, infoLoaded = true, replayUrl = it.replayUrl,
                    )
                },
            )
        }
    }

    /** Once per run: is a past programme's own manifest open to this guest session? Result shows in Diagnostics (peo-replay-probe). */
    private suspend fun probeReplayOnce() {
        val (name, title, url) = probeCandidate ?: return
        if (!replayProbed.compareAndSet(false, true)) return
        val anon = clients.probe(url, withGuestToken = false)
        val guest = clients.probe(url, withGuestToken = true)
        diagnostics.note("peo-replay-probe", "$name · $title: no token → $anon · guest token → $guest")
    }

    private fun describe(e: Throwable): String = when (e) {
        is ApiException -> "the PEO server answered HTTP ${e.code}"
        is IOException -> "network error (${e.javaClass.simpleName})"
        else -> e.message ?: e.javaClass.simpleName
    }

    private fun EpgEntity.toDomain() = EpgEntry(
        channelId = channelId, title = title, description = description, startMs = startMs, endMs = endMs,
        showId = null, imageId = null, ageRatingId = null, subtitle = subtitle, blocked = false, infoLoaded = true, replayUrl = replayUrl,
    )

    private companion object {
        const val H = 3_600_000L
        const val SNAP = 6 * H
        const val PAST_H = 24L
        const val AHEAD_H = 72L
        const val PRUNE_H = 96L
        const val TTL_MS = 20 * 60_000L
    }
}
