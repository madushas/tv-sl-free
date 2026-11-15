package dev.madusha.sltv.core.data

import androidx.room.withTransaction
import dev.madusha.sltv.core.db.ChannelHealthDao
import dev.madusha.sltv.core.db.ChannelHealthEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import dev.madusha.sltv.core.db.AppDatabase
import dev.madusha.sltv.core.db.ChannelOrderEntity
import dev.madusha.sltv.core.db.FavoriteDao
import dev.madusha.sltv.core.db.FavoriteEntity
import dev.madusha.sltv.core.db.HiddenChannelEntity
import dev.madusha.sltv.core.db.HiddenDao


/** Favourites are LOCAL ONLY (§5): no `favorites*` endpoint is ever called. Newest first. */
class FavoritesRepository(private val dao: FavoriteDao) {
    /** Channel ids ordered by addedAt desc. */
    val orderedIds: Flow<List<Long>> = dao.observeAll().map { l -> l.map { it.channelId } }
    val ids: Flow<Set<Long>> = orderedIds.map { it.toSet() }
    suspend fun set(id: Long, favorite: Boolean) =
        if (favorite) dao.add(FavoriteEntity(id, System.currentTimeMillis())) else dao.remove(id)
}

/** Writes the user's channel order. Readers get it through the lineup repositories, so every screen agrees. */
class ChannelOrderRepository(private val db: AppDatabase) {
    private val dao = db.channelOrderDao()

    /** Replaces the whole order with [ids] (the full visible lineup, in the new order). */
    suspend fun save(ids: List<Long>) = db.withTransaction {
        dao.clear()
        dao.insertAll(ids.mapIndexed { i, id -> ChannelOrderEntity(id, i) })
    }

    suspend fun reset() = dao.clear()
}

/** A channel with this many failed playback attempts gets a warning on its card. */
object StreamHealth {
    const val UNSTABLE_AT = 3
}

/** Local stream-health counters. Only a failure count and a timestamp are stored; no URLs, tokens or payloads. */
class StreamHealthRepository(private val dao: ChannelHealthDao) {
    /** channelId -> failure count, for channels with at least one failure. */
    fun observe(): Flow<Map<Long, Int>> = dao.observeAll().map { rows -> rows.associate { it.channelId to it.failures } }

    suspend fun recordFailure(channelId: Long) {
        val failures = (dao.get(channelId)?.failures ?: 0) + 1
        dao.upsert(ChannelHealthEntity(channelId, failures, System.currentTimeMillis()))
    }

    suspend fun clear() = dao.clear()
}

/** Client-side household filter. Not parental control — the backend's own flag is separate and always honoured. */
class HiddenRepository(private val dao: HiddenDao) {
    suspend fun hide(id: Long) = dao.add(HiddenChannelEntity(id))
    suspend fun unhide(id: Long) = dao.remove(id)
}
