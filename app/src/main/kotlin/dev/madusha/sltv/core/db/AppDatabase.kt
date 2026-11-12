package dev.madusha.sltv.core.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase


@Database(
    entities = [
        ChannelEntity::class, EpgEntity::class, FavoriteEntity::class, HiddenChannelEntity::class,
        AgeRatingEntity::class, ParentalEntity::class,
    ],
    version = 5,
    exportSchema = true,
    // 3 -> 4 only ADDS columns (all defaulted/nullable) and tables, so favourites + hidden list survive.
    // 4 -> 5 adds one nullable column (epg.replayUrl).
    autoMigrations = [AutoMigration(from = 3, to = 4), AutoMigration(from = 4, to = 5)],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun channelDao(): ChannelDao
    abstract fun epgDao(): EpgDao
    abstract fun favoriteDao(): FavoriteDao
    abstract fun hiddenDao(): HiddenDao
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
