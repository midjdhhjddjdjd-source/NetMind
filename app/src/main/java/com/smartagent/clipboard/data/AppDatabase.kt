package com.smartagent.clipboard.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.smartagent.clipboard.layer3.ScheduleEntity
import com.smartagent.clipboard.layer3.ScheduleDao

@Database(
    entities = [ActionLogEntity::class, ScheduleEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun actionLogDao(): ActionLogDao
    abstract fun scheduleDao(): ScheduleDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "smart_agent.db",
                ).build().also { instance = it }
            }
    }
}
