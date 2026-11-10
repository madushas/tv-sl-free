package dev.madusha.sltv.core.data

import dev.madusha.sltv.core.db.FavoriteDao
import dev.madusha.sltv.core.db.FavoriteEntity
import dev.madusha.sltv.core.db.HiddenChannelEntity
import dev.madusha.sltv.core.db.HiddenDao
import kotlinx.coroutines.flow.Flow

import kotlinx.coroutines.flow.map


/** Favourites are LOCAL ONLY (§5): no `favorites*` endpoint is ever called. Newest first. */
class FavoritesRepository(private val dao: FavoriteDao) {
    /** Channel ids ordered by addedAt desc. */
    val orderedIds: Flow<List<Long>> = dao.observeAll().map { l -> l.map { it.channelId } }
    val ids: Flow<Set<Long>> = orderedIds.map { it.toSet() }
    suspend fun set(id: Long, favorite: Boolean) =
        if (favorite) dao.add(FavoriteEntity(id, System.currentTimeMillis())) else dao.remove(id)
}

/** Client-side household filter. Not parental control — the backend's own flag is separate and always honoured. */
class HiddenRepository(private val dao: HiddenDao) {
    suspend fun hide(id: Long) = dao.add(HiddenChannelEntity(id))
    suspend fun unhide(id: Long) = dao.remove(id)
}
