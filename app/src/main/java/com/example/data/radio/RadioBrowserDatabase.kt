package com.example.data.radio

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * Isolated local Room database exclusively for cached radio-browser.info stations.
 * Keeps existing DataStore preferences and repositories completely untouched.
 */
@Database(
    entities = [RadioStationEntity::class],
    version = 1,
    exportSchema = false
)
abstract class RadioBrowserDatabase : RoomDatabase() {
    abstract fun radioStationDao(): RadioStationDao

    companion object {
        @Volatile
        private var INSTANCE: RadioBrowserDatabase? = null

        fun getDatabase(context: Context): RadioBrowserDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    RadioBrowserDatabase::class.java,
                    "radio_browser.db"
                )
                    .addCallback(object : Callback() {
                        override fun onDestructiveMigration(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                            android.util.Log.w("RadioBrowserDatabase", "Destructive migration executed for radio_browser.db (cache will re-sync)")
                        }
                    })
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
