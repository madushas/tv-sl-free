package dev.madusha.sltv.core.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase


@Database(
    entities = [
        ChannelEntity::class, EpgEntity::class, FavoriteEntity::class, HiddenChannelEntity::class,
        AgeRatingEntity::class, ParentalEntity::class, ChannelOrderEntity::class, ChannelHealthEntity::class,
        ReminderEntity::class,
    ],
    version = 9,
    exportSchema = true,
    // 3 -> 4 only ADDS columns (all defaulted/nullable) and tables, so favourites + hidden list survive.
    // 4 -> 5 adds one nullable column (epg.replayUrl).
    // 5 -> 6 adds one new table (channel_order); nothing existing changes.
    // 6 -> 7 adds one new table (channel_health); nothing existing changes.
    // 7 -> 8 adds one index on epg_entries (startMs, endMs) for "airing now"; no table changes.
    // 8 -> 9 adds one new table (reminders); nothing existing changes.
    autoMigrations = [
        AutoMigration(from = 3, to = 4), AutoMigration(from = 4, to = 5), AutoMigration(from = 5, to = 6),
        AutoMigration(from = 6, to = 7), AutoMigration(from = 7, to = 8), AutoMigration(from = 8, to = 9),
    ],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun channelDao(): ChannelDao
    abstract fun epgDao(): EpgDao
    abstract fun favoriteDao(): FavoriteDao
    abstract fun hiddenDao(): HiddenDao
    abstract fun channelOrderDao(): ChannelOrderDao
    abstract fun channelHealthDao(): ChannelHealthDao
    abstract fun reminderDao(): ReminderDao
    abstract fun ageRatingDao(): AgeRatingDao
    abstract fun parentalDao(): ParentalDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "freetv.db")
                // Only pre-release schemas (1, 2) may be dropped. From 3 on, add a Migration/AutoMigration.
                .fallbackToDestructiveMigrationFrom(true, 1, 2)
                .build()
    }
}
