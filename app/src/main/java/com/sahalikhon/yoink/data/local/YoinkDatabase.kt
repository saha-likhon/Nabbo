package com.sahalikhon.yoink.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(entities = [DownloadEntity::class], version = 1, exportSchema = false)
@TypeConverters(Converters::class)
abstract class YoinkDatabase : RoomDatabase() {

    abstract fun downloadDao(): DownloadDao

    companion object {
        const val NAME = "yoink.db"

        fun build(context: Context): YoinkDatabase =
            Room.databaseBuilder(context.applicationContext, YoinkDatabase::class.java, NAME).build()
    }
}
