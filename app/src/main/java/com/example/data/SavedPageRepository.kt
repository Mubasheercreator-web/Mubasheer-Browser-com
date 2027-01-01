package com.example.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * Manages offline archives inside `filesDir/saved-pages` (supporting BOTH new self-contained
 * `.html` chapter snapshots and all existing legacy `.mht` archives without data loss)
 * and keeps metadata indexed in Room.
 */
class SavedPageRepository(
    context: Context,
    private val dao: SavedPageDao,
) {
    private val archivesDir: File = File(context.filesDir, ARCHIVES_FOLDER).apply { mkdirs() }

    val allSavedPages: Flow<List<SavedPageEntity>> = dao.observeAll()

    suspend fun getAllOrderedBySavedSequence(): List<SavedPageEntity> = withContext(Dispatchers.IO) {
        dao.getAllOrderedBySavedSequence()
    }

    suspend fun getByNovelKey(novelKey: String): List<SavedPageEntity> = withContext(Dispatchers.IO) {
        dao.getByNovelKey(novelKey)
    }

    fun getArchiveFile(fileName: String): File {
        return File(archivesDir, fileName)
    }

    fun archiveExists(fileName: String): Boolean {
        val file = getArchiveFile(fileName)
        return file.exists() && file.length() > 0L
    }

    fun createNextArchiveFile(extension: String = "mht"): File {
        if (!archivesDir.exists()) {
            archivesDir.mkdirs()
        }
        return File(archivesDir, "chapter_${System.currentTimeMillis()}_${(100..999).random()}.$extension")
    }

    /**
     * Atomically writes a self-contained offline `.html` snapshot, verifies readability on disk,
     * and stores/deduplicates its metadata row in Room without ever corrupting an existing record.
     */
    suspend fun saveVerifiedHtmlSnapshot(
        snapshot: CapturedPageSnapshot,
        standaloneHtml: String,
    ): SavedPageEntity = withContext(Dispatchers.IO) {
        if (!archivesDir.exists()) {
            archivesDir.mkdirs()
        }
        val cleanedTitle = snapshot.displayTitle
        val novelTag = snapshot.novelTitle.trim()
        val novelKey = NovelIdentity.normalizeNovelKey(novelTag, cleanedTitle, snapshot.originalUrl)
        val chapterNumber = snapshot.chapterNumber ?: NovelIdentity.extractChapterNumber(cleanedTitle, snapshot.originalUrl)
        val normalizedUrl = NovelIdentity.normalizeUrl(snapshot.originalUrl)

        val fileName = buildDeterministicFileName(novelKey, chapterNumber)
        val tmpFile = File(archivesDir, "$fileName.tmp")
        val targetFile = File(archivesDir, fileName)

        tmpFile.writeText(standaloneHtml, Charsets.UTF_8)
        check(tmpFile.exists() && tmpFile.length() > 0L) { "Failed writing temporary offline file." }
        if (!tmpFile.renameTo(targetFile)) {
            tmpFile.copyTo(targetFile, overwrite = true)
            tmpFile.delete()
        }
        check(targetFile.exists() && targetFile.length() > 0L) { "Offline archive verification failed." }

        val existing = findExistingRecord(novelKey, chapterNumber, normalizedUrl, snapshot.contentHash)
        val now = snapshot.capturedAtMillis.takeIf { it > 0L } ?: System.currentTimeMillis()

        if (existing != null) {
            val oldFile = getArchiveFile(existing.archiveFileName)
            dao.replaceContentKeepingIdentity(
                id = existing.id,
                title = cleanedTitle,
                originalUrl = snapshot.originalUrl,
                archiveFileName = targetFile.name,
                fileSizeBytes = targetFile.length(),
                savedAtMillis = now,
                novelTag = novelTag.ifBlank { existing.novelTag },
                chapterNumber = chapterNumber ?: existing.chapterNumber,
                novelKey = novelKey.ifBlank { existing.novelKey },
                normalizedUrl = normalizedUrl.ifBlank { existing.normalizedUrl },
                contentHash = snapshot.contentHash.ifBlank { existing.contentHash },
            )
            // Delete the previous file only AFTER the new file is committed & indexed cleanly
            if (existing.archiveFileName != targetFile.name && oldFile.exists()) {
                oldFile.delete()
            }
            existing.copy(
                title = cleanedTitle,
                originalUrl = snapshot.originalUrl,
                archiveFileName = targetFile.name,
                fileSizeBytes = targetFile.length(),
                savedAtMillis = now,
                novelTag = novelTag.ifBlank { existing.novelTag },
                chapterNumber = chapterNumber ?: existing.chapterNumber,
                novelKey = novelKey.ifBlank { existing.novelKey },
                normalizedUrl = normalizedUrl.ifBlank { existing.normalizedUrl },
                contentHash = snapshot.contentHash.ifBlank { existing.contentHash },
            )
        } else {
            val entity = SavedPageEntity(
                title = cleanedTitle,
                originalUrl = snapshot.originalUrl,
                archiveFileName = targetFile.name,
                fileSizeBytes = targetFile.length(),
                savedAtMillis = now,
                lastReadAtMillis = now,
                novelTag = novelTag,
                chapterNumber = chapterNumber,
                novelKey = novelKey,
                normalizedUrl = normalizedUrl,
                contentHash = snapshot.contentHash,
            )
            val rowId = dao.insert(entity)
            entity.copy(id = rowId)
        }
    }

    suspend fun recordSavedArchive(
        file: File,
        pageTitle: String,
        originalUrl: String,
        novelTag: String = "",
        contentHash: String = "",
    ): SavedPageEntity = withContext(Dispatchers.IO) {
        val cleanedTitle = pageTitle.trim().ifEmpty {
            extractHostLabel(originalUrl).ifEmpty { file.nameWithoutExtension }
        }
        val novelKey = NovelIdentity.normalizeNovelKey(novelTag, cleanedTitle, originalUrl)
        val chapterNumber = NovelIdentity.extractChapterNumber(cleanedTitle, originalUrl)
        val normalizedUrl = NovelIdentity.normalizeUrl(originalUrl)
        val now = System.currentTimeMillis()

        val existing = findExistingRecord(novelKey, chapterNumber, normalizedUrl, contentHash)
        if (existing != null && existing.archiveFileName != file.name) {
            val oldFile = getArchiveFile(existing.archiveFileName)
            dao.replaceContentKeepingIdentity(
                id = existing.id,
                title = cleanedTitle,
                originalUrl = originalUrl,
                archiveFileName = file.name,
                fileSizeBytes = file.length(),
                savedAtMillis = now,
                novelTag = novelTag.trim().ifBlank { existing.novelTag },
                chapterNumber = chapterNumber ?: existing.chapterNumber,
                novelKey = novelKey.ifBlank { existing.novelKey },
                normalizedUrl = normalizedUrl.ifBlank { existing.normalizedUrl },
                contentHash = contentHash.ifBlank { existing.contentHash },
            )
            if (oldFile.exists()) oldFile.delete()
            return@withContext existing.copy(
                title = cleanedTitle,
                originalUrl = originalUrl,
                archiveFileName = file.name,
                fileSizeBytes = file.length(),
                savedAtMillis = now,
                novelTag = novelTag.trim().ifBlank { existing.novelTag },
                chapterNumber = chapterNumber ?: existing.chapterNumber,
                novelKey = novelKey.ifBlank { existing.novelKey },
                normalizedUrl = normalizedUrl.ifBlank { existing.normalizedUrl },
                contentHash = contentHash.ifBlank { existing.contentHash },
            )
        }

        val entity = SavedPageEntity(
            title = cleanedTitle,
            originalUrl = originalUrl,
            archiveFileName = file.name,
            fileSizeBytes = file.length(),
            savedAtMillis = now,
            lastReadAtMillis = now,
            novelTag = novelTag.trim(),
            chapterNumber = chapterNumber,
            novelKey = novelKey,
            normalizedUrl = normalizedUrl,
            contentHash = contentHash,
        )
        val rowId = dao.insert(entity)
        entity.copy(id = rowId)
    }

    /**
     * Checks whether a chapter already exists in the offline archive AND has a valid file on disk.
     */
    suspend fun existsValidChapter(
        novelTitle: String,
        chapterTitle: String,
        chapterNumber: Int?,
        originalUrl: String,
        contentHash: String,
    ): Boolean = withContext(Dispatchers.IO) {
        val novelKey = NovelIdentity.normalizeNovelKey(novelTitle, chapterTitle, originalUrl)
        val normalizedUrl = NovelIdentity.normalizeUrl(originalUrl)
        val existing = findExistingRecord(novelKey, chapterNumber, normalizedUrl, contentHash)
        existing != null && archiveExists(existing.archiveFileName)
    }

    private suspend fun findExistingRecord(
        novelKey: String,
        chapterNumber: Int?,
        normalizedUrl: String,
        contentHash: String,
    ): SavedPageEntity? {
        if (novelKey.isNotBlank() && chapterNumber != null && chapterNumber > 0) {
            dao.getByNovelAndChapter(novelKey, chapterNumber)?.let { return it }
        }
        if (contentHash.isNotBlank()) {
            dao.getByContentHash(contentHash)?.let { return it }
        }
        if (normalizedUrl.isNotBlank()) {
            val isRootOnly = runCatching {
                val path = android.net.Uri.parse(normalizedUrl).path.orEmpty()
                path.isBlank() || path == "/"
            }.getOrDefault(false)
            // On SPA sites where the URL stays at root (like https://csnovels.com/),
            // do NOT deduplicate unrelated chapters solely by root URL.
            if (!isRootOnly) {
                dao.getByNormalizedUrl(normalizedUrl)?.let { return it }
            }
        }
        return null
    }

    /**
     * Non-destructive one-time backfill populating `chapterNumber`, `novelKey`, and
     * `normalizedUrl` on existing legacy v1/v2 saved pages without modifying any archive files,
     * titles, bookmarks, timestamps, or reading progress.
     */
    suspend fun backfillLegacyIdentities() = withContext(Dispatchers.IO) {
        val all = dao.getAllOrderedBySavedSequence()
        for (page in all) {
            val desiredChapter = page.chapterNumber?.takeIf { it > 0 }
                ?: NovelIdentity.extractChapterNumber(page.title, page.originalUrl)
            val desiredNovelKey = page.novelKey.ifBlank {
                NovelIdentity.normalizeNovelKey(page.novelTag, page.title, page.originalUrl)
            }
            val desiredNormUrl = page.normalizedUrl.ifBlank {
                NovelIdentity.normalizeUrl(page.originalUrl)
            }
            if (desiredChapter != page.chapterNumber ||
                desiredNovelKey != page.novelKey ||
                desiredNormUrl != page.normalizedUrl
            ) {
                dao.backfillIdentity(
                    id = page.id,
                    chapterNumber = desiredChapter,
                    novelKey = desiredNovelKey,
                    normalizedUrl = desiredNormUrl,
                )
            }
        }
    }

    suspend fun importLegacyArchives(): Int = withContext(Dispatchers.IO) {
        if (!archivesDir.exists()) return@withContext 0
        val existingNames = dao.getAllFileNames().toSet()
        val unindexedFiles = archivesDir.listFiles()
            ?.filter {
                it.isFile &&
                    (it.extension.equals("mht", ignoreCase = true) || it.extension.equals("html", ignoreCase = true)) &&
                    it.length() > 0L
            }
            ?.filter { it.name !in existingNames }
            .orEmpty()

        for (file in unindexedFiles) {
            val readableName = file.nameWithoutExtension
                .replace('_', ' ')
                .replace('-', ' ')
                .replaceFirstChar { ch ->
                    if (ch.isLowerCase()) ch.titlecase(Locale.getDefault()) else ch.toString()
                }
            dao.insert(
                SavedPageEntity(
                    title = readableName,
                    originalUrl = "",
                    archiveFileName = file.name,
                    fileSizeBytes = file.length(),
                    savedAtMillis = file.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis(),
                    lastReadAtMillis = file.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis(),
                    novelTag = "Imported",
                    chapterNumber = NovelIdentity.extractChapterNumber(readableName),
                    novelKey = "imported",
                ),
            )
        }
        unindexedFiles.size
    }

    suspend fun updateMetadata(id: Long, title: String, novelTag: String) {
        val cleanedTitle = title.trim()
        val cleanedTag = novelTag.trim()
        val chapterNum = NovelIdentity.extractChapterNumber(cleanedTitle)
        val novelKey = NovelIdentity.normalizeNovelKey(cleanedTag, cleanedTitle)
        dao.updateMetadata(id, cleanedTitle, cleanedTag, chapterNum, novelKey)
    }

    suspend fun setBookmarked(id: Long, bookmarked: Boolean) {
        dao.setBookmarked(id, bookmarked)
    }

    suspend fun markOpened(id: Long) {
        dao.markOpened(id, System.currentTimeMillis())
    }

    suspend fun updateReadingProgress(id: Long, progress: Float) {
        dao.updateReadingProgress(
            id = id,
            timestamp = System.currentTimeMillis(),
            progress = progress.coerceIn(0f, 1f),
        )
    }

    suspend fun delete(page: SavedPageEntity) = withContext(Dispatchers.IO) {
        val target = getArchiveFile(page.archiveFileName)
        if (target.exists()) {
            target.delete()
        }
        dao.deleteById(page.id)
    }

    suspend fun deleteMultiple(pages: List<SavedPageEntity>) = withContext(Dispatchers.IO) {
        if (pages.isEmpty()) return@withContext
        for (page in pages) {
            val target = getArchiveFile(page.archiveFileName)
            if (target.exists()) {
                target.delete()
            }
        }
        dao.deleteByIds(pages.map { it.id })
    }

    private fun buildDeterministicFileName(novelKey: String, chapterNumber: Int?): String {
        val slug = novelKey.replace(Regex("""[^a-z0-9]+"""), "_").trim('_').take(36)
        return if (slug.isNotBlank() && chapterNumber != null && chapterNumber > 0) {
            "novel_${slug}_ch_${chapterNumber}.html"
        } else {
            "chapter_${System.currentTimeMillis()}_${(100..999).random()}.html"
        }
    }

    private fun extractHostLabel(url: String): String {
        return runCatching {
            val uri = android.net.Uri.parse(url)
            uri.host?.removePrefix("www.").orEmpty()
        }.getOrDefault("")
    }

    companion object {
        const val ARCHIVES_FOLDER = "saved-pages"
    }
}
