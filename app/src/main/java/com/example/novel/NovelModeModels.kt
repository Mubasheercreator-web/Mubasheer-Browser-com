package com.example.novel

/**
 * High-level lifecycle states for AI Novel Mode automation.
 */
enum class NovelAutomationState(val label: String) {
    IDLE("Ready"),
    DETECTING("Inspecting page"),
    NEEDS_CONFIRMATION("Needs confirmation"),
    RUNNING("Running"),
    PAUSED("Paused"),
    COMPLETED("Completed"),
    STOPPED("Stopped"),
    FAILED("Failed"),
    ERROR("Paused — attention needed");

    val isActiveOrPaused: Boolean
        get() = this == RUNNING || this == PAUSED || this == DETECTING || this == NEEDS_CONFIRMATION || this == ERROR || this == FAILED
}

/**
 * Represents a detected chapter navigation control (Previous or Next) on the active webpage.
 */
data class NovelNavControl(
    val text: String = "",
    val href: String = "",
    val selector: String = "",
    val score: Int = 0,
    val isDisabled: Boolean = false,
    val detectionMethod: String = "",
    val tapXPercent: Float? = null,
    val tapYPercent: Float? = null,
    val role: String = "",
    val jsHandler: String = "",
) {
    val hasTapCoordinates: Boolean
        get() = tapXPercent != null && tapYPercent != null &&
            tapXPercent in 0.01f..0.99f && tapYPercent in 0.01f..0.99f

    val isUsable: Boolean
        get() = !isDisabled &&
            (href.isNotBlank() || selector.isNotBlank() || jsHandler.isNotBlank() || hasTapCoordinates) &&
            score >= MIN_NAV_CONFIDENCE

    companion object {
        const val MIN_NAV_CONFIDENCE = 35
    }
}

/**
 * Per-domain learned Next Chapter (`>`) arrow position/selector saved when the user taps
 * the site's icon once ("Pick Next (>) icon"). Zero extra permissions, zero database schema changes.
 */
data class LearnedArrowRule(
    val host: String,
    val nextSelector: String = "",
    val tapXPercent: Float,
    val tapYPercent: Float,
    val updatedAtMillis: Long = System.currentTimeMillis(),
) {
    fun toNextControl(): NovelNavControl = NovelNavControl(
        text = "Next Chapter (>)",
        href = "",
        selector = nextSelector,
        score = 99,
        isDisabled = false,
        detectionMethod = "Saved icon position ($host)",
        tapXPercent = tapXPercent.coerceIn(0.01f, 0.99f),
        tapYPercent = tapYPercent.coerceIn(0.01f, 0.99f),
        role = "next",
    )
}

/**
 * Structured result from inspecting the currently open webpage for novel-reading signals.
 */
data class NovelDetectionResult(
    val pageUrl: String = "",
    val pageTitle: String = "",
    val novelTitle: String = "",
    val chapterTitle: String = "",
    val chapterNumber: Int? = null,
    val wordCount: Int = 0,
    val paragraphCount: Int = 0,
    val contentHash: String = "",
    val previousControl: NovelNavControl? = null,
    val nextControl: NovelNavControl? = null,
    val settingsControl: NovelNavControl? = null,
    val chapterListControl: NovelNavControl? = null,
    val chapterListNextUrl: String = "",
    val chapterListPrevUrl: String = "",
    val readerBarSource: String = "",
    val isLikelyLastChapter: Boolean = false,
    val isBlockedOrLogin: Boolean = false,
    val blockReason: String = "",
    val confidenceScore: Int = 0,
    val isNovelChapter: Boolean = false,
    val detectionNotes: List<String> = emptyList(),
) {
    val displayNovelTitle: String
        get() = novelTitle.trim().ifBlank { pageTitle.trim().ifBlank { "Untitled Novel" } }

    val displayChapterLabel: String
        get() = when {
            chapterTitle.isNotBlank() -> chapterTitle.trim()
            chapterNumber != null -> "Chapter $chapterNumber"
            pageTitle.isNotBlank() -> pageTitle.trim()
            else -> "Current page"
        }
}

/**
 * Record of a chapter that failed to archive after retries so the user can inspect or retry it.
 */
data class FailedChapterRecord(
    val chapterTitle: String,
    val chapterNumber: Int? = null,
    val url: String = "",
    val reason: String = "",
    val timestampMillis: Long = System.currentTimeMillis(),
)

/**
 * Compact persisted record of past Novel Mode download sessions.
 */
data class NovelDownloadHistoryEntry(
    val novelTitle: String,
    val savedCount: Int,
    val targetLimit: Int,
    val failedCount: Int,
    val finalState: NovelAutomationState,
    val finishedAtMillis: Long = System.currentTimeMillis(),
)

/**
 * Adaptive pacing delays driven by the user's Network Performance Mode.
 */
data class NovelTimingConfig(
    val pageSettleDelayMs: Long = 650L,
    val politenessDelayMs: Long = 450L,
    val retryDelayMs: Long = 1_000L,
    val loadTimeoutMs: Long = 20_000L,
)

/**
 * Persisted automation session record so users can resume after interruptions or app restarts
 * without re-saving duplicate chapters. Stored in DataStore so Room saved_pages stays untouched.
 */
data class NovelAutomationSession(
    val isActive: Boolean = false,
    val state: NovelAutomationState = NovelAutomationState.IDLE,
    val novelTitle: String = "",
    val currentChapterTitle: String = "",
    val currentChapterNumber: Int? = null,
    val currentUrl: String = "",
    val lastSavedUrl: String = "",
    val lastSavedArchiveFileName: String = "",
    val lastSavedChapterNumber: Int? = null,
    val lastSavedContentHash: String = "",
    val targetLimit: Int = DEFAULT_CHAPTER_LIMIT,
    val savedCount: Int = 0,
    val currentOperation: String = "Idle",
    val statusMessage: String = "",
    val savedUrls: Set<String> = emptySet(),
    val savedContentHashes: Set<String> = emptySet(),
    val savedChapterNumbers: Set<Int> = emptySet(),
    val updatedAtMillis: Long = 0L,
    // Major upgrade fields
    val pausedForNetwork: Boolean = false,
    val startedAtMillis: Long = 0L,
    val failedChapters: List<FailedChapterRecord> = emptyList(),
) {
    val remainingCount: Int
        get() = (targetLimit - savedCount).coerceAtLeast(0)

    val progressFraction: Float
        get() = if (targetLimit <= 0) 0f else (savedCount.toFloat() / targetLimit.toFloat()).coerceIn(0f, 1f)

    val progressPercent: Int
        get() = (progressFraction * 100f).toInt().coerceIn(0, 100)

    val nextChapterOrdinal: Int
        get() = (savedCount + 1).coerceAtMost(targetLimit.coerceAtLeast(1))

    /**
     * Measured download speed in chapters/minute once at least 1 chapter is saved and 2s elapsed.
     */
    fun chaptersPerMinute(nowMillis: Long = System.currentTimeMillis()): Double {
        if (savedCount <= 0 || startedAtMillis <= 0L) return 0.0
        val elapsedMs = (nowMillis - startedAtMillis).coerceAtLeast(1L)
        if (elapsedMs < 2_000L) return 0.0
        return savedCount.toDouble() / (elapsedMs.toDouble() / 60_000.0)
    }

    fun estimatedRemainingSeconds(nowMillis: Long = System.currentTimeMillis()): Long? {
        val cpm = chaptersPerMinute(nowMillis)
        if (cpm <= 0.05 || remainingCount <= 0) return null
        val mins = remainingCount.toDouble() / cpm
        return (mins * 60.0).toLong().coerceAtLeast(1L)
    }

    companion object {
        const val DEFAULT_CHAPTER_LIMIT = 50
        val PRESET_LIMITS = listOf(20, 50, 100, 200)
        const val MAX_SAVE_RETRIES = 3

        fun formatEta(seconds: Long?): String {
            if (seconds == null || seconds <= 0L) return "—"
            val hrs = seconds / 3600L
            val mins = (seconds % 3600L) / 60L
            val secs = seconds % 60L
            return when {
                hrs > 0L -> "${hrs}h ${mins}m"
                mins > 0L -> "${mins}m ${secs}s"
                else -> "${secs}s"
            }
        }
    }
}

/**
 * Live UI state for the AI Novel Mode panel and top status chip.
 */
data class NovelModeUiState(
    val showPanel: Boolean = false,
    val selectedLimit: Int = NovelAutomationSession.DEFAULT_CHAPTER_LIMIT,
    val customLimitInput: String = NovelAutomationSession.DEFAULT_CHAPTER_LIMIT.toString(),
    val detection: NovelDetectionResult? = null,
    val isInspecting: Boolean = false,
    val isPickingNextArrow: Boolean = false,
    val activeLearnedRule: LearnedArrowRule? = null,
    val session: NovelAutomationSession = NovelAutomationSession(),
    val downloadHistory: List<NovelDownloadHistoryEntry> = emptyList(),
    val canResumePersistedSession: Boolean = false,
    val lastFailureWasManualPause: Boolean = false,
)
