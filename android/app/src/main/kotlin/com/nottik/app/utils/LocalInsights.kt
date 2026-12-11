package com.nottik.app.utils

import android.content.Context
import com.nottik.app.db.AppDatabase
import androidx.room.withTransaction
import java.io.File
import java.util.Calendar

object LocalInsights {
    suspend fun snapshot(context: Context, db: AppDatabase): Map<String, Any> {
        val since = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, -6)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        return db.withTransaction {
            val dao = db.notificationDao()
            val apps = dao.appCounts(since).map { mapOf("package" to it.packageName, "name" to (it.appName ?: it.packageName), "count" to it.count) }
            val days = dao.dayCounts(since).map { mapOf("day" to it.day, "count" to it.count) }
            val categories = dao.categoryCounts(since).map { mapOf("category" to (it.category ?: "other"), "count" to it.count) }
            val mediaBytes = listOf("media", "app_icons").sumOf { folder ->
                File(context.filesDir, folder).listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
            }
            val dbBytes = listOf(AppDatabase.SECURE_NAME, AppDatabase.SECURE_NAME + "-wal", AppDatabase.SECURE_NAME + "-shm").sumOf {
                context.getDatabasePath(it).length()
            }
            mapOf("records" to dao.recordCount(), "revisions" to dao.revisionCount(),
                "apps" to apps, "days" to days, "categories" to categories,
                "allApps" to dao.appCounts(0L).map { mapOf("package" to it.packageName, "name" to (it.appName ?: it.packageName), "count" to it.count) },
                "mediaBytes" to mediaBytes, "databaseBytes" to dbBytes)
        }
    }
}
