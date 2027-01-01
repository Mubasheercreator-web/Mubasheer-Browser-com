package com.example.data

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.webkit.URLUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

class BrowserDataRepository(
    private val context: Context,
    private val historyDao: HistoryDao,
    private val bookmarkDao: BookmarkDao,
    private val shortcutDao: ShortcutDao,
    private val downloadDao: DownloadDao,
) {
    private val systemDownloadManager =
        context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager

    val history: Flow<List<HistoryEntity>> = historyDao.observeAll()
    val frequentSites: Flow<List<HistoryEntity>> = historyDao.observeFrequent()
    val bookmarks: Flow<List<BookmarkEntity>> = bookmarkDao.observeAll()
    val shortcuts: Flow<List<ShortcutEntity>> = shortcutDao.observeAll()
    val downloads: Flow<List<DownloadEntity>> = downloadDao.observeAll()

    suspend fun ensureDefaultShortcuts() {
        if (shortcutDao.count() == 0) {
            shortcutDao.insertAll(
                listOf(
                    ShortcutEntity(title = "Google", url = "https://www.google.com", isDefault = true, sortOrder = 0),
                    ShortcutEntity(title = "YouTube", url = "https://m.youtube.com", isDefault = true, sortOrder = 1),
                    ShortcutEntity(title = "Facebook", url = "https://m.facebook.com", isDefault = true, sortOrder = 2),
                    ShortcutEntity(title = "Wikipedia", url = "https://en.m.wikipedia.org", isDefault = true, sortOrder = 3),
                    ShortcutEntity(title = "Yahoo", url = "https://www.yahoo.com", isDefault = true, sortOrder = 4),
                    ShortcutEntity(title = "Bing", url = "https://www.bing.com", isDefault = true, sortOrder = 5),
                ),
            )
        }
    }

    suspend fun recordVisit(url: String, title: String) {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return
        val existing = historyDao.getByUrl(url)
        val now = System.currentTimeMillis()
        val displayTitle = title.trim().ifEmpty { extractHost(url) }
        if (existing != null) {
            historyDao.bumpVisit(existing.id, displayTitle, now)
        } else {
            historyDao.insert(HistoryEntity(title = displayTitle, url = url, visitedAtMillis = now))
        }
    }

    suspend fun deleteHistoryItem(id: Long) = historyDao.deleteById(id)
    suspend fun clearHistory() = historyDao.clearAll()

    suspend fun isBookmarked(url: String): Boolean = bookmarkDao.getByUrl(url) != null

    suspend fun toggleBookmark(url: String, title: String): Boolean {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return false
        val existing = bookmarkDao.getByUrl(url)
        return if (existing != null) {
            bookmarkDao.deleteById(existing.id)
            false
        } else {
            bookmarkDao.insert(
                BookmarkEntity(
                    title = title.trim().ifEmpty { extractHost(url) },
                    url = url,
                ),
            )
            true
        }
    }

    suspend fun updateBookmark(id: Long, title: String, folder: String) {
        bookmarkDao.update(id, title.trim(), folder.trim())
    }

    suspend fun deleteBookmark(id: Long) = bookmarkDao.deleteById(id)

    suspend fun addShortcut(title: String, url: String) {
        shortcutDao.insert(
            ShortcutEntity(
                title = title.trim().ifEmpty { extractHost(url) },
                url = url.trim(),
                isDefault = false,
                sortOrder = 100,
            ),
        )
    }

    suspend fun deleteShortcut(id: Long) = shortcutDao.deleteById(id)

    suspend fun enqueueDownload(
        url: String,
        userAgent: String,
        contentDisposition: String,
        mimeType: String,
        showNotification: Boolean,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val fileName = URLUtil.guessFileName(url, contentDisposition, mimeType)
                .ifBlank { "download_${System.currentTimeMillis()}" }
            val request = DownloadManager.Request(Uri.parse(url)).apply {
                setTitle(fileName)
                setDescription("Mubasheer Browser download")
                addRequestHeader("User-Agent", userAgent)
                if (mimeType.isNotBlank()) setMimeType(mimeType)
                setNotificationVisibility(
                    if (showNotification) {
                        DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
                    } else {
                        DownloadManager.Request.VISIBILITY_VISIBLE
                    },
                )
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                setAllowedOverMetered(true)
                setAllowedOverRoaming(true)
            }
            val dmId = systemDownloadManager.enqueue(request)
            downloadDao.insert(
                DownloadEntity(
                    fileName = fileName,
                    url = url,
                    mimeType = mimeType,
                    downloadManagerId = dmId,
                    status = DownloadEntity.STATUS_RUNNING,
                ),
            )
            fileName
        }
    }

    suspend fun refreshActiveDownloads() = withContext(Dispatchers.IO) {
        val active = downloadDao.getActive()
        for (item in active) {
            val query = DownloadManager.Query().setFilterById(item.downloadManagerId)
            val cursor = runCatching { systemDownloadManager.query(query) }.getOrNull()
            cursor?.use { c ->
                if (c.moveToFirst()) {
                    val statusCode = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                    val downloaded = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                    val total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                    val localUri = c.getString(c.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI)).orEmpty()
                    val status = when (statusCode) {
                        DownloadManager.STATUS_SUCCESSFUL -> DownloadEntity.STATUS_COMPLETED
                        DownloadManager.STATUS_FAILED -> DownloadEntity.STATUS_FAILED
                        DownloadManager.STATUS_PAUSED -> DownloadEntity.STATUS_PAUSED
                        else -> DownloadEntity.STATUS_RUNNING
                    }
                    downloadDao.updateProgress(item.id, status, localUri, total, downloaded)
                }
            }
        }
    }

    suspend fun deleteDownload(item: DownloadEntity) = withContext(Dispatchers.IO) {
        runCatching { systemDownloadManager.remove(item.downloadManagerId) }
        downloadDao.deleteById(item.id)
    }

    private fun extractHost(url: String): String {
        return runCatching {
            Uri.parse(url).host?.removePrefix("www.").orEmpty().ifEmpty { url }
        }.getOrDefault(url)
    }
}
