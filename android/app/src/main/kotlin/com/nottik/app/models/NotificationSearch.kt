package com.nottik.app.models

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.FtsOptions
import androidx.room.PrimaryKey

@Fts4(contentEntity = NotificationRevision::class, tokenizer = FtsOptions.TOKENIZER_UNICODE61)
@Entity(tableName = "notification_search")
data class NotificationSearch(
    @PrimaryKey @ColumnInfo(name = "rowid") val rowId: Long,
    val title: String?,
    val text: String?,
    @ColumnInfo(name = "big_text") val bigText: String?,
    @ColumnInfo(name = "summary_text") val summaryText: String?,
    @ColumnInfo(name = "sub_text") val subText: String?,
    @ColumnInfo(name = "conversation_title") val conversationTitle: String?
)
