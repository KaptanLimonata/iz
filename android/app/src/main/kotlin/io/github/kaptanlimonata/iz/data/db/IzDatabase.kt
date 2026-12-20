package io.github.kaptanlimonata.iz.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import io.github.kaptanlimonata.iz.domain.Aggregation
import io.github.kaptanlimonata.iz.domain.TrackerType

class Converters {
    @TypeConverter fun trackerTypeToString(t: TrackerType): String = t.name
    @TypeConverter fun stringToTrackerType(s: String): TrackerType = TrackerType.valueOf(s)
    @TypeConverter fun aggregationToString(a: Aggregation): String = a.name
    @TypeConverter fun stringToAggregation(s: String): Aggregation = Aggregation.valueOf(s)
}

@Database(
    entities = [
        Tracker::class, DayEntry::class, Session::class, LocationDay::class, MoodEntry::class,
        InstantEntry::class, PassiveSample::class, SourceCursor::class,
        MealItem::class, UserFood::class, Profile::class, PlaceStay::class, PassiveOverride::class, BridgeLog::class,
    ],
    version = 4,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2)],
)
@TypeConverters(Converters::class)
abstract class IzDatabase : RoomDatabase() {
    abstract fun trackerDao(): TrackerDao
    abstract fun dayEntryDao(): DayEntryDao
    abstract fun sessionDao(): SessionDao
    abstract fun locationDao(): LocationDao
    abstract fun moodDao(): MoodDao
    abstract fun instantDao(): InstantDao
    abstract fun passiveDao(): PassiveDao
    abstract fun mealItemDao(): MealItemDao
    abstract fun userFoodDao(): UserFoodDao
    abstract fun profileDao(): ProfileDao
    abstract fun placeStayDao(): PlaceStayDao
    abstract fun passiveOverrideDao(): PassiveOverrideDao
    abstract fun bridgeLogDao(): BridgeLogDao
    abstract fun cursorDao(): CursorDao

    companion object {
        const val NAME = "iz.db"

        fun build(context: Context): IzDatabase =
            Room.databaseBuilder(context.applicationContext, IzDatabase::class.java, NAME)
                .addMigrations(MIGRATION_2_3, MIGRATION_3_4)
                .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                .build()
    }
}
