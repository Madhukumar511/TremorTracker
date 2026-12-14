package com.vvce.tremortracker.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.vvce.tremortracker.data.local.entity.RawSensorRecordEntity
import com.vvce.tremortracker.data.local.entity.TestSessionEntity

@Database(
    entities = [TestSessionEntity::class, RawSensorRecordEntity::class],
    version = 1,
    exportSchema = false
)
@TypeConverters(TremorTypeConverters::class)
abstract class AppDatabase : RoomDatabase() {

    abstract fun testSessionDao(): TestSessionDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "tremor_tracker.db"
                )
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
