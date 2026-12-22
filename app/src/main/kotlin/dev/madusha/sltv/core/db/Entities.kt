package dev.madusha.sltv.core.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey


@Entity(tableName = "channels")
data class ChannelEntity(
    @PrimaryKey val id: Long,
    /** Backend slug ("channelone") — keys stream-link and catch-up endpoints (numeric ids 400). */
    val uid: String,
    val name: String,
    val logoUrl: String?,
    val number: Int?,
    val isEntitled: Boolean,
    /** From /v2/channels: catch-up archive supported, and its depth in hours (e.g. 72). */
    @ColumnInfo(defaultValue = "0") val timeshiftable: Boolean = false,
    @ColumnInfo(defaultValue = "0") val tsHours: Int = 0,
)

@Entity(
    tableName = "epg_entries",
    primaryKeys = ["channelId", "startMs"],
    indices = [Index("endMs"), Index("showId"), Index(value = ["startMs", "endMs"])],
)
data class EpgEntity(
    val channelId: Long,
    val startMs: Long,
    val endMs: Long,
    val title: String,
    val description: String?,
    /** Numeric show id from shows/grid — keys catch-up and shows/info. */
    val showId: Long? = null,
    val showUid: String? = null,
    val imageId: Long? = null,
    val ageRatingId: Long? = null,
    val subtitle: String? = null,
    @ColumnInfo(defaultValue = "0") val blocked: Boolean = false,
    /** shows/info is immutable per show id: once loaded, never refetched. */
    @ColumnInfo(defaultValue = "0") val infoLoaded: Boolean = false,
    /** PEO TV: the programme's own replay manifest (HLS), present on past programmes the account may replay. */
    val replayUrl: String? = null,
)

@Entity(tableName = "favorites")
data class FavoriteEntity(
    @PrimaryKey val channelId: Long,
    @ColumnInfo(defaultValue = "0") val addedAt: Long = 0,
)

/** User-chosen channel order (Live, zap and the player panel). Unlisted channels keep the lineup order after the listed ones. */
@Entity(tableName = "channel_order")
data class ChannelOrderEntity(@PrimaryKey val channelId: Long, val sortIndex: Int)

/** Failed playback attempts per channel (stream health). Counted locally; never sent anywhere. */
@Entity(tableName = "channel_health")
data class ChannelHealthEntity(@PrimaryKey val channelId: Long, val failures: Int, val lastFailMs: Long)

/** Local, household-level hide list. Separate from (and never overrides) the backend's parental flag. */
@Entity(tableName = "hidden_channels")
data class HiddenChannelEntity(@PrimaryKey val channelId: Long)

/** /v1/{ouid}/age_ratings — cached 24 h. */
@Entity(tableName = "age_ratings")
data class AgeRatingEntity(
    @PrimaryKey val id: Long,
    val system: String,
    val value: String,
    val minAge: Int,
)

/**
 * A programme reminder set from the Guide, keyed like the EPG row it points at (channel + start).
 * Title and channel name are copied in, so the reminder stays readable after the EPG window is pruned.
 */
@Entity(tableName = "reminders", primaryKeys = ["channelId", "startMs"])
data class ReminderEntity(
    val channelId: Long,
    val startMs: Long,
    val endMs: Long,
    val title: String,
    val channelName: String,
)

/** Single-row client-side parental settings (id is always 1). The PIN is never stored, only its PBKDF2 hash. */
@Entity(tableName = "parental_settings")
data class ParentalEntity(
    @PrimaryKey val id: Int = 1,
    val pinHash: String? = null,
    @ColumnInfo(defaultValue = "''") val pinSalt: String = "",
    @ColumnInfo(defaultValue = "0") val enabled: Boolean = false,
    @ColumnInfo(defaultValue = "18") val maxRating: Int = 18,
    /** CSV of numeric channel ids with an extra local lock. */
    @ColumnInfo(defaultValue = "''") val lockedChannelIds: String = "",
    @ColumnInfo(defaultValue = "0") val failedAttempts: Int = 0,
    @ColumnInfo(defaultValue = "0") val lockoutUntil: Long = 0,
)
