package com.nottik.app.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.nottik.app.models.NotificationRecord
import com.nottik.app.models.NotificationRevision

@Dao
interface NotificationDao {
    data class NotificationRecordId(val id: Long)

    data class HistoryPreviewRow(
        @Embedded val record: NotificationRecord,
        @ColumnInfo(name = "latest_title") val latestTitle: String?,
        @ColumnInfo(name = "latest_text") val latestText: String?,
        @ColumnInfo(name = "latest_big_text") val latestBigText: String?,
        @ColumnInfo(name = "latest_summary_text") val latestSummaryText: String?,
        @ColumnInfo(name = "latest_sub_text") val latestSubText: String?,
        @ColumnInfo(name = "latest_app_icon_path") val latestAppIconPath: String?,
        @ColumnInfo(name = "latest_large_icon_path") val latestLargeIconPath: String?,
        @ColumnInfo(name = "latest_media_path") val latestMediaPath: String?
    )
    
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecord(record: NotificationRecord): Long

    @Insert
    suspend fun insertRevision(revision: NotificationRevision): Long

    @Query("SELECT * FROM notification_records WHERE notification_key = :key AND is_removed = 0 ORDER BY id DESC LIMIT 1")
    suspend fun getRecordByKey(key: String): NotificationRecord?

    @Query("UPDATE notification_records SET last_update_time = :updateTime, is_removed = :isRemoved, removal_reason = :removalReason WHERE id = :id")
    suspend fun updateRecordStatus(id: Long, updateTime: Long, isRemoved: Boolean, removalReason: Int?)

    @Query("UPDATE notification_records SET sender_name = :sender WHERE id = :id")
    suspend fun updateSender(id: Long, sender: String?)

    @Query("SELECT content_hash FROM notification_revisions WHERE parent_record_id = :recordId ORDER BY capture_timestamp DESC, id DESC LIMIT 1")
    suspend fun getLatestRevisionHash(recordId: Long): String?

    @Query("SELECT * FROM notification_revisions WHERE parent_record_id = :recordId ORDER BY capture_timestamp DESC, id DESC LIMIT 1")
    suspend fun getLatestRevision(recordId: Long): NotificationRevision?

    @Query("""
        SELECT * FROM notification_records 
        WHERE is_group_summary = 0
        AND (
          :searchQuery IS NULL
          OR app_name LIKE '%' || :searchQuery || '%'
          OR package_name LIKE '%' || :searchQuery || '%'
          OR sender_name LIKE '%' || :searchQuery || '%'
          OR id IN (
            SELECT parent_record_id FROM notification_revisions
            WHERE title LIKE '%' || :searchQuery || '%'
               OR text LIKE '%' || :searchQuery || '%'
               OR big_text LIKE '%' || :searchQuery || '%'
          )
        )
        AND (:category IS NULL OR (:category = '__people' AND sender_name IS NOT NULL AND TRIM(sender_name) != '') OR (:category = '__apps' AND (sender_name IS NULL OR TRIM(sender_name) = '')) OR custom_category = :category)
        ORDER BY last_update_time DESC, id DESC 
        LIMIT :limit OFFSET :offset
    """)
    suspend fun getHistoryPaginated(offset: Long, limit: Long, searchQuery: String?, category: String?): List<NotificationRecord>

    @Query("""
        SELECT
          r.*,
          lr.title AS latest_title,
          lr.text AS latest_text,
          lr.big_text AS latest_big_text,
          lr.summary_text AS latest_summary_text,
          lr.sub_text AS latest_sub_text,
          lr.app_icon_path AS latest_app_icon_path,
          lr.large_icon_path AS latest_large_icon_path,
          lr.media_path AS latest_media_path
        FROM notification_records r
        LEFT JOIN notification_revisions lr ON lr.id = (
          SELECT latest.id
          FROM notification_revisions latest
          WHERE latest.parent_record_id = r.id
          ORDER BY latest.capture_timestamp DESC, latest.id DESC
          LIMIT 1
        )
        WHERE r.is_group_summary = 0
        AND (
          :searchQuery IS NULL
          OR r.app_name LIKE '%' || :searchQuery || '%'
          OR r.package_name LIKE '%' || :searchQuery || '%'
          OR r.sender_name LIKE '%' || :searchQuery || '%'
          OR (:ftsQuery IS NOT NULL AND r.id IN (
            SELECT parent_record_id FROM notification_revisions
            WHERE id IN (SELECT rowid FROM notification_search WHERE notification_search MATCH :ftsQuery)
          ))
          OR (:ftsQuery IS NULL AND r.id IN (
            SELECT parent_record_id FROM notification_revisions
            WHERE title LIKE '%' || :searchQuery || '%'
               OR text LIKE '%' || :searchQuery || '%'
               OR big_text LIKE '%' || :searchQuery || '%'
          ))
        )
        AND (:category IS NULL OR (:category = '__people' AND r.sender_name IS NOT NULL AND TRIM(r.sender_name) != '') OR (:category = '__apps' AND (r.sender_name IS NULL OR TRIM(r.sender_name) = '')) OR r.custom_category = :category)
        ORDER BY r.last_update_time DESC, r.id DESC
        LIMIT :limit OFFSET :offset
    """)
    suspend fun getHistoryPreviewPaginated(
        offset: Long,
        limit: Long,
        searchQuery: String?,
        category: String?,
        ftsQuery: String?
    ): List<HistoryPreviewRow>

    data class AppCount(val packageName: String, val appName: String?, val count: Long)
    data class DayCount(val day: String, val count: Long)
    data class CategoryCount(val category: String?, val count: Long)

    @Query("SELECT COUNT(*) FROM notification_records")
    suspend fun recordCount(): Long

    @Query("SELECT COUNT(*) FROM notification_revisions")
    suspend fun revisionCount(): Long

    @Query("SELECT package_name AS packageName, MAX(app_name) AS appName, COUNT(*) AS count FROM notification_records WHERE first_captured_time >= :since GROUP BY package_name ORDER BY count DESC, packageName LIMIT 50")
    suspend fun appCounts(since: Long): List<AppCount>

    @Query("SELECT strftime('%Y-%m-%d', first_captured_time / 1000, 'unixepoch', 'localtime') AS day, COUNT(*) AS count FROM notification_records WHERE first_captured_time >= :since GROUP BY day ORDER BY day")
    suspend fun dayCounts(since: Long): List<DayCount>

    @Query("SELECT lr.category AS category, COUNT(*) AS count FROM notification_records r LEFT JOIN notification_revisions lr ON lr.id = (SELECT v.id FROM notification_revisions v WHERE v.parent_record_id = r.id ORDER BY v.capture_timestamp DESC, v.id DESC LIMIT 1) WHERE r.first_captured_time >= :since GROUP BY lr.category ORDER BY count DESC")
    suspend fun categoryCounts(since: Long): List<CategoryCount>

    data class DigestRow(val appName: String?, val packageName: String, val title: String?, val text: String?, val timestamp: Long)

    @Query("SELECT r.app_name AS appName, r.package_name AS packageName, lr.title AS title, COALESCE(lr.big_text, lr.text, lr.summary_text) AS text, r.first_captured_time AS timestamp FROM notification_records r JOIN notification_revisions lr ON lr.id = (SELECT v.id FROM notification_revisions v WHERE v.parent_record_id = r.id ORDER BY v.capture_timestamp DESC, v.id DESC LIMIT 1) WHERE r.first_captured_time >= :since ORDER BY r.first_captured_time DESC, r.id DESC LIMIT 100")
    suspend fun digestRows(since: Long): List<DigestRow>

    @Query("DELETE FROM notification_records")
    suspend fun deleteAllRecords(): Int

    @Query("DELETE FROM notification_records WHERE id = :id")
    suspend fun deleteRecord(id: Long): Int

    @Query("DELETE FROM notification_records WHERE package_name = :pkg")
    suspend fun deleteAppHistory(pkg: String): Int

    @Query("SELECT DISTINCT package_name FROM notification_records ORDER BY app_name COLLATE NOCASE")
    suspend fun getDistinctPackages(): List<String>

    @Query("SELECT app_name FROM notification_records WHERE package_name = :packageName AND app_name IS NOT NULL LIMIT 1")
    suspend fun getAppNameForPackage(packageName: String): String?
    
    @Query("SELECT * FROM notification_records WHERE id = :id LIMIT 1")
    suspend fun getRecordById(id: Long): NotificationRecord?

    @Query("SELECT * FROM notification_revisions WHERE parent_record_id = :recordId ORDER BY capture_timestamp DESC, id DESC")
    suspend fun getRevisionsByRecordId(recordId: Long): List<NotificationRevision>

    @Query("SELECT id FROM notification_records WHERE last_update_time < :cutoffTime AND package_name = :packageName")
    suspend fun getRecordsOlderThanForPackage(cutoffTime: Long, packageName: String): List<NotificationRecordId>

    @Query("DELETE FROM notification_records WHERE last_update_time < :cutoffTime AND package_name = :packageName")
    suspend fun deleteRecordsOlderThanForPackage(cutoffTime: Long, packageName: String)

    @Query("SELECT id FROM notification_records WHERE last_update_time < :cutoffTime AND package_name NOT IN (SELECT package_name FROM app_metadata WHERE retention_days IS NOT NULL)")
    suspend fun getRecordsOlderThanDefault(cutoffTime: Long): List<NotificationRecordId>

    @Query("DELETE FROM notification_records WHERE last_update_time < :cutoffTime AND package_name NOT IN (SELECT package_name FROM app_metadata WHERE retention_days IS NOT NULL)")
    suspend fun deleteRecordsOlderThanDefault(cutoffTime: Long)
    
    @Query("SELECT media_path FROM notification_revisions WHERE parent_record_id IN (:recordIds) AND media_path IS NOT NULL")
    suspend fun getMediaPathsForRecords(recordIds: List<Long>): List<String?>
    
    @Query("SELECT media_path FROM notification_revisions WHERE media_path IS NOT NULL UNION SELECT large_icon_path FROM notification_revisions WHERE large_icon_path IS NOT NULL UNION SELECT big_picture_path FROM notification_revisions WHERE big_picture_path IS NOT NULL UNION SELECT app_icon_path FROM notification_revisions WHERE app_icon_path IS NOT NULL")
    suspend fun getAllMediaPaths(): List<String?>

    @Query("SELECT * FROM notification_records WHERE notification_key = :key AND first_captured_time = :captured ORDER BY id LIMIT 1")
    suspend fun findImportedRecord(key: String, captured: Long): NotificationRecord?

    @Query("SELECT COUNT(*) FROM notification_revisions WHERE parent_record_id = :recordId AND capture_timestamp = :captured AND content_hash = :hash")
    suspend fun countMatchingRevision(recordId: Long, captured: Long, hash: String): Int

    @Query("SELECT * FROM notification_records WHERE id > :afterId ORDER BY id LIMIT :limit")
    suspend fun exportPage(afterId: Long, limit: Int): List<NotificationRecord>

    @Query("DELETE FROM notification_records WHERE package_name = :packageName AND last_update_time < :cutoffTime")
    suspend fun deleteOldRecordsForApp(packageName: String, cutoffTime: Long)
}