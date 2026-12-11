package com.nottik.app

import android.content.ComponentName
import android.content.Intent
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import com.nottik.app.bridge.*
import com.nottik.app.db.AppDatabase
import com.nottik.app.service.NottikNotificationListener
import com.nottik.app.utils.NotificationImageExtractor
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import kotlinx.coroutines.*

import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.nottik.app.worker.CleanupWorker
import com.nottik.app.utils.NativeLogger
import java.util.concurrent.TimeUnit
import com.nottik.app.utils.DataGuard
import kotlinx.coroutines.sync.withLock
import io.flutter.plugin.common.MethodChannel
import io.flutter.plugin.common.EventChannel
import com.nottik.app.utils.LocalClassifier
import com.nottik.app.utils.PrivacyLock
import com.nottik.app.utils.SearchTerms
import com.nottik.app.utils.LocalInsights
import com.nottik.app.utils.LocalDigest
import com.nottik.app.utils.MediaCleanup
import com.nottik.app.utils.MediaVault

class MainActivity : FlutterActivity(), NotificationBridge {
    private val scope = CoroutineScope(Dispatchers.Main + Job())
    private val database by lazy { AppDatabase.getDatabase(applicationContext) }
    private val privacyLock by lazy { PrivacyLock(this) }
    private var toolsChannel: MethodChannel? = null
    private var eventsChannel: EventChannel? = null
    private var eventsJob: Job? = null

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        NativeLogger.init(applicationContext)
        NativeLogger.info("MainActivity", "Flutter Engine configured")
        
        NotificationBridge.setUp(flutterEngine.dartExecutor.binaryMessenger, this)
        eventsChannel = EventChannel(flutterEngine.dartExecutor.binaryMessenger, "nottik/changes").also {
            it.setStreamHandler(object : EventChannel.StreamHandler {
                override fun onListen(arguments: Any?, sink: EventChannel.EventSink) {
                    eventsJob?.cancel()
                    eventsJob = scope.launch { DataGuard.changes.collect { signal -> sink.success(signal) } }
                }
                override fun onCancel(arguments: Any?) { eventsJob?.cancel(); eventsJob = null }
            })
        }
        toolsChannel = MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "nottik/local_tools").also { channel ->
            channel.setMethodCallHandler { call, result ->
                when (call.method) {
                    "lockStatus" -> result.success(privacyLock.enabled)
                    "setLock" -> privacyLock.change(call.argument<Boolean>("enabled") == true, result)
                    "encryptedBackup", "encryptedRestore" -> {
                        val password = call.argument<String>("password")?.toCharArray()
                        if (password == null || password.size !in 12..128) {
                            password?.fill('\u0000')
                            result.error("password", "Password must contain 12–128 characters", null)
                        } else {
                            beginExport(if (call.method == "encryptedBackup") "secure" else "restore_secure", password) {
                                if (it.isSuccess) result.success(null)
                                else result.error("archive", "Backup or restore failed", null)
                            }
                        }
                    }
                    else -> {
                        if (!privacyLock.canAccess) { result.error("locked", "Unlock NotTik", null); return@setMethodCallHandler }
                        scope.launch {
                            try {
                                val value = withContext(Dispatchers.IO) {
                                    when (call.method) {
                                        "insights" -> LocalInsights.snapshot(applicationContext, database)
                                        "readImage" -> MediaVault.read(applicationContext, requireNotNull(call.argument<String>("path")))
                                        "digest" -> LocalDigest.select(database.notificationDao()
                                            .digestRows(System.currentTimeMillis() - 86_400_000L)
                                            .map { LocalDigest.Entry(it.appName ?: it.packageName, listOfNotNull(it.title, it.text).joinToString("\n"), it.timestamp) })
                                            .map { entry ->
                                                val prediction = LocalClassifier.classify(entry.text)
                                                mapOf("app" to entry.app, "text" to entry.text, "timestamp" to entry.timestamp,
                                                    "category" to prediction.category, "confidence" to prediction.confidence)
                                            }
                                        "deleteAll" -> DataGuard.mutex.withLock {
                                            val count = database.notificationDao().deleteAllRecords()
                                            MediaCleanup.prune(applicationContext, database)
                                            DataGuard.historyChanged()
                                            count
                                        }
                                        "prune" -> DataGuard.mutex.withLock {
                                            MediaCleanup.prune(applicationContext, database)
                                        }
                                        "deleteApp" -> DataGuard.mutex.withLock {
                                            val count = database.notificationDao().deleteAppHistory(requireNotNull(call.argument<String>("package")))
                                            MediaCleanup.prune(applicationContext, database)
                                            DataGuard.historyChanged()
                                            count
                                        }
                                        "deleteRecord" -> DataGuard.mutex.withLock {
                                            val count = database.notificationDao().deleteRecord(requireNotNull(call.argument<Number>("id")).toLong())
                                            MediaCleanup.prune(applicationContext, database)
                                            DataGuard.historyChanged()
                                            count
                                        }
                                        else -> null
                                    }
                                }
                                if (call.method in setOf("insights", "readImage", "digest", "deleteAll", "prune", "deleteApp", "deleteRecord")) result.success(value)
                                else result.notImplemented()
                            } catch (e: CancellationException) { throw e }
                            catch (_: Exception) { result.error("operation_failed", "Local operation failed", null) }
                        }
                    }
                }
            }
        }
        
        // Schedule daily cleanup
        val cleanupRequest = PeriodicWorkRequestBuilder<CleanupWorker>(1, TimeUnit.DAYS)
            .build()
        WorkManager.getInstance(applicationContext).enqueueUniquePeriodicWork(
            "DailyCleanup",
            ExistingPeriodicWorkPolicy.KEEP,
            cleanupRequest
        )
    }

    override fun onResume() {
        super.onResume()
        privacyLock.onResume()
    }

    override fun onPause() {
        privacyLock.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        eventsJob?.cancel()
        eventsChannel?.setStreamHandler(null)
        toolsChannel?.setMethodCallHandler(null)
        privacyLock.destroy()
        exportPassword?.fill('\u0000')
        scope.cancel()
        super.onDestroy()
    }

    override fun isListenerConnected(): Boolean {
        val packageNames = NotificationManagerCompat.getEnabledListenerPackages(this)
        return packageNames.contains(packageName)
    }

    override fun openListenerSettings() {
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
        startActivity(intent)
    }

    override fun requestRebind() {
        val component = ComponentName(this, NottikNotificationListener::class.java)
        android.service.notification.NotificationListenerService.requestRebind(component)
    }

    override fun getListenerDiagnostics(callback: (Result<ListenerDiagnostics>) -> Unit) {
        val diag = ListenerDiagnostics(
            isRunning = NottikNotificationListener.isRunning,
            hasError = NottikNotificationListener.lastError != null,
            errorMessage = NottikNotificationListener.lastError
        )
        callback(Result.success(diag))
    }

    override fun getLatestHistory(
        offset: Long,
        limit: Long,
        searchQuery: String?,
        category: String?,
        callback: (Result<PaginatedResult>) -> Unit
    ) {
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val rows = database.notificationDao()
                        .getHistoryPreviewPaginated(offset.coerceAtLeast(0), limit.coerceIn(1, 100), searchQuery?.take(512), category, SearchTerms.prefixQuery(searchQuery))
                    val items = rows.map { row ->
                        val record = row.record
                        val previewText = row.latestText
                            ?: row.latestBigText
                            ?: row.latestSummaryText
                            ?: row.latestSubText
                        val iconPath = row.latestAppIconPath
                            ?: row.latestLargeIconPath
                            ?: NotificationImageExtractor.extractAndSaveAppIcon(
                                applicationContext,
                                record.packageName
                            )
                        NativeNotificationRecord(
                            id = record.id,
                            notificationKey = record.notificationKey,
                            packageName = record.packageName,
                            appName = record.appName,
                            notificationId = record.notificationId.toLong(),
                            tag = record.tag,
                            postTime = record.postTime,
                            firstCapturedTime = record.firstCapturedTime,
                            lastUpdateTime = record.lastUpdateTime,
                            groupKey = record.groupKey,
                            channelId = record.channelId,
                            priority = record.priority.toLong(),
                            visibility = record.visibility.toLong(),
                            isOngoing = record.isOngoing,
                            isClearable = record.isClearable,
                            isGroupSummary = record.isGroupSummary,
                            isRemoved = record.isRemoved,
                            removalReason = record.removalReason?.toLong(),
                            senderName = record.senderName,
                            latestTitle = row.latestTitle ?: record.senderName,
                            latestText = previewText,
                            appIconPath = iconPath,
                            mediaPath = row.latestMediaPath
                        )
                    }
                    PaginatedResult(
                        items = items,
                        hasMore = rows.size == limit.toInt()
                    )
                }
                callback(Result.success(result))
            } catch (e: Exception) {
                callback(Result.failure(e))
            }
        }
    }

    override fun getRecordDetails(
        id: Long,
        callback: (Result<NativeNotificationRecord?>) -> Unit
    ) {
        scope.launch {
            try {
                val detail = withContext(Dispatchers.IO) {
                    database.notificationDao().getRecordById(id)
                }
                
                if (detail == null) {
                    callback(Result.success(null))
                    return@launch
                }

                val latest = withContext(Dispatchers.IO) {
                    database.notificationDao().getLatestRevision(detail.id)
                }
                
                callback(Result.success(NativeNotificationRecord(
                    id = detail.id,
                    notificationKey = detail.notificationKey,
                    packageName = detail.packageName,
                    appName = detail.appName,
                    notificationId = detail.notificationId.toLong(),
                    tag = detail.tag,
                    postTime = detail.postTime,
                    firstCapturedTime = detail.firstCapturedTime,
                    lastUpdateTime = detail.lastUpdateTime,
                    groupKey = detail.groupKey,
                    channelId = detail.channelId,
                    priority = detail.priority.toLong(),
                    visibility = detail.visibility.toLong(),
                    isOngoing = detail.isOngoing,
                    isClearable = detail.isClearable,
                    isGroupSummary = detail.isGroupSummary,
                    isRemoved = detail.isRemoved,
                    removalReason = detail.removalReason?.toLong(),
                    senderName = detail.senderName,
                    latestTitle = latest?.title ?: detail.senderName,
                    latestText = latest?.text ?: latest?.bigText,
                    appIconPath = latest?.appIconPath ?: latest?.largeIconPath,
                    mediaPath = latest?.mediaPath
                )))
            } catch (e: Exception) {
                callback(Result.failure(e))
            }
        }
    }

    override fun getRevisions(
        recordId: Long,
        callback: (Result<List<NativeNotificationRevision?>>) -> Unit
    ) {
        scope.launch {
            try {
                val revisions = withContext(Dispatchers.IO) {
                    database.notificationDao().getRevisionsByRecordId(recordId)
                }
                callback(Result.success(revisions.map { rev ->
                    NativeNotificationRevision(
                        id = rev.id,
                        parentRecordId = rev.parentRecordId,
                        captureTimestamp = rev.captureTimestamp,
                        contentHash = rev.contentHash,
                        title = rev.title,
                        text = rev.text,
                        subText = rev.subText,
                        bigText = rev.bigText,
                        summaryText = rev.summaryText,
                        infoText = rev.infoText,
                        conversationTitle = rev.conversationTitle,
                        progressMax = rev.progressMax.toLong(),
                        progressValue = rev.progressValue.toLong(),
                        progressIndeterminate = rev.progressIndeterminate,
                        category = rev.category,
                        mediaPath = rev.mediaPath
                        )
                }))
            } catch (e: Exception) {
                callback(Result.failure(e))
            }
        }
    }

    override fun getAllAppMetadata(callback: (Result<List<NativeAppMetadata?>>) -> Unit) {
        scope.launch {
            try {
                val metadataList = withContext(Dispatchers.IO) { DataGuard.mutex.withLock {
                    // Backfill metadata from captured notifications so Apps tab is never empty
                    // just because user never toggled logging.
                    val packages = database.notificationDao().getDistinctPackages()
                    for (pkg in packages) {
                        val existing = database.appMetadataDao().getAppMetadata(pkg)
                        if (existing == null) {
                            val name = database.notificationDao().getAppNameForPackage(pkg)
                            database.appMetadataDao().insertAppMetadata(
                                com.nottik.app.models.AppMetadata(
                                    packageName = pkg,
                                    appName = name,
                                    isLoggingEnabled = true
                                )
                            )
                        }
                    }
                    database.appMetadataDao().getAllAppMetadata()
                } }
                callback(Result.success(metadataList.map { meta ->
                    NativeAppMetadata(
                        packageName = meta.packageName,
                        appName = meta.appName,
                        isLoggingEnabled = meta.isLoggingEnabled,
                        retentionDays = meta.retentionDays?.toLong()
                    )
                }))
            } catch (e: Exception) {
                callback(Result.failure(e))
            }
        }
    }

    override fun getAppMetadata(packageName: String, callback: (Result<NativeAppMetadata?>) -> Unit) {
        scope.launch {
            try {
                val meta = withContext(Dispatchers.IO) {
                    database.appMetadataDao().getAppMetadata(packageName)
                }
                if (meta != null) {
                    callback(Result.success(NativeAppMetadata(
                        packageName = meta.packageName,
                        appName = meta.appName,
                        isLoggingEnabled = meta.isLoggingEnabled,
                        retentionDays = meta.retentionDays?.toLong()
                    )))
                } else {
                    callback(Result.success(null))
                }
            } catch (e: Exception) {
                callback(Result.failure(e))
            }
        }
    }

    override fun setAppLoggingStatus(packageName: String, enabled: Boolean, callback: (Result<Unit>) -> Unit) {
        scope.launch {
            try {
                withContext(Dispatchers.IO) { DataGuard.mutex.withLock {
                    val existing = database.appMetadataDao().getAppMetadata(packageName)
                    if (existing != null) {
                        database.appMetadataDao().updateLoggingStatus(packageName, enabled)
                    } else {
                        database.appMetadataDao().insertAppMetadata(
                            com.nottik.app.models.AppMetadata(
                                packageName = packageName,
                                isLoggingEnabled = enabled
                            )
                        )
                    }
                } }
                callback(Result.success(Unit))
            } catch (e: Exception) {
                callback(Result.failure(e))
            }
        }
    }

    override fun getNativeLogFiles(): List<String> {
        return try {
            val logDir = java.io.File(filesDir, "logs")
            if (logDir.exists()) {
                logDir.listFiles()?.filter { it.name.endsWith(".log") }?.map { it.absolutePath } ?: emptyList()
            } else emptyList()
        } catch (e: Exception) {
            NativeLogger.error("MainActivity", "Failed to get log files", e)
            emptyList()
        }
    }

    private var currentExportType: String? = null
    private var exportPassword: CharArray? = null
    private var exportCallback: ((Result<Unit>) -> Unit)? = null

    override fun exportData(type: String, callback: (Result<Unit>) -> Unit) =
        beginExport(type, null, callback)

    private fun beginExport(type: String, password: CharArray?, callback: (Result<Unit>) -> Unit) {
        if (!privacyLock.canAccess || exportCallback != null ||
            type !in setOf("json", "zip", "csv", "restore", "secure", "restore_secure") ||
            (type in setOf("secure", "restore_secure") && password == null)) {
            password?.fill('\u0000')
            callback(Result.failure(IllegalStateException("Export unavailable")))
            return
        }
        currentExportType = type
        exportPassword = password
        exportCallback = callback
        val intent = Intent(if (type.startsWith("restore")) Intent.ACTION_OPEN_DOCUMENT else Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            when (type) {
                "json" -> { setType("application/json"); putExtra(Intent.EXTRA_TITLE, "nottik_export.json") }
                "csv" -> { setType("text/csv"); putExtra(Intent.EXTRA_TITLE, "nottik_export.csv") }
                "zip" -> { setType("application/zip"); putExtra(Intent.EXTRA_TITLE, "nottik_backup.zip") }
                "secure" -> { setType("application/octet-stream"); putExtra(Intent.EXTRA_TITLE, "nottik_backup.ntbk") }
                "restore" -> setType("application/zip")
                "restore_secure" -> setType("*/*")
            }
        }
        try { startActivityForResult(intent, 1001) }
        catch (e: Exception) { finishExport(Result.failure(e)) }
    }

    private fun finishExport(result: Result<Unit>) {
        val callback = exportCallback
        exportPassword?.fill('\u0000')
        exportPassword = null
        exportCallback = null
        currentExportType = null
        callback?.invoke(result)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (privacyLock.onActivityResult(requestCode, resultCode)) return
        if (requestCode != 1001) return
        val uri = data?.data
        if (resultCode != android.app.Activity.RESULT_OK || uri == null) {
            finishExport(Result.failure(Exception("User cancelled")))
            return
        }
        scope.launch {
            try {
                val result = when (currentExportType) {
                    "json" -> com.nottik.app.utils.ExportUtils.exportToJson(this@MainActivity, uri)
                    "csv" -> com.nottik.app.utils.ExportUtils.exportToCsv(this@MainActivity, uri)
                    "zip" -> com.nottik.app.utils.ExportUtils.backupDatabaseToZip(this@MainActivity, uri)
                    "secure" -> com.nottik.app.utils.ExportUtils.encryptedBackup(this@MainActivity, uri, requireNotNull(exportPassword))
                    "restore" -> com.nottik.app.utils.ArchiveRestore.restore(this@MainActivity, uri)
                    "restore_secure" -> com.nottik.app.utils.ArchiveRestore.restore(this@MainActivity, uri, requireNotNull(exportPassword))
                    else -> Result.failure(IllegalStateException("Missing export operation"))
                }
                finishExport(result)
            } catch (e: CancellationException) {
                finishExport(Result.failure(e)); throw e
            } catch (e: Exception) { finishExport(Result.failure(e)) }
        }
    }
}
