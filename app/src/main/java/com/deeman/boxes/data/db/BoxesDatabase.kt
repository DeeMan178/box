package com.deeman.boxes.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [BoxEntity::class, ItemEntity::class, ConflictEntity::class, ImportRunEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class BoxesDatabase : RoomDatabase() {
    abstract fun boxDao(): BoxDao
    abstract fun itemDao(): ItemDao
    abstract fun conflictDao(): ConflictDao
    abstract fun importRunDao(): ImportRunDao

    companion object {
        fun build(context: Context): BoxesDatabase =
            Room.databaseBuilder(context, BoxesDatabase::class.java, "boxes.db")
                .build()
    }
}
