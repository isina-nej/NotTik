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
import com.nottik.app.utils.KeyVault
import com.nottik.app.utils.MediaVault
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import androidx.room.withTransaction
import java.nio.file.Files
import java.nio.file.StandardCopyOption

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
                // Room validates FTS options as literal strings, including quoted content table names.
                db.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS `notification_search` USING FTS4(`title` TEXT, `text` TEXT, `big_text` TEXT, `summary_text` TEXT, `sub_text` TEXT, `conversation_title` TEXT, tokenize=unicode61, content=`notification_revisions`)")
                db.execSQL("INSERT INTO notification_search(notification_search) VALUES('rebuild')")
            }
        }

        const val SECURE_NAME = "nottik_secure.db"
        private const val LEGACY_NAME = "nottik_database"
        private const val STAGING_NAME = "nottik_secure_migration.db"

        internal fun open(context: Context, name: String, passphrase: ByteArray? = null,
                         staging: Boolean = false): AppDatabase {
            val builder = Room.databaseBuilder(context, AppDatabase::class.java, name)
                .addMigrations(MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
            if (passphrase != null) builder.openHelperFactory(SupportOpenHelperFactory(passphrase.copyOf()))
            if (staging) builder.setJournalMode(JournalMode.TRUNCATE)
            return builder.build()
        }

        private fun verifyIntegrity(db: AppDatabase) {
            db.openHelper.writableDatabase.query("PRAGMA integrity_check").use { cursor ->
                check(cursor.moveToFirst() && cursor.getString(0) == "ok") { "Database integrity check failed" }
            }
        }

        internal suspend fun verifyCopy(source: AppDatabase, target: AppDatabase) {
            val old = source.notificationDao()
            val fresh = target.notificationDao()
            check(old.recordCount() == fresh.recordCount())
            check(old.revisionCount() == fresh.revisionCount())
            check(source.appMetadataDao().getAllAppMetadata().sortedBy { it.packageName } ==
                target.appMetadataDao().getAllAppMetadata().sortedBy { it.packageName })
            var cursor = 0L
            while (true) {
                val page = old.exportPage(cursor, 100)
                if (page.isEmpty()) break
                for (record in page) {
                    check(fresh.getRecordById(record.id) == record)
                    check(old.getRevisionsByRecordId(record.id) == fresh.getRevisionsByRecordId(record.id))
                    cursor = record.id
                }
            }
            verifyIntegrity(target)
        }

        internal suspend fun copyAndVerify(source: AppDatabase, target: AppDatabase) {
            check(target.notificationDao().recordCount() == 0L && target.notificationDao().revisionCount() == 0L)
            for (meta in source.appMetadataDao().getAllAppMetadata())
                target.appMetadataDao().insertAppMetadata(meta)
            var cursor = 0L
            while (true) {
                val page = source.notificationDao().exportPage(cursor, 100)
                if (page.isEmpty()) break
                for (record in page) {
                    val revisions = source.notificationDao().getRevisionsByRecordId(record.id)
                    target.withTransaction {
                        target.notificationDao().insertRecord(record)
                        for (revision in revisions) target.notificationDao().insertRevision(revision)
                    }
                    cursor = record.id
                }
            }
            verifyCopy(source, target)
        }

        private suspend fun prepare(context: Context): AppDatabase {
            System.loadLibrary("sqlcipher")
            val legacy = context.getDatabasePath(LEGACY_NAME)
            val secure = context.getDatabasePath(SECURE_NAME)
            val stage = context.getDatabasePath(STAGING_NAME)
            val passphrase = KeyVault.databasePassphrase(context, secure.exists())
            try {
                MediaVault.migrateLegacyFiles(context)
                if (legacy.exists() && !secure.exists()) {
                    // A stale staging copy is disposable; the original is always preserved.
                    context.deleteDatabase(STAGING_NAME)
                    val source = open(context, LEGACY_NAME)
                    val target = open(context, STAGING_NAME, passphrase, staging = true)
                    try {
                        copyAndVerify(source, target)
                    } finally {
                        target.close()
                        source.close()
                    }
                    Files.move(stage.toPath(), secure.toPath(), StandardCopyOption.ATOMIC_MOVE)
                }
                val result = open(context, SECURE_NAME, passphrase)
                try {
                    // Detect missing/incorrect key and schema problems before exposing the database.
                    result.openHelper.writableDatabase.query("SELECT COUNT(*) FROM notification_records").use {
                        check(it.moveToFirst())
                    }
                    if (legacy.exists()) {
                        val source = open(context, LEGACY_NAME)
                        try { verifyCopy(source, result) } finally { source.close() }
                        // Never remove the original until the encrypted copy opens and matches exactly.
                        check(context.deleteDatabase(LEGACY_NAME) || !legacy.exists()) { "Legacy cleanup failed" }
                    }
                    return result
                } catch (e: Exception) {
                    result.close()
                    throw e
                }
            } finally { passphrase.fill(0) }
        }

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE?.let { return it }
                // Callers initialize on background threads; Room migration must never block the UI.
                val instance = runBlocking(Dispatchers.IO) { prepare(context.applicationContext) }
                INSTANCE = instance
                instance
            }
        }
    }
}