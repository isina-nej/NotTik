package com.nottik.app.utils

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.nottik.app.db.AppDatabase
import com.nottik.app.models.NotificationRecord
import com.nottik.app.models.NotificationRevision
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/** Merge logical v1 archives. Never overwrite or delete the user's current records. */
object ArchiveRestore {
    private const val MAX_TOTAL = 256L * 1024 * 1024
    private const val MAX_JSON = 24L * 1024 * 1024
    private const val MAX_MEDIA = 16L * 1024 * 1024
    private const val MAX_ENTRIES = 12000
    private const val MAX_RECORDS = 50000
    private const val MAX_REVISIONS = 100000
    private val mediaName = Regex("(media|app_icons)/[A-Za-z0-9_.-]{1,180}")

    suspend fun restore(context: Context, uri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        val staging = java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(), "restore-").toFile()
        val created = mutableListOf<File>()
        var committed = false
        try {
            val staged = linkedMapOf<String, File>()
            var total = 0L
            val source = context.contentResolver.openInputStream(uri) ?: error("Cannot open archive")
            ZipInputStream(source.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name
                    require(!entry.isDirectory && (name == "history.json" || mediaName.matches(name)))
                    require(!name.split('/').any { it == "." || it == ".." })
                    require(name !in staged && staged.size < MAX_ENTRIES)
                    val target = File(staging, staged.size.toString())
                    val max = if (name == "history.json") MAX_JSON else MAX_MEDIA
                    var count = 0L
                    target.outputStream().use { out ->
                        val buffer = ByteArray(8192)
                        while (true) {
                            val n = zip.read(buffer)
                            if (n < 0) break
                            count += n
                            total += n
                            require(count <= max && total <= MAX_TOTAL)
                            out.write(buffer, 0, n)
                        }
                    }
                    staged[name] = target
                    zip.closeEntry()
                }
            }
            val json = staged["history.json"] ?: error("Missing history.json")
            val root = json.reader(Charsets.UTF_8).use { JsonParser.parseReader(it).asJsonObject }
            require(root.str("format") == "nottik-logical-v1")
            val records = root.getAsJsonArray("records") ?: error("Missing records")
            require(records.size() <= MAX_RECORDS)
            var revisionCount = 0
            for (row in records) {
                val revisions = row.asJsonObject.getAsJsonArray("revisions") ?: error("Missing revisions")
                revisionCount += revisions.size()
                require(revisionCount <= MAX_REVISIONS)
            }
            DataGuard.mutex.withLock {
                val db = AppDatabase.getDatabase(context)
                val dao = db.notificationDao()
                val mediaMap = mutableMapOf<String, String>()
                // Validate actual image types and decode bounds before copying, not names supplied by the ZIP.
                fun localPath(original: String?): String? {
                    if (original.isNullOrBlank()) return null
                    val normalized = original.replace('\\', '/')
                    val key = normalized.split('/').takeLast(2).joinToString("/")
                    mediaMap[key]?.let { return it }
                    val src = staged[key] ?: return null
                    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    android.graphics.BitmapFactory.decodeFile(src.absolutePath, bounds)
                    if (bounds.outWidth !in 1..8192 || bounds.outHeight !in 1..8192 ||
                        bounds.outWidth.toLong() * bounds.outHeight > 32_000_000L) return null
                    val ext = when (bounds.outMimeType) {
                        "image/jpeg" -> "jpg"
                        "image/png" -> "png"
                        "image/webp" -> "webp"
                        "image/gif" -> "gif"
                        "image/heif", "image/heic" -> "heic"
                        else -> return null
                    }
                    val digest = MessageDigest.getInstance("SHA-256")
                    src.inputStream().use { input ->
                        val buf = ByteArray(8192)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            digest.update(buf, 0, n)
                        }
                    }
                    val hash = digest.digest().joinToString("") { "%02x".format(it) }
                    val dir = File(context.filesDir, key.substringBefore('/'))
                    require(dir.exists() || dir.mkdirs())
                    val target = File(dir, "restored_$hash.$ext")
                    if (!target.exists()) {
                        val atomic = android.util.AtomicFile(target)
                        val stream = atomic.startWrite()
                        try {
                            src.inputStream().use { it.copyTo(stream) }
                            atomic.finishWrite(stream)
                            created.add(target)
                        } catch (e: Exception) {
                            atomic.failWrite(stream)
                            throw e
                        }
                    }
                    return target.absolutePath.also { mediaMap[key] = it }
                }
                db.withTransaction {
                    for (item in records) {
                        val row = item.asJsonObject
                        val r = row.getAsJsonObject("record") ?: error("Missing record")
                        val key = r.required("notificationKey", 4096)
                        val pkg = r.required("packageName", 512)
                        val captured = r.time("firstCapturedTime")
                        val existing = dao.findImportedRecord(key, captured)
                        val id = existing?.id ?: dao.insertRecord(NotificationRecord(
                            notificationKey = key, packageName = pkg,
                            appName = r.str("appName"), notificationId = r.long("notificationId").toInt(),
                            tag = r.str("tag"), postTime = r.time("postTime"),
                            firstCapturedTime = captured,
                            lastUpdateTime = r.time("lastUpdateTime").coerceAtLeast(captured),
                            groupKey = r.str("groupKey"), channelId = r.str("channelId"),
                            priority = r.long("priority").toInt(), visibility = r.long("visibility").toInt(),
                            isOngoing = false, isClearable = r.bool("isClearable"),
                            isGroupSummary = false, isRemoved = true,
                            removalReason = r.get("removalReason")?.takeUnless { it.isJsonNull }?.asInt,
                            customCategory = r.str("customCategory"), senderName = r.str("senderName")
                        ))
                        for (v in row.getAsJsonArray("revisions")) {
                            val rev = v.asJsonObject
                            val time = rev.time("captureTimestamp")
                            val hash = rev.required("contentHash", 128)
                            require(hash.matches(Regex("[a-fA-F0-9]{64}")))
                            if (dao.countMatchingRevision(id, time, hash) > 0) continue
                            dao.insertRevision(NotificationRevision(
                                parentRecordId = id, captureTimestamp = time, contentHash = hash,
                                title = rev.str("title"), text = rev.str("text"), subText = rev.str("subText"),
                                bigText = rev.str("bigText"), summaryText = rev.str("summaryText"),
                                infoText = rev.str("infoText"), textLines = rev.str("textLines"),
                                conversationTitle = rev.str("conversationTitle"), messagingMessages = rev.str("messagingMessages"),
                                progressMax = rev.long("progressMax").toInt(),
                                progressValue = rev.long("progressValue").toInt(),
                                progressIndeterminate = rev.bool("progressIndeterminate"),
                                category = rev.str("category"), largeIconPath = localPath(rev.str("largeIconPath")),
                                bigPicturePath = localPath(rev.str("bigPicturePath")),
                                appIconPath = localPath(rev.str("appIconPath")),
                                mediaPath = localPath(rev.str("mediaPath"))
                            ))
                        }
                    }
                }
                committed = true
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalArgumentException("Invalid or unsupported NotTik archive"))
        } finally {
            if (!committed) created.forEach { it.delete() }
            staging.deleteRecursively()
        }
    }

    private fun JsonObject.str(name: String): String? =
        get(name)?.takeUnless { it.isJsonNull }?.let {
            require(it.isJsonPrimitive && it.asJsonPrimitive.isString)
            it.asString.also { value -> require(value.length <= 1_000_000) }
        }
    private fun JsonObject.required(name: String, limit: Int): String =
        (str(name) ?: error("Missing field")).also { require(it.isNotBlank() && it.length <= limit) }
    private fun JsonObject.long(name: String): Long = get(name)?.takeUnless { it.isJsonNull }?.asLong ?: 0L
    private fun JsonObject.time(name: String): Long = long(name).also { require(it >= 0L) }
    private fun JsonObject.bool(name: String): Boolean = get(name)?.takeUnless { it.isJsonNull }?.asBoolean ?: false
}
