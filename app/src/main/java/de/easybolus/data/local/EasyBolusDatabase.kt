package de.easybolus.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

class Converters {
    @TypeConverter
    fun fromTrendArrow(value: TrendArrow?): String? = value?.name

    @TypeConverter
    fun toTrendArrow(value: String?): TrendArrow? =
        value?.let { runCatching { TrendArrow.valueOf(it) }.getOrDefault(TrendArrow.UNKNOWN) }

    @TypeConverter
    fun fromDiaryEntryType(value: DiaryEntryType): String = value.name

    @TypeConverter
    fun toDiaryEntryType(value: String): DiaryEntryType =
        runCatching { DiaryEntryType.valueOf(value) }.getOrDefault(DiaryEntryType.NOTE)

    @TypeConverter
    fun fromCarbSpeed(value: CarbSpeed?): String? = value?.name

    @TypeConverter
    fun toCarbSpeed(value: String?): CarbSpeed? =
        value?.let { runCatching { CarbSpeed.valueOf(it) }.getOrNull() }
}

@Database(
    entities = [GlucoseReadingEntity::class, DiaryEntryEntity::class],
    version = 2,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class EasyBolusDatabase : RoomDatabase() {
    abstract fun dao(): EasyBolusDao

    companion object {
        @Volatile
        private var INSTANCE: EasyBolusDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE diary_entries ADD COLUMN carbSpeed TEXT")
            }
        }

        fun getInstance(context: Context): EasyBolusDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    EasyBolusDatabase::class.java,
                    "easybolus.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
