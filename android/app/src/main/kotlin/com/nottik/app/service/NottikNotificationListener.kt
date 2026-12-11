package com.nottik.app.service

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.nottik.app.db.AppDatabase
import com.nottik.app.models.NotificationRecord
import com.nottik.app.models.NotificationRevision
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.withLock
import androidx.room.withTransaction
import com.nottik.app.utils.DataGuard
import java.security.MessageDigest

import org.json.JSONArray
import org.json.JSONObject
import com.nottik.app.utils.NativeLogger

import com.nottik.app.utils.NotificationImageExtractor

class NottikNotificationListener : NotificationListenerService() {
    private val TAG = "NottikListener"
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private lateinit var database: AppDatabase
    private val events = Channel<suspend () -> Unit>(capacity = 256)


    override fun onCreate() {
        super.onCreate()
        database = AppDatabase.getDatabase(applicationContext)
        scope.launch {
            for (event in events) {
                try { DataGuard.mutex.withLock { event() } }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) { lastError = "Capture failed"; Log.e(TAG, "Notification operation failed", e) }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        isRunning = false
        events.close()
        scope.cancel()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName) return
        if (!events.trySend { handleNotificationPosted(sbn) }.isSuccess) {
            lastError = "Capture queue full; some notifications may be missed"
            Log.w(TAG, "Capture queue full")
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification, rankingMap: RankingMap, reason: Int) {
        if (sbn.packageName == packageName) return
        if (!events.trySend { handleNotificationRemoved(sbn, reason) }.isSuccess) {
            lastError = "Capture queue full; removal may be missed"
        }
    }

    companion object {
        @Volatile var isRunning: Boolean = false
        @Volatile var lastError: String? = null
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        isRunning = true
        lastError = null
        NativeLogger.init(applicationContext)
        NativeLogger.info(TAG, "Listener Connected")
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        isRunning = false
        NativeLogger.info(TAG, "Listener Disconnected")
    }

    private suspend fun handleNotificationPosted(sbn: StatusBarNotification) {
        val notification = sbn.notification
        val extras = notification.extras ?: return
        
        // Filter based on AppMetadata settings
        val dao = database.notificationDao()
        val metadataDao = database.appMetadataDao()
        
        val appMetadata = metadataDao.getAppMetadata(sbn.packageName)
        if (appMetadata != null && !appMetadata.isLoggingEnabled) {
            return // Skip logging for this app
        }

        val appName = try {
            packageManager.getApplicationLabel(
                packageManager.getApplicationInfo(sbn.packageName, 0)
            ).toString()
        } catch (e: Exception) {
            null
        }

        // Ensure apps list has this package.
        if (appMetadata == null) {
            metadataDao.insertAppMetadata(
                com.nottik.app.models.AppMetadata(
                    packageName = sbn.packageName,
                    appName = appName,
                    isLoggingEnabled = true
                )
            )
        }

        // Group summaries clutter the feed; keep per-message rows only.
        val isGroupSummary =
            notification.flags and android.app.Notification.FLAG_GROUP_SUMMARY != 0
        if (isGroupSummary) return

        // Extract fields safely
        val title = extras.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString()
        val text = extras.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString()
        val subText = extras.getCharSequence(android.app.Notification.EXTRA_SUB_TEXT)?.toString()
        val summaryText = extras.getCharSequence(android.app.Notification.EXTRA_SUMMARY_TEXT)?.toString()
        val infoText = extras.getCharSequence(android.app.Notification.EXTRA_INFO_TEXT)?.toString()
        val bigText = extras.getCharSequence(android.app.Notification.EXTRA_BIG_TEXT)?.toString()
        val conversationTitle = extras.getCharSequence(android.app.Notification.EXTRA_CONVERSATION_TITLE)?.toString()
        
        val progressMax = extras.getInt(android.app.Notification.EXTRA_PROGRESS_MAX, 0)
        val progressValue = extras.getInt(android.app.Notification.EXTRA_PROGRESS, 0)
        val progressIndeterminate = extras.getBoolean(android.app.Notification.EXTRA_PROGRESS_INDETERMINATE, false)
        
        // Extract MessagingStyle messages
        var messagingMessagesStr: String? = null
        var lastSenderName: String? = null
        try {
            val messages = extras.getParcelableArray(android.app.Notification.EXTRA_MESSAGES)
            if (messages != null && messages.isNotEmpty()) {
                val jsonArray = JSONArray()
                for (msgObj in messages) {
                    if (msgObj is android.os.Bundle) {
                        val msgJson = JSONObject()
                        val textStr = msgObj.getCharSequence("text")?.toString()
                        val senderStr = msgObj.getCharSequence("sender")?.toString()
                            ?: if (android.os.Build.VERSION.SDK_INT >= 28) {
                                @Suppress("DEPRECATION")
                                (msgObj.getParcelable<android.app.Person>("sender_person"))?.name?.toString()
                            } else null
                        msgJson.put("text", textStr)
                        msgJson.put("time", msgObj.getLong("time"))
                        msgJson.put("sender", senderStr)
                        // Keep uri/mime for debug / future UI without re-opening stream.
                        val mime = msgObj.getString("type")
                            ?: msgObj.getString("mimeType")
                            ?: msgObj.getString("dataMimeType")
                        val uriStr = msgObj.getString("uri")
                            ?: msgObj.getParcelable<android.net.Uri>("uri")?.toString()
                        if (mime != null) msgJson.put("mime", mime)
                        if (uriStr != null) msgJson.put("uri", uriStr)
                        jsonArray.put(msgJson)

                        if (senderStr != null) {
                            lastSenderName = senderStr
                        }
                    }
                }
                messagingMessagesStr = jsonArray.toString()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to extract messages", e)
        }

        // Only treat MessagingStyle sender as a person; do not use title as sender.

        // Extract every image Android exposed on this notification.
        var largeIconPath: String? = null
        var bigPicturePath: String? = null
        var messagingImagePath: String? = null
        var appIconPath: String? = null

        try {
            val (large, big, msgImg) =
                NotificationImageExtractor.extractNotificationMedia(this, notification, extras)
            largeIconPath = large
            bigPicturePath = big
            messagingImagePath = msgImg
            appIconPath = NotificationImageExtractor.extractAndSaveAppIcon(this, sbn.packageName)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to extract images", e)
        }

        // Prefer real media: big picture > messaging attachment > large icon (avatar).
        val mediaPath = bigPicturePath ?: messagingImagePath ?: largeIconPath
        val mediaKey = NotificationImageExtractor.mediaContentKey(
            listOf(bigPicturePath, messagingImagePath, largeIconPath),
        )

        // Semantic hashing — include media keys so image-only updates create a revision.
        val textLines = extras.getCharSequenceArray(android.app.Notification.EXTRA_TEXT_LINES)
            ?.let { JSONArray(it.map { line -> line.toString() }).toString() }
        val hash = sha256(JSONArray(listOf(sbn.packageName, title, text, bigText, subText,
            summaryText, infoText, conversationTitle, textLines, lastSenderName, progressMax,
            progressValue, progressIndeterminate, notification.category, messagingMessagesStr, mediaKey)).toString())
        
        // Find existing record by stable key
        database.withTransaction {
        var record = dao.getRecordByKey(sbn.key)
        var recordId: Long
        
        val currentTime = System.currentTimeMillis()
        
        if (record == null || record.isRemoved) {
            record = NotificationRecord(
                notificationKey = sbn.key,
                packageName = sbn.packageName,
                appName = appName,
                notificationId = sbn.id,
                tag = sbn.tag,
                postTime = sbn.postTime,
                firstCapturedTime = currentTime,
                lastUpdateTime = currentTime,
                groupKey = sbn.groupKey,
                channelId = notification.channelId,
                priority = notification.priority,
                visibility = notification.visibility,
                isOngoing = sbn.isOngoing,
                isClearable = sbn.isClearable,
                isGroupSummary = false,
                isRemoved = false,
                senderName = lastSenderName
            )
            recordId = dao.insertRecord(record)
        } else {
            recordId = record.id
            val latestHash = dao.getLatestRevisionHash(recordId)
            
            if (latestHash == hash) {
                return@withTransaction // Duplicate revision
            }
            
            dao.updateRecordStatus(recordId, currentTime, false, null)
            dao.updateSender(recordId, lastSenderName)
        }
        
        val revision = NotificationRevision(
            parentRecordId = recordId,
            captureTimestamp = currentTime,
            contentHash = hash,
            title = title,
            text = text,
            subText = subText,
            bigText = bigText,
            summaryText = summaryText,
            infoText = infoText,
            textLines = textLines,
            conversationTitle = conversationTitle,
            messagingMessages = messagingMessagesStr,
            progressMax = progressMax,
            progressValue = progressValue,
            progressIndeterminate = progressIndeterminate,
            category = notification.category,
            largeIconPath = largeIconPath,
            bigPicturePath = bigPicturePath,
            appIconPath = appIconPath,
            mediaPath = mediaPath
        )
        
        dao.insertRevision(revision)
        }
    }

    private suspend fun handleNotificationRemoved(sbn: StatusBarNotification, reason: Int) {
        val dao = database.notificationDao()
        val record = dao.getRecordByKey(sbn.key)
        
        if (record != null) {
            dao.updateRecordStatus(record.id, System.currentTimeMillis(), true, reason)
        }
    }
    
    private fun sha256(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }
    }
}