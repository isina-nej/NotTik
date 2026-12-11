package com.nottik.app.utils

import android.content.Context
import android.net.Uri
import com.nottik.app.db.AppDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock
import com.google.gson.Gson
import java.io.File
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object ExportUtils {
    private val gson = Gson()

    // Stream a versioned logical snapshot; no record limit and no raw WAL copying.
    private suspend fun writeSnapshot(context: Context, output: OutputStream) {
        val db = AppDatabase.getDatabase(context)
        val dao = db.notificationDao()
        val writer = output.bufferedWriter(Charsets.UTF_8)
        writer.write("{\"format\":\"nottik-logical-v1\",\"apps\":")
        writer.write(gson.toJson(db.appMetadataDao().getAllAppMetadata()))
        writer.write(",\"records\":[")
        var cursor = 0L
        var first = true
        while (true) {
            val page = dao.exportPage(cursor, 100)
            if (page.isEmpty()) break
            for (record in page) {
                if (!first) writer.write(",")
                first = false
                writer.write("{\"record\":")
                writer.write(gson.toJson(record))
                writer.write(",\"revisions\":[")
                var firstRevision = true
                for (revision in dao.getRevisionsByRecordId(record.id)) {
                    if (!firstRevision) writer.write(",")
                    firstRevision = false
                    writer.write(gson.toJson(revision))
                }
                writer.write("]}")
                cursor = record.id
            }
        }
        writer.write("]}")
        writer.flush()
    }

    private suspend fun writeCsv(context: Context, output: OutputStream) {
        val dao = AppDatabase.getDatabase(context).notificationDao()
        val writer = output.bufferedWriter(Charsets.UTF_8)
        writer.write("\uFEFF")
        writer.write("record_id,package,app,sender,posted_ms,captured_ms,title,text,big_text,category\r\n")
        var cursor = 0L
        while (true) {
            val page = dao.exportPage(cursor, 100)
            if (page.isEmpty()) break
            for (record in page) {
                for (revision in dao.getRevisionsByRecordId(record.id)) {
                    val fields = listOf(record.id.toString(), record.packageName, record.appName,
                        record.senderName, record.postTime.toString(), revision.captureTimestamp.toString(),
                        revision.title, revision.text, revision.bigText, revision.category)
                    writer.write(fields.joinToString(",") { CsvFields.encode(it) })
                    writer.write("\r\n")
                }
                cursor = record.id
            }
        }
        writer.flush()
    }

    suspend fun exportToCsv(context: Context, uri: Uri): Result<Unit> = export(context, uri, "csv")

    private suspend fun writeZip(context: Context, output: OutputStream) {
        ZipOutputStream(output).use { zos ->
            zos.putNextEntry(ZipEntry("history.json"))
            writeSnapshot(context, zos)
            zos.closeEntry()
            val paths = AppDatabase.getDatabase(context).notificationDao()
                .getAllMediaPaths().filterNotNull().distinct()
            val base = context.filesDir.canonicalFile
            for (path in paths) {
                val media = File(path).canonicalFile
                val folder = media.parentFile ?: continue
                if (folder.parentFile != base || folder.name !in setOf("media", "app_icons") ||
                    !media.isFile) continue
                zos.putNextEntry(ZipEntry("${folder.name}/${media.name}"))
                val decoded = MediaVault.read(context, media.absolutePath) ?: error("Missing media")
                zos.write(decoded)
                decoded.fill(0)
                zos.closeEntry()
            }
        }
    }

    suspend fun encryptedBackup(context: Context, uri: Uri, password: CharArray): Result<Unit> =
        export(context, uri, "secure", password)

    private suspend fun export(context: Context, uri: Uri, type: String, password: CharArray? = null): Result<Unit> =
        withContext(Dispatchers.IO) {
            val snapshot = try { File.createTempFile("nottik-export-", ".tmp", context.cacheDir) }
                catch (e: Exception) { return@withContext Result.failure(e) }
            val ephemeral = if (type == "secure") null else EphemeralExportFile()
            try {
                DataGuard.mutex.withLock {
                    (ephemeral?.writer(snapshot) ?: snapshot.outputStream()).use { file ->
                        if (type == "json") writeSnapshot(context, file)
                        else if (type == "csv") writeCsv(context, file)
                        else if (type == "secure") {
                            PortableBackup.encryptingStream(file, requireNotNull(password)).use {
                                writeZip(context, it)
                            }
                        } else writeZip(context, file)
                    }
                }
                val dest = context.contentResolver.openOutputStream(uri, "w")
                    ?: error("Unable to open export destination")
                dest.use { out ->
                    if (ephemeral != null) ephemeral.copyPlain(snapshot, out)
                    else snapshot.inputStream().use { it.copyTo(out) }
                }
                Result.success(Unit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            } finally {
                ephemeral?.destroy()
                snapshot.delete()
            }
        }

    suspend fun exportToJson(context: Context, uri: Uri): Result<Unit> = export(context, uri, "json")

    suspend fun backupDatabaseToZip(context: Context, uri: Uri): Result<Unit> = export(context, uri, "zip")
}
