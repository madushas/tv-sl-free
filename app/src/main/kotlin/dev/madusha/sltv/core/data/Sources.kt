package dev.madusha.sltv.core.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * What the UI needs from a TV backend's channel side. One implementation per provider
 * (Dialog/UniqTV, PEO public); screens only ever see this interface.
 */
interface ChannelSource {
    /** Visible lineup (entitled, not locally hidden), in order. null = not loaded yet. */
    val channels: StateFlow<List<Channel>?>
    val hiddenChannels: StateFlow<List<Channel>>
    val lineupIds: List<Long>

    fun byNumber(number: Int): Channel?
    fun neighbor(currentId: Long?, delta: Int): Channel?

    suspend fun refresh(force: Boolean = false): Result<Int>
    /** null = cache fresh enough, nothing done. */
    suspend fun refreshIfStale(): Result<Int>?

    suspend fun liveLink(channel: Channel, allowCached: Boolean): LiveLink
    suspend fun catchupLink(channel: Channel, entry: EpgEntry): LiveLink
    suspend fun prefetch(channels: List<Channel>)
    suspend fun warmBatch(): Result<Int>
    suspend fun heartbeat(limitToken: String): Result<Unit>
}

/** Guide side. Reads are provider-neutral (Room); fetching is provider-specific. */
interface EpgSource {
    val lastError: StateFlow<String?>

    fun gridWindow(): Pair<Long, Long>
    suspend fun window(ids: List<Long>, fromMs: Long, toMs: Long): List<EpgEntry>
    fun upcoming(channelId: Long): Flow<List<EpgEntry>>
    fun airingNow(): Flow<Map<Long, NowInfo>>
    suspend fun search(query: String): List<EpgEntry>
    suspend fun byShowId(showId: Long): EpgEntry?
    suspend fun byKey(channelId: Long, startMs: Long): EpgEntry?

    suspend fun ensure(lineup: List<Long>, needed: List<Long>, force: Boolean): Result<Unit>
    suspend fun ensureOne(lineup: List<Long>, channelId: Long): Result<Unit>
    suspend fun ensureInfo(showIds: List<Long>): Result<Unit>
    suspend fun ensureInfoSoon(channelIds: List<Long>, hoursAhead: Int): Result<Unit>
}
