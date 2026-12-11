package com.nottik.app.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.nottik.app.models.NotificationRecord
import com.nottik.app.models.NotificationRevision
import com.nottik.app.models.AppMetadata
import com.nottik.app.models.NotificationSearch

@Database(entities = [NotificationRecord::class, NotificationRevision::class, AppMetadata::class, NotificationSearch::class], version = 5, exportSchema = true)
abstract class AppDatabase : RoomDatabase() {

    abstract fun notificationDao(): NotificationDao
    abstract fun appMetadataDao(): AppMetadataDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null
        
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE notification_records ADD COLUMN sender_name TEXT")
                db.execSQL("ALTER TABLE notification_revisions ADD COLUMN media_path TEXT")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS index_notification_records_notification_key ON notification_records(notification_key)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_notification_records_history_order ON notification_records(is_group_summary, last_update_time)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_notification_records_category_order ON notification_records(is_group_summary, custom_category, last_update_time)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_notification_records_package_retention ON notification_records(package_name, last_update_time)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_notification_revisions_latest ON notification_revisions(parent_record_id, capture_timestamp)")
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS notification_search USING FTS4(title, text, big_text, summary_text, sub_text, conversation_title, tokenize=unicode61, content=notification_revisions)")
                db.execSQL("INSERT INTO notification_search(notification_search) VALUES('rebuild')")
            }
        }

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE?.let { return it }
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "nottik_database"
                )
                .addMigrations(MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                .build()
                INSTANCE = instance
                instance
            }
        }
    }
}