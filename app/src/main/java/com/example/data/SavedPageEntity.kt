package com.example.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "saved_pages",
    indices = [
        Index(value = ["archiveFileName"], unique = true),
        Index(value = ["novelKey", "chapterNumber"]),
    ],
)
data class SavedPageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val originalUrl: String,
    val archiveFileName: String,
    val fileSizeBytes: Long,
    val savedAtMillis: Long = System.currentTimeMillis(),
    val lastReadAtMillis: Long = System.currentTimeMillis(),
    val novelTag: String = "",
    val isBookmarked: Boolean = false,
    val scrollProgress: Float = 0f,
    val chapterNumber: Int? = null,
    val novelKey: String = "",
    val normalizedUrl: String = "",
    val contentHash: String = "",
)
