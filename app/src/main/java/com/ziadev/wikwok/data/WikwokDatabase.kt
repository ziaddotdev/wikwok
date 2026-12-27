package com.ziadev.wikwok.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [StickerPackEntity::class, StickerEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class WikwokDatabase : RoomDatabase() {
    abstract fun stickerDao(): StickerDao

    companion object {
        @Volatile
        private var instance: WikwokDatabase? = null

        fun getInstance(context: Context): WikwokDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    WikwokDatabase::class.java,
                    "wikwok.db",
                ).build().also { instance = it }
            }
        }
    }
}
