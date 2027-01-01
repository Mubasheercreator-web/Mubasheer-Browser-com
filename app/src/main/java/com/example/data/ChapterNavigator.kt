package com.example.data

data class ChapterNeighbors(
    val previous: SavedPageEntity? = null,
    val next: SavedPageEntity? = null,
    val currentIndex: Int = 0,
    val totalInNovel: Int = 0,
    val novelLabel: String = "",
)

/**
 * Resolves Previous and Next saved offline chapters using novel identity and actual
 * numerical chapter numbers so readers step reliably across saved chapters of the
 * same novel (e.g., 1 -> 2 -> 3 -> 5 without inventing 4 or jumping to another novel).
 *
 * Falls back cleanly to persistent saved order (`savedAtMillis ASC, id ASC`) only for
 * unrelated non-novel pages with no identifiable chapter number or matching novel group.
 */
object ChapterNavigator {
    fun findNeighbors(
        current: SavedPageEntity,
        allPages: List<SavedPageEntity>,
    ): ChapterNeighbors {
        if (allPages.isEmpty()) {
            return ChapterNeighbors()
        }

        val currentNovelKey = NovelIdentity.resolveNovelKey(current)
        val currentChapterNum = NovelIdentity.resolveChapterNumber(current)
        val novelLabel = NovelIdentity.extractNovelName(current.novelTag, current.title, current.originalUrl)

        val sameNovel = if (currentNovelKey.isNotEmpty() && currentNovelKey != "imported") {
            allPages.filter { NovelIdentity.resolveNovelKey(it) == currentNovelKey }
        } else {
            emptyList()
        }

        val useNovelScope = sameNovel.isNotEmpty() && (currentChapterNum != null || sameNovel.size > 1 || current.novelTag.isNotBlank() && !current.novelTag.equals("Imported", ignoreCase = true))

        val ordered = if (useNovelScope) {
            NovelIdentity.sortSavedPages(sameNovel, LibrarySortMode.NUMBERING_ASC)
        } else {
            allPages.sortedWith(compareBy<SavedPageEntity>({ it.savedAtMillis }, { it.id }))
        }

        val index = ordered.indexOfFirst { it.id == current.id }
            .takeIf { it >= 0 }
            ?: ordered.indexOfFirst { it.archiveFileName == current.archiveFileName }

        if (index < 0) {
            return ChapterNeighbors(
                currentIndex = 0,
                totalInNovel = ordered.size,
                novelLabel = if (useNovelScope) novelLabel else "",
            )
        }

        return ChapterNeighbors(
            previous = ordered.getOrNull(index - 1),
            next = ordered.getOrNull(index + 1),
            currentIndex = index,
            totalInNovel = ordered.size,
            novelLabel = if (useNovelScope) novelLabel else "",
        )
    }
}
