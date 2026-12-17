package com.yotomaker.app.data.vault

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [SavedCardEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class YotoDatabase : RoomDatabase() {
    abstract fun savedCardDao(): SavedCardDao

    companion object {
        const val DATABASE_NAME = "yoto_vault.db"

        @Volatile
        private var instance: YotoDatabase? = null

        fun getInstance(context: Context): YotoDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    YotoDatabase::class.java,
                    DATABASE_NAME,
                ).build().also { instance = it }
            }
        }
    }
}
