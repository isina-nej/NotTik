package com.nottik.app

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nottik.app.db.AppDatabase
import com.nottik.app.models.AppMetadata
import com.nottik.app.models.NotificationRecord
import com.nottik.app.models.NotificationRevision
import com.nottik.app.utils.MediaVault
import com.nottik.app.utils.SearchTerms
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.SecureRandom
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class EncryptedStorageTest {
    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private inline fun <T> AppDatabase.useDb(block: (AppDatabase) -> T): T =
        try { block(this) } finally { close() }

    @Test fun v4MigrationAndEncryptedCopyPreserveHistoryAndFts() = runBlocking(Dispatchers.IO) {
        System.loadLibrary("sqlcipher")
        val prefix = "test-" + UUID.randomUUID().toString()
        val oldName = "$prefix-plain.db"
        val newName = "$prefix-encrypted.db"
        val passphrase = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val record = NotificationRecord(
            id = 81, notificationKey = "fixture", packageName = "test.example", appName = "Example",
            notificationId = 1, postTime = 1000, firstCapturedTime = 1000, lastUpdateTime = 2000
        )
        val revision = NotificationRevision(
            id = 91, parentRecordId = 81, captureTimestamp = 2000, contentHash = "a".repeat(64),
            title = "سلام", text = "hello world", subText = null, bigText = null,
            summaryText = null, infoText = null, textLines = null, conversationTitle = null,
            messagingMessages = null, category = "msg", largeIconPath = null, bigPicturePath = null,
            appIconPath = null
        )
        try {
            AppDatabase.open(context, oldName, staging = true).useDb { db ->
                db.openHelper.writableDatabase.query("SELECT sql FROM sqlite_master WHERE name = 'notification_search'").use { cursor ->
                    check(cursor.moveToFirst())
                    android.util.Log.i("NotTikMigrationTest", "Fresh Room FTS DDL: " + cursor.getString(0))
                }
                db.notificationDao().insertRecord(record)
                db.notificationDao().insertRevision(revision)
                db.appMetadataDao().insertAppMetadata(AppMetadata("test.example", "Example", false, 90))
            }
            // Build a v4 fixture from the real table definitions, excluding only the new FTS structures.
            android.database.sqlite.SQLiteDatabase.openDatabase(
                context.getDatabasePath(oldName).absolutePath, null,
                android.database.sqlite.SQLiteDatabase.OPEN_READWRITE
            ).use { db ->
                val triggers = mutableListOf<String>()
                db.rawQuery("SELECT name FROM sqlite_master WHERE type='trigger' AND name LIKE 'room_fts_content_sync_%'", null).use {
                    while (it.moveToNext()) triggers.add(it.getString(0))
                }
                triggers.forEach { name -> db.execSQL("DROP TRIGGER IF EXISTS `" + name.replace("`", "``") + "`") }
                db.execSQL("DROP TABLE notification_search")
                db.version = 4
            }
            AppDatabase.open(context, oldName, staging = true).useDb { source ->
                val dao = source.notificationDao()
                assertEquals(record, dao.getRecordById(81))
                assertEquals(listOf(revision), dao.getRevisionsByRecordId(81))
                assertEquals("Single Persian term after migration", 1, dao.getHistoryPreviewPaginated(0, 20, "سلام", null, SearchTerms.prefixQuery("سلام")).size)
                assertEquals("Single English prefix after migration", 1, dao.getHistoryPreviewPaginated(0, 20, "hell", null, SearchTerms.prefixQuery("hell")).size)
                assertEquals("Cross-column bilingual AND after migration", 1, dao.getHistoryPreviewPaginated(0, 20, "سلام hell", null,
                    SearchTerms.prefixQuery("سلام hell")).size)
                AppDatabase.open(context, newName, passphrase, staging = true).useDb { target ->
                    AppDatabase.copyAndVerify(source, target)
                }
            }
            val file = context.getDatabasePath(newName)
            assertFalse(file.inputStream().use { input ->
                val head = ByteArray(16)
                input.read(head)
                head.contentEquals("SQLite format 3\u0000".toByteArray())
            })
            AppDatabase.open(context, newName, passphrase).useDb { db ->
                val dao = db.notificationDao()
                assertEquals(record, dao.getRecordById(81))
                assertEquals(1, dao.getHistoryPreviewPaginated(0, 20, "hell", null,
                    SearchTerms.prefixQuery("hell")).size)
                dao.deleteRecord(81)
                assertEquals(0L, dao.revisionCount())
                assertTrue(dao.getHistoryPreviewPaginated(0, 20, "hell", null,
                    SearchTerms.prefixQuery("hell")).isEmpty())
            }
            val wrong = ByteArray(32).also { SecureRandom().nextBytes(it) }
            try {
                AppDatabase.open(context, newName, wrong).useDb { db ->
                    var rejected = false
                    try { db.notificationDao().recordCount() } catch (_: Exception) { rejected = true }
                    assertTrue("Wrong key must fail", rejected)
                }
            } finally { wrong.fill(0) }
        } finally {
            passphrase.fill(0)
            context.deleteDatabase(oldName)
            context.deleteDatabase(newName)
        }
    }

    @Test fun legacyImageMigrationAndTamperDetection() {
        val dir = File(context.filesDir, "media").apply { mkdirs() }
        val file = File(dir, "test_" + UUID.randomUUID().toString() + ".png")
        val clear = ByteArray(1024).also { SecureRandom().nextBytes(it) }
        try {
            file.writeBytes(clear)
            assertArrayEquals(clear, MediaVault.read(context, file.absolutePath))
            val ciphertext = file.readBytes()
            assertFalse(ciphertext.contentEquals(clear))
            ciphertext[ciphertext.lastIndex] = (ciphertext.last().toInt() xor 1).toByte()
            file.writeBytes(ciphertext)
            var rejected = false
            try { MediaVault.read(context, file.absolutePath) } catch (_: Exception) { rejected = true }
            assertTrue("Tampered ciphertext must fail", rejected)
        } finally { file.delete(); clear.fill(0) }
    }
}
