package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [PhotoEntity::class], version = 2, exportSchema = false)
abstract class SnaporaDatabase : RoomDatabase() {
    abstract fun photoDao(): PhotoDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_photos_createdAt` ON `photos` (`createdAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_photos_isFavorite_createdAt` ON `photos` (`isFavorite`, `createdAt`)")
            }
        }

        @Volatile
        private var INSTANCE: SnaporaDatabase? = null

        fun getInstance(context: Context): SnaporaDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    SnaporaDatabase::class.java,
                    "snapora_local.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
