package com.nottik.app.worker

import android.content.Context
import androidx.room.withTransaction
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.nottik.app.db.AppDatabase
import com.nottik.app.utils.DataGuard
import com.nottik.app.utils.RetentionPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.withLock
import java.io.File

class CleanupWorker(appContext: Context, workerParams: WorkerParameters) :
    CoroutineWorker(appContext, workerParams) {
    override suspend fun doWork(): Result = try {
        DataGuard.mutex.withLock {
            val db = AppDatabase.getDatabase(applicationContext)
            val dao = db.notificationDao()
            val now = System.currentTimeMillis()
            val prefs = applicationContext.getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE)
            val defaultDays = RetentionPolicy.days(prefs.getString("flutter.retention_period", null))
            db.withTransaction {
                for (meta in db.appMetadataDao().getAllAppMetadata()) {
                    val days = meta.retentionDays
                    if (days != null && days in 1..36500) {
                        dao.deleteRecordsOlderThanForPackage(now - days * 86_400_000L, meta.packageName)
                    }
                }
                if (defaultDays != null) dao.deleteRecordsOlderThanDefault(now - defaultDays * 86_400_000L)
            }
            DataGuard.historyChanged()
            // Never delete a file still referenced by any surviving revision.
            val referenced = dao.getAllMediaPaths().filterNotNull().toSet()
            for (directory in listOf("media", "app_icons")) {
                File(applicationContext.filesDir, directory).listFiles()?.forEach { file ->
                    if (file.isFile && file.absolutePath !in referenced &&
                        file.lastModified() < now - 86_400_000L) file.delete()
                }
            }
        }
        Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.retry()
    }
}
