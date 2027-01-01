package com.example.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "history_entries",
    indices = [Index(value = ["url"]), Index(value = ["visitedAtMillis"])],
)
data class HistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val url: String,
    val visitedAtMillis: Long = System.currentTimeMillis(),
    val visitCount: Int = 1,
)

@Entity(
    tableName = "bookmarks",
    indices = [Index(value = ["url"], unique = true)],
)
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val url: String,
    val folder: String = "",
    val createdAtMillis: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "shortcuts",
    indices = [Index(value = ["url"], unique = true)],
)
data class ShortcutEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val url: String,
    val isDefault: Boolean = false,
    val sortOrder: Int = 0,
)

@Entity(
    tableName = "downloads",
    indices = [Index(value = ["createdAtMillis"])],
)
data class DownloadEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fileName: String,
    val url: String,
    val mimeType: String,
    val downloadManagerId: Long,
    val localUri: String = "",
    val status: String = STATUS_RUNNING,
    val totalBytes: Long = -1L,
    val downloadedBytes: Long = 0L,
    val createdAtMillis: Long = System.currentTimeMillis(),
) {
    companion object {
        const val STATUS_RUNNING = "RUNNING"
        const val STATUS_PAUSED = "PAUSED"
        const val STATUS_COMPLETED = "COMPLETED"
        const val STATUS_FAILED = "FAILED"
    }
}
