package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SavedPageDao {
    @Query("SELECT * FROM saved_pages ORDER BY savedAtMillis DESC")
    fun observeAll(): Flow<List<SavedPageEntity>>

    @Query("SELECT * FROM saved_pages ORDER BY savedAtMillis ASC, id ASC")
    suspend fun getAllOrderedBySavedSequence(): List<SavedPageEntity>

    @Query("SELECT * FROM saved_pages WHERE novelKey = :novelKey ORDER BY COALESCE(chapterNumber, 999999) ASC, title ASC, id ASC")
    suspend fun getByNovelKey(novelKey: String): List<SavedPageEntity>

    @Query("SELECT * FROM saved_pages WHERE novelKey = :novelKey AND chapterNumber = :chapterNumber LIMIT 1")
    suspend fun getByNovelAndChapter(novelKey: String, chapterNumber: Int): SavedPageEntity?

    @Query("SELECT * FROM saved_pages WHERE normalizedUrl = :normalizedUrl AND normalizedUrl != '' LIMIT 1")
    suspend fun getByNormalizedUrl(normalizedUrl: String): SavedPageEntity?

    @Query("SELECT * FROM saved_pages WHERE contentHash = :contentHash AND contentHash != '' LIMIT 1")
    suspend fun getByContentHash(contentHash: String): SavedPageEntity?

    @Query("SELECT * FROM saved_pages WHERE archiveFileName = :fileName LIMIT 1")
    suspend fun getByFileName(fileName: String): SavedPageEntity?

    @Query("SELECT archiveFileName FROM saved_pages")
    suspend fun getAllFileNames(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(page: SavedPageEntity): Long

    @Query("UPDATE saved_pages SET title = :title, novelTag = :novelTag, chapterNumber = :chapterNumber, novelKey = :novelKey WHERE id = :id")
    suspend fun updateMetadata(id: Long, title: String, novelTag: String, chapterNumber: Int?, novelKey: String)

    @Query("UPDATE saved_pages SET chapterNumber = :chapterNumber, novelKey = :novelKey, normalizedUrl = :normalizedUrl WHERE id = :id")
    suspend fun backfillIdentity(id: Long, chapterNumber: Int?, novelKey: String, normalizedUrl: String)

    @Query("UPDATE saved_pages SET isBookmarked = :bookmarked WHERE id = :id")
    suspend fun setBookmarked(id: Long, bookmarked: Boolean)

    @Query("UPDATE saved_pages SET lastReadAtMillis = :timestamp, scrollProgress = :progress WHERE id = :id")
    suspend fun updateReadingProgress(id: Long, timestamp: Long, progress: Float)

    @Query("UPDATE saved_pages SET lastReadAtMillis = :timestamp WHERE id = :id")
    suspend fun markOpened(id: Long, timestamp: Long)

    @Query("UPDATE saved_pages SET title = :title, originalUrl = :originalUrl, archiveFileName = :archiveFileName, fileSizeBytes = :fileSizeBytes, savedAtMillis = :savedAtMillis, novelTag = :novelTag, chapterNumber = :chapterNumber, novelKey = :novelKey, normalizedUrl = :normalizedUrl, contentHash = :contentHash WHERE id = :id")
    suspend fun replaceContentKeepingIdentity(
        id: Long,
        title: String,
        originalUrl: String,
        archiveFileName: String,
        fileSizeBytes: Long,
        savedAtMillis: Long,
        novelTag: String,
        chapterNumber: Int?,
        novelKey: String,
        normalizedUrl: String,
        contentHash: String,
    )

    @Query("DELETE FROM saved_pages WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM saved_pages WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)
}
