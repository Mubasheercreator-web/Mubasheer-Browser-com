package com.example.data

import java.net.URI
import java.util.Locale

enum class LibrarySortMode(val id: String, val label: String) {
    RECENT("recent", "Recent"),
    NUMBERING_ASC("numbering_asc", "Numbering (1 → 100)"),
    NUMBERING_DESC("numbering_desc", "Numbering (100 → 1)"),
    LETTERING("lettering", "Lettering (A–Z)");

    companion object {
        fun fromId(raw: String?): LibrarySortMode = when (raw) {
            "recent" -> RECENT
            "numbering_asc" -> NUMBERING_ASC
            "numbering_desc" -> NUMBERING_DESC
            "lettering", "name" -> LETTERING
            "progress" -> RECENT
            else -> entries.firstOrNull { it.id == raw } ?: RECENT
        }
    }
}

/**
 * Shared deterministic extractor for novel identity, numerical chapter numbers,
 * normalized URLs, and natural numeric sorting across:
 * - Room v2->v3 archive integrity & deduplication
 * - Offline reader Previous/Next navigation
 * - Saved Offline Pages `Sort By` (Recent / Name)
 * - AI Novel Mode chapter matching
 */
object NovelIdentity {

    private val CHAPTER_PATTERNS = listOf(
        Regex("""\b(?:chapter|chap|ch|episode|ep)\.?\s*[-:#]?\s*(\d{1,6})\b""", RegexOption.IGNORE_CASE),
        Regex("""/(?:chapter|chap|ch|ep)[-_]?(\d{1,6})(?:[/#?\-.]|$)""", RegexOption.IGNORE_CASE),
        Regex("""\b(?:c|ch)(\d{1,6})\b""", RegexOption.IGNORE_CASE),
    )

    private val DECIMAL_CHAPTER_PATTERNS = listOf(
        Regex("""\b(?:chapter|chap|ch|episode|ep)\.?\s*[-:#]?\s*(\d{1,6}(?:\.\d{1,3})?)\b""", RegexOption.IGNORE_CASE),
        Regex("""/(?:chapter|chap|ch|ep)[-_]?(\d{1,6}(?:[.-]\d{1,3})?)(?:[/#?]|$)""", RegexOption.IGNORE_CASE),
        Regex("""\b(?:c|ch)(\d{1,6}(?:\.\d{1,3})?)\b""", RegexOption.IGNORE_CASE),
    )

    private val TITLE_SUFFIX_RE = Regex(
        """\s*[-–—|/:]\s*(?:chapter|chap|ch\.?|episode|ep\.?)\s*[-:#]?\s*\d+(?:\.\d+)?.*$""",
        RegexOption.IGNORE_CASE,
    )

    private val SITE_SUFFIX_RE = Regex(
        """\s*[|]\s*[^|]{2,40}$""",
    )

    private val NUMBER_RUN_RE = Regex("""\d+|\D+""")

    fun extractChapterNumber(title: String, url: String = ""): Int? {
        return extractChapterNumberDecimal(title, url)?.toInt()?.takeIf { it > 0 }
    }

    /**
     * Extracts chapter numbers including decimals (`Chapter 1.5` -> `1.5`, `Chapter 01` -> `1.0`).
     */
    fun extractChapterNumberDecimal(title: String, url: String = ""): Double? {
        for (pattern in DECIMAL_CHAPTER_PATTERNS) {
            val fromTitle = pattern.find(title)
            if (fromTitle != null) {
                val n = fromTitle.groupValues[1].replace('-', '.').toDoubleOrNull()
                if (n != null && n > 0.0) return n
            }
        }
        if (url.isNotBlank()) {
            for (pattern in DECIMAL_CHAPTER_PATTERNS) {
                val fromUrl = pattern.find(url)
                if (fromUrl != null) {
                    val raw = fromUrl.groupValues[1]
                    // Guard against trailing hyphen slugs like "chapter-10-title" -> only keep dot or short decimal
                    val normalized = if (raw.contains('-') && raw.substringAfter('-').length > 2) {
                        raw.substringBefore('-')
                    } else {
                        raw.replace('-', '.')
                    }
                    val n = normalized.toDoubleOrNull()
                    if (n != null && n > 0.0) return n
                }
            }
        }
        return null
    }

    /**
     * Infers a clean display novel title from an explicit tag, chapter title, or page URL.
     * Example: `"I'm A Quadrillionaire - Chapter 155 | CS Novels"` -> `"I'm A Quadrillionaire"`.
     */
    fun extractNovelName(
        novelTag: String,
        title: String,
        url: String = "",
    ): String {
        val cleanTag = novelTag.trim()
        if (cleanTag.isNotEmpty() && !cleanTag.equals("Imported", ignoreCase = true)) {
            return cleanTag
        }

        val cleanedTitle = title.trim()
            .replace(TITLE_SUFFIX_RE, "")
            .replace(SITE_SUFFIX_RE, "")
            .replace(Regex("""\s+(?:chapter|chap|ch\.?|episode|ep\.?)\s*[-:#]?\s*\d+.*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+[-–—|]\s*$"""), "")
            .trim()

        if (cleanedTitle.length in 2..120) {
            return cleanedTitle
        }

        return runCatching {
            val segments = URI(url).path.orEmpty().split('/').filter { it.isNotBlank() }
            segments.firstOrNull { seg ->
                !seg.matches(Regex("""^(novel|novels|book|books|read|chapter|chap|ch|\d+)$""", RegexOption.IGNORE_CASE))
            }
                ?.replace('-', ' ')
                ?.replace('_', ' ')
                ?.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
                .orEmpty()
        }.getOrDefault("")
    }

    /**
     * Normalized lowercase key grouping chapters of the same novel reliably across
     * minor punctuation/whitespace/case differences.
     */
    fun normalizeNovelKey(
        novelTag: String,
        title: String,
        url: String = "",
    ): String {
        val name = extractNovelName(novelTag, title, url)
        return name.lowercase(Locale.US)
            .replace(Regex("""[’‘`´]"""), "'")
            .replace(Regex("""[^a-z0-9]+"""), " ")
            .trim()
    }

    fun normalizeUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) return ""
        return runCatching {
            val uri = URI(trimmed)
            val scheme = (uri.scheme ?: "https").lowercase(Locale.US)
            val host = (uri.host ?: "").lowercase(Locale.US).removePrefix("www.")
            val path = (uri.path ?: "").trimEnd('/').ifEmpty { "/" }
            val query = uri.rawQuery
                ?.split('&')
                ?.filter { pair ->
                    val key = pair.substringBefore('=').lowercase(Locale.US)
                    key.isNotBlank() && !key.startsWith("utm_") && key !in setOf("fbclid", "gclid", "ref")
                }
                ?.sorted()
                ?.joinToString("&")
                .orEmpty()
            buildString {
                append(scheme).append("://").append(host).append(path)
                if (query.isNotBlank()) append('?').append(query)
            }
        }.getOrElse {
            trimmed.substringBefore('#').trimEnd('/').lowercase(Locale.US)
        }
    }

    fun resolveChapterNumber(page: SavedPageEntity): Int? {
        return page.chapterNumber?.takeIf { it > 0 }
            ?: extractChapterNumber(page.title, page.originalUrl)
    }

    fun resolveChapterNumberDecimal(page: SavedPageEntity): Double? {
        return extractChapterNumberDecimal(page.title, page.originalUrl)
            ?: page.chapterNumber?.takeIf { it > 0 }?.toDouble()
    }

    fun resolveNovelKey(page: SavedPageEntity): String {
        return page.novelKey.trim().takeIf { it.isNotEmpty() }
            ?: normalizeNovelKey(page.novelTag, page.title, page.originalUrl)
    }

    /**
     * Natural numeric comparator so `"Chapter 2"` always precedes `"Chapter 10"`.
     */
    fun compareNatural(a: String, b: String): Int {
        val chunksA = NUMBER_RUN_RE.findAll(a.lowercase(Locale.US)).map { it.value }.toList()
        val chunksB = NUMBER_RUN_RE.findAll(b.lowercase(Locale.US)).map { it.value }.toList()
        val minSize = minOf(chunksA.size, chunksB.size)
        for (i in 0 until minSize) {
            val ca = chunksA[i]
            val cb = chunksB[i]
            val na = ca.toLongOrNull()
            val nb = cb.toLongOrNull()
            val cmp = if (na != null && nb != null) {
                na.compareTo(nb)
            } else {
                ca.compareTo(cb)
            }
            if (cmp != 0) return cmp
        }
        return chunksA.size.compareTo(chunksB.size)
    }

    /**
     * Sorts saved offline pages using the exact user-requested Sort By options:
     * - [LibrarySortMode.RECENT]: newest downloaded/saved timestamp first.
     * - [LibrarySortMode.NUMBERING_ASC]: grouped by novel, ascending numeric chapter order
     *   supporting zero-padded (`01`) and decimal (`1.5`) chapters (`1, 1.5, 2, 10, 100`).
     * - [LibrarySortMode.NUMBERING_DESC]: grouped by novel, descending numeric chapter order (`100, 99, 98...`).
     * - [LibrarySortMode.LETTERING]: alphabetical A–Z by novel title / page title.
     */
    fun sortSavedPages(
        pages: List<SavedPageEntity>,
        mode: LibrarySortMode,
    ): List<SavedPageEntity> {
        return when (mode) {
            LibrarySortMode.RECENT -> pages.sortedWith(
                compareByDescending<SavedPageEntity> { it.savedAtMillis }
                    .thenByDescending { it.id },
            )
            LibrarySortMode.NUMBERING_ASC -> pages.sortedWith { a, b ->
                val novelCmp = compareNatural(resolveNovelKey(a), resolveNovelKey(b))
                if (novelCmp != 0) return@sortedWith novelCmp
                val chA = resolveChapterNumberDecimal(a)
                val chB = resolveChapterNumberDecimal(b)
                if (chA != null && chB != null && chA != chB) return@sortedWith chA.compareTo(chB)
                if (chA != null && chB == null) return@sortedWith -1
                if (chA == null && chB != null) return@sortedWith 1
                val titleCmp = compareNatural(a.title, b.title)
                if (titleCmp != 0) return@sortedWith titleCmp
                a.id.compareTo(b.id)
            }
            LibrarySortMode.NUMBERING_DESC -> pages.sortedWith { a, b ->
                val novelCmp = compareNatural(resolveNovelKey(a), resolveNovelKey(b))
                if (novelCmp != 0) return@sortedWith novelCmp
                val chA = resolveChapterNumberDecimal(a)
                val chB = resolveChapterNumberDecimal(b)
                if (chA != null && chB != null && chA != chB) return@sortedWith chB.compareTo(chA)
                if (chA != null && chB == null) return@sortedWith -1
                if (chA == null && chB != null) return@sortedWith 1
                val titleCmp = compareNatural(b.title, a.title)
                if (titleCmp != 0) return@sortedWith titleCmp
                b.id.compareTo(a.id)
            }
            LibrarySortMode.LETTERING -> pages.sortedWith { a, b ->
                val cmp = a.title.trim().lowercase(Locale.US).compareTo(b.title.trim().lowercase(Locale.US))
                if (cmp != 0) return@sortedWith cmp
                val chA = resolveChapterNumberDecimal(a)
                val chB = resolveChapterNumberDecimal(b)
                if (chA != null && chB != null && chA != chB) return@sortedWith chA.compareTo(chB)
                a.id.compareTo(b.id)
            }
        }
    }
}
