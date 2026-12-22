package dev.madusha.sltv.core.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow


@Dao
interface ChannelDao {
    @Query("SELECT * FROM channels ORDER BY CASE WHEN number IS NULL THEN 1 ELSE 0 END, number, name")
    fun observeAll(): Flow<List<ChannelEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<ChannelEntity>)

    @Query("DELETE FROM channels")
    suspend fun clear()
}

data class CoverageRow(val channelId: Long, val maxEnd: Long)

@Dao
interface EpgDao {
    @Query("SELECT * FROM epg_entries WHERE channelId IN (:ids) AND endMs > :fromMs AND startMs < :toMs ORDER BY channelId, startMs")
    suspend fun window(ids: List<Long>, fromMs: Long, toMs: Long): List<EpgEntity>

    @Query("SELECT * FROM epg_entries WHERE channelId = :id AND endMs > :fromMs ORDER BY startMs LIMIT :limit")
    fun upcoming(id: Long, fromMs: Long, limit: Int): Flow<List<EpgEntity>>

    /** Rows that already carry shows/info — the only ones a grid refresh must preserve. */
    @Query("SELECT * FROM epg_entries WHERE channelId IN (:ids) AND infoLoaded = 1 AND startMs >= :fromMs AND startMs < :toMs")
    suspend fun enriched(ids: List<Long>, fromMs: Long, toMs: Long): List<EpgEntity>

    /** Latest known programme end per channel — how far ahead the cache reaches. */
    @Query("SELECT channelId, MAX(endMs) AS maxEnd FROM epg_entries WHERE channelId IN (:ids) GROUP BY channelId")
    suspend fun coverage(ids: List<Long>): List<CoverageRow>

    @Query("SELECT * FROM epg_entries WHERE startMs <= :nowMs AND endMs > :nowMs")
    fun airing(nowMs: Long): Flow<List<EpgEntity>>

    @Query("SELECT * FROM epg_entries WHERE showId = :showId LIMIT 1")
    suspend fun byShowId(showId: Long): EpgEntity?

    @Query("SELECT * FROM epg_entries WHERE channelId = :channelId AND startMs = :startMs LIMIT 1")
    suspend fun byKey(channelId: Long, startMs: Long): EpgEntity?

    /** Ids that still need shows/info, limited to a time window so we only enrich what is visible/soon. */
    @Query("SELECT showId FROM epg_entries WHERE channelId IN (:ids) AND showId IS NOT NULL AND infoLoaded = 0 AND endMs > :fromMs AND startMs < :toMs LIMIT :limit")
    suspend fun needingInfo(ids: List<Long>, fromMs: Long, toMs: Long, limit: Int): List<Long>

    @Query(
        "UPDATE epg_entries SET description = :desc, imageId = :imageId, ageRatingId = :ageRatingId, " +
            "subtitle = :subtitle, showUid = :showUid, blocked = :blocked, infoLoaded = 1 WHERE showId = :showId",
    )
    suspend fun applyInfo(showId: Long, desc: String?, imageId: Long?, ageRatingId: Long?, subtitle: String?, showUid: String?, blocked: Boolean)

    @Query("UPDATE epg_entries SET infoLoaded = 1 WHERE showId IN (:ids)")
    suspend fun markInfoLoaded(ids: List<Long>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<EpgEntity>)

    @Query("DELETE FROM epg_entries WHERE channelId IN (:ids) AND startMs >= :fromMs AND startMs < :toMs")
    suspend fun deleteWindow(ids: List<Long>, fromMs: Long, toMs: Long)

    @Query("DELETE FROM epg_entries WHERE endMs < :cutoffMs")
    suspend fun prune(cutoffMs: Long)

    @Query("DELETE FROM epg_entries")
    suspend fun clear()
}

@Dao
interface FavoriteDao {
    @Query("SELECT * FROM favorites ORDER BY addedAt DESC")
    fun observeAll(): Flow<List<FavoriteEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun add(item: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE channelId = :id")
    suspend fun remove(id: Long)

    /** After a lineup refresh: favourites of channels that no longer exist are dropped. */
    @Query("DELETE FROM favorites WHERE channelId NOT IN (SELECT id FROM channels)")
    suspend fun pruneMissing()
}

@Dao
interface HiddenDao {
    @Query("SELECT channelId FROM hidden_channels")
    fun observeIds(): Flow<List<Long>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun add(item: HiddenChannelEntity)

    @Query("DELETE FROM hidden_channels WHERE channelId = :id")
    suspend fun remove(id: Long)
}

@Dao
interface ChannelOrderDao {
    @Query("SELECT * FROM channel_order ORDER BY sortIndex")
    fun observeAll(): Flow<List<ChannelOrderEntity>>

    @Query("DELETE FROM channel_order")
    suspend fun clear()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<ChannelOrderEntity>)
}

@Dao
interface ChannelHealthDao {
    @Query("SELECT * FROM channel_health")
    fun observeAll(): Flow<List<ChannelHealthEntity>>

    @Query("SELECT * FROM channel_health WHERE channelId = :id")
    suspend fun get(id: Long): ChannelHealthEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: ChannelHealthEntity)

    @Query("DELETE FROM channel_health")
    suspend fun clear()
}

@Dao
interface ReminderDao {
    @Query("SELECT * FROM reminders ORDER BY startMs")
    fun observeAll(): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminders WHERE channelId = :channelId AND startMs = :startMs LIMIT 1")
    suspend fun get(channelId: Long, startMs: Long): ReminderEntity?

    /** Started but not ended: what should be announced now. */
    @Query("SELECT * FROM reminders WHERE startMs <= :nowMs AND endMs > :nowMs")
    suspend fun due(nowMs: Long): List<ReminderEntity>

    @Query("DELETE FROM reminders WHERE startMs <= :nowMs AND endMs > :nowMs")
    suspend fun deleteDue(nowMs: Long)

    /**
     * Atomically takes the reminders due now. The delete commits with the read, so the in-process
     * watcher and the alarm receiver can never both announce the same reminder.
     */
    @Transaction
    suspend fun claimDue(nowMs: Long): List<ReminderEntity> {
        val due = due(nowMs)
        deleteDue(nowMs)
        return due
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: ReminderEntity)

    @Query("DELETE FROM reminders WHERE channelId = :channelId AND startMs = :startMs")
    suspend fun remove(channelId: Long, startMs: Long)
}

@Dao
interface AgeRatingDao {
    @Query("SELECT * FROM age_ratings ORDER BY minAge, id")
    fun observeAll(): Flow<List<AgeRatingEntity>>

    @Query("SELECT * FROM age_ratings")
    suspend fun all(): List<AgeRatingEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<AgeRatingEntity>)

    @Query("DELETE FROM age_ratings")
    suspend fun clear()
}

@Dao
interface ParentalDao {
    @Query("SELECT * FROM parental_settings WHERE id = 1")
    fun observe(): Flow<ParentalEntity?>

    @Query("SELECT * FROM parental_settings WHERE id = 1")
    suspend fun get(): ParentalEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: ParentalEntity)

    @Query("DELETE FROM parental_settings")
    suspend fun clear()
}
