package com.nottik.app.utils

import android.content.Context
import com.nottik.app.db.AppDatabase
import java.io.File

object MediaCleanup {
    // Caller holds DataGuard.mutex.
    suspend fun prune(context: Context, db: AppDatabase): Long {
        val referenced = db.notificationDao().getAllMediaPaths().filterNotNull().toSet()
        var bytes = 0L
        for (dir in listOf("media", "app_icons")) {
            File(context.filesDir, dir).listFiles()?.forEach { file ->
                if (file.isFile && file.absolutePath !in referenced) {
                    val size = file.length()
                    if (file.delete()) bytes += size
                }
            }
        }
        return bytes
    }
}
