package com.example.novel

import android.content.Context
import android.webkit.CookieManager
import com.example.data.CapturedPageSnapshot
import com.example.data.MubasheerDatabase
import com.example.data.NetworkPerformanceMode
import com.example.data.NovelIdentity
import com.example.data.ReaderPreferencesRepository
import com.example.data.SavedPageRepository
import com.example.data.network.NetworkMonitor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

data class BackgroundDownloadSnapshot(
    val isRunning: Boolean = false,
    val activeItem: NovelQueueItem? = null,
    val queue: List<NovelQueueItem> = emptyList(),
    val lastError: String? = null,
)

/**
 * WebView-independent HTTP/OkHttp background novel chapter downloader.
 *
 * Key properties:
 * - Runs completely inside `NovelModeService` on `Dispatchers.IO` — switching browser tabs,
 *   searching Google, leaving the app, or turning off the screen never hijacks or halts it.
 * - Uses Android's default socket routing (NO forced non-VPN network binding), so Proton VPN
 *   and all active system VPN tunnels work automatically and transparently.
 * - Shares cookies read-only from `CookieManager.getInstance()` so logged-in user sessions work
 *   while strictly halting on login walls, paywalls, or bot challenges (never bypasses DRM/locks).
 * - Uses HTTP/2 keep-alive connection pooling + gentle adaptive pacing targeting ~1–4s per chapter
 *   on 4G when the server responds quickly.
 */
class BackgroundNovelEngine(
    private val context: Context,
    private val queueStore: NovelQueueStore = NovelQueueStore(context),
    private val modeStore: NovelModeStore = NovelModeStore(context),
    private val savedPageRepository: SavedPageRepository = SavedPageRepository(
        context,
        MubasheerDatabase.getInstance(context).savedPageDao(),
    ),
    private val prefsRepo: ReaderPreferencesRepository = ReaderPreferencesRepository(context),
    private val httpClient: OkHttpClient = defaultHttpClient(),
) {
    @Volatile
    private var pauseRequested = false

    @Volatile
    private var cancelRequested = false

    @Volatile
    private var activeJobId: String? = null

    private val _state = MutableStateFlow(BackgroundDownloadSnapshot())
    val state: StateFlow<BackgroundDownloadSnapshot> = _state.asStateFlow()

    fun requestPauseCurrent() {
        pauseRequested = true
    }

    fun requestCancelCurrent() {
        cancelRequested = true
    }

    /**
     * Processes queued/active items sequentially until all eligible items finish, pause, or fail.
     * Calls [onProgress] on every meaningful state update so `NovelModeService` updates the
     * persistent notification with real speed, ETA, and counts.
     */
    suspend fun runQueue(
        onProgress: (NovelQueueItem, isPaused: Boolean) -> Unit,
    ) {
        while (true) {
            pauseRequested = false
            cancelRequested = false

            val currentQueue = queueStore.loadQueue()
            _state.value = _state.value.copy(queue = currentQueue)

            val nextItem = currentQueue.firstOrNull { it.status == NovelQueueStatus.ACTIVE }
                ?: currentQueue.firstOrNull { it.status == NovelQueueStatus.QUEUED }
                ?: run {
                    activeJobId = null
                    _state.value = _state.value.copy(isRunning = false, activeItem = null)
                    return
                }

            activeJobId = nextItem.id
            val startedItem = nextItem.copy(
                status = NovelQueueStatus.ACTIVE,
                startedAtMillis = nextItem.startedAtMillis.takeIf { it > 0L } ?: System.currentTimeMillis(),
                statusMessage = "Connecting…",
            )
            queueStore.enqueueOrUpdate(startedItem)
            _state.value = _state.value.copy(
                isRunning = true,
                activeItem = startedItem,
                lastError = null,
            )
            onProgress(startedItem, false)

            val finishedItem = downloadSingleNovel(startedItem, onProgress)
            val refreshedQueue = queueStore.loadQueue()
            _state.value = _state.value.copy(
                queue = refreshedQueue,
                activeItem = if (finishedItem.status == NovelQueueStatus.ACTIVE) finishedItem else null,
            )

            // If user paused globally or network dropped, stop draining the queue until resumed
            if (finishedItem.status == NovelQueueStatus.WAITING_NETWORK) {
                NovelRecoveryWorker.scheduleOnReconnect(context)
                activeJobId = null
                _state.value = _state.value.copy(isRunning = false)
                onProgress(finishedItem, true)
                return
            }
            if (pauseRequested && finishedItem.status == NovelQueueStatus.PAUSED) {
                activeJobId = null
                _state.value = _state.value.copy(isRunning = false)
                onProgress(finishedItem, true)
                return
            }
        }
    }

    private suspend fun downloadSingleNovel(
        initial: NovelQueueItem,
        onProgress: (NovelQueueItem, isPaused: Boolean) -> Unit,
    ): NovelQueueItem {
        var item = initial
        val networkMode = runCatching { prefsRepo.preferences.first().networkMode }
            .getOrDefault(NetworkPerformanceMode.AUTOMATIC)
        val retryDelayMs = when (networkMode) {
            NetworkPerformanceMode.FAST_BROWSING -> 650L
            NetworkPerformanceMode.BALANCED -> 900L
            NetworkPerformanceMode.DATA_SAVER -> 1_300L
            NetworkPerformanceMode.AUTOMATIC -> 1_000L
        }
        // Adaptive delay optimized for direct HTTP downloads (much faster than WebView rendering!)
        val interChapterDelayMs = when (networkMode) {
            NetworkPerformanceMode.FAST_BROWSING -> 220L
            NetworkPerformanceMode.BALANCED -> 320L
            NetworkPerformanceMode.DATA_SAVER -> 450L
            NetworkPerformanceMode.AUTOMATIC -> 350L
        }

        val sessionStartMs = System.currentTimeMillis()
        var sessionSavedCount = 0
        var sessionTotalFetchMs = 0L

        while (item.savedCount < item.targetLimit) {
            if (cancelRequested) {
                item = item.copy(
                    status = NovelQueueStatus.CANCELED,
                    statusMessage = "Canceled after ${item.savedCount} chapter(s).",
                    completedAtMillis = System.currentTimeMillis(),
                )
                queueStore.enqueueOrUpdate(item)
                modeStore.recordHistoryEntry(item.toLegacySession())
                return item
            }
            if (pauseRequested) {
                item = item.copy(
                    status = NovelQueueStatus.PAUSED,
                    statusMessage = "Paused (${item.savedCount}/${item.targetLimit} saved).",
                )
                queueStore.enqueueOrUpdate(item)
                onProgress(item, true)
                return item
            }

            // Respect VPN + offline state — wait gracefully if no network exists
            if (!NetworkMonitor.isOnline(context)) {
                item = item.copy(
                    status = NovelQueueStatus.WAITING_NETWORK,
                    statusMessage = "Waiting for internet connection…",
                )
                queueStore.enqueueOrUpdate(item)
                return item
            }

            val urlToFetch = item.currentUrl.trim()
            if (urlToFetch.isBlank()) {
                item = item.copy(
                    status = NovelQueueStatus.COMPLETED,
                    statusMessage = "Finished (${item.savedCount} chapter(s) saved).",
                    completedAtMillis = System.currentTimeMillis(),
                )
                queueStore.enqueueOrUpdate(item)
                modeStore.recordHistoryEntry(item.toLegacySession())
                return item
            }

            val chapterStartMs = System.currentTimeMillis()
            val html = fetchHtmlWithRetry(urlToFetch, maxRetries = 3, baseDelayMs = retryDelayMs)
                ?: run {
                    if (!NetworkMonitor.isOnline(context)) {
                        item = item.copy(
                            status = NovelQueueStatus.WAITING_NETWORK,
                            statusMessage = "Connection dropped — will resume when online.",
                        )
                        queueStore.enqueueOrUpdate(item)
                        return item
                    }
                    val failure = FailedChapterRecord(
                        chapterTitle = item.currentChapterLabel.ifBlank { urlToFetch },
                        url = urlToFetch,
                        reason = "Network or server error after retries.",
                    )
                    item = item.copy(
                        status = NovelQueueStatus.FAILED,
                        statusMessage = "Could not load chapter after 3 tries.",
                        failedChapters = (item.failedChapters + failure).takeLast(50),
                    )
                    queueStore.enqueueOrUpdate(item)
                    modeStore.recordHistoryEntry(item.toLegacySession())
                    return item
                }

            val parsed = UniversalHtmlChapterParser.parse(
                rawHtml = html,
                pageUrl = urlToFetch,
                learnedNextHrefPattern = item.lastNextPattern,
            )

            if (parsed.isBlockedOrPaywalled) {
                item = item.copy(
                    status = NovelQueueStatus.PAUSED,
                    statusMessage = parsed.blockReason.ifBlank { "Access restricted on this chapter." },
                    currentChapterLabel = parsed.displayChapterTitle,
                )
                queueStore.enqueueOrUpdate(item)
                onProgress(item, true)
                return item
            }

            if (!parsed.isNovelChapter && parsed.wordCount < 50) {
                val failure = FailedChapterRecord(
                    chapterTitle = parsed.displayChapterTitle,
                    chapterNumber = parsed.chapterNumber,
                    url = urlToFetch,
                    reason = "Page did not contain readable chapter text (may require JavaScript/WebView).",
                )
                item = item.copy(
                    status = NovelQueueStatus.FAILED,
                    statusMessage = "Chapter requires JavaScript reader — open tab to use WebView mode.",
                    failedChapters = (item.failedChapters + failure).takeLast(50),
                )
                queueStore.enqueueOrUpdate(item)
                modeStore.recordHistoryEntry(item.toLegacySession())
                return item
            }

            val normalizedUrl = NovelIdentity.normalizeUrl(urlToFetch)
            val isDuplicate = (parsed.contentHash.isNotBlank() && parsed.contentHash in item.savedHashes) ||
                (normalizedUrl.isNotBlank() && normalizedUrl in item.savedUrls)

            val nextSavedCount = if (isDuplicate) item.savedCount else item.savedCount + 1
            var addedBytes = 0L

            if (!isDuplicate) {
                val snapshot = CapturedPageSnapshot(
                    originalUrl = urlToFetch,
                    pageTitle = parsed.pageTitle.ifBlank { parsed.displayChapterTitle },
                    novelTitle = item.novelTitle.ifBlank { parsed.displayNovelTitle },
                    chapterTitle = parsed.displayChapterTitle,
                    chapterNumber = parsed.chapterNumber,
                    contentHtml = parsed.paragraphs.joinToString("\n") { "<p>$it</p>" },
                    plainTextPreview = parsed.paragraphs.take(2).joinToString(" ").take(240),
                    contentHash = parsed.contentHash,
                    wordCount = parsed.wordCount,
                )
                val savedEntity = savedPageRepository.saveVerifiedHtmlSnapshot(
                    snapshot = snapshot,
                    standaloneHtml = parsed.toStandaloneHtml(),
                )
                addedBytes = savedEntity.fileSizeBytes
                sessionSavedCount++
            }

            val chapterDurationMs = (System.currentTimeMillis() - chapterStartMs).coerceAtLeast(100L)
            sessionTotalFetchMs += chapterDurationMs
            val totalElapsedMin = ((System.currentTimeMillis() - sessionStartMs).coerceAtLeast(1000L)) / 60_000.0
            val cpm = if (sessionSavedCount > 0 && totalElapsedMin > 0.01) sessionSavedCount / totalElapsedMin else 0.0
            val avgSec = if (sessionSavedCount > 0) (sessionTotalFetchMs / 1000.0) / sessionSavedCount else 0.0

            val nextUrl = parsed.nextUrl
            val reachedLimit = nextSavedCount >= item.targetLimit
            val newPattern = extractPatternHint(urlToFetch, nextUrl.orEmpty())

            item = item.copy(
                novelTitle = item.novelTitle.ifBlank { parsed.displayNovelTitle },
                currentChapterLabel = parsed.displayChapterTitle,
                savedCount = nextSavedCount,
                savedUrls = item.savedUrls + normalizedUrl,
                savedHashes = if (parsed.contentHash.isNotBlank()) item.savedHashes + parsed.contentHash else item.savedHashes,
                savedChapterNumbers = if (parsed.chapterNumber != null && parsed.chapterNumber > 0) {
                    item.savedChapterNumbers + parsed.chapterNumber
                } else item.savedChapterNumbers,
                totalBytesSaved = item.totalBytesSaved + addedBytes,
                speedChaptersPerMinute = cpm,
                avgSecondsPerChapter = avgSec,
                lastNextPattern = newPattern.ifBlank { item.lastNextPattern },
            )

            if (reachedLimit) {
                item = item.copy(
                    status = NovelQueueStatus.COMPLETED,
                    statusMessage = "Completed! Saved ${item.savedCount} chapter(s).",
                    completedAtMillis = System.currentTimeMillis(),
                )
                queueStore.enqueueOrUpdate(item)
                modeStore.recordHistoryEntry(item.toLegacySession())
                onProgress(item, false)
                return item
            }

            if (nextUrl.isNullOrBlank() || NovelIdentity.normalizeUrl(nextUrl) == normalizedUrl) {
                item = item.copy(
                    status = NovelQueueStatus.COMPLETED,
                    statusMessage = if (parsed.isLikelyLastChapter) {
                        "Reached last chapter (${item.savedCount} saved)."
                    } else {
                        "No next chapter link found (${item.savedCount} saved)."
                    },
                    completedAtMillis = System.currentTimeMillis(),
                )
                queueStore.enqueueOrUpdate(item)
                modeStore.recordHistoryEntry(item.toLegacySession())
                onProgress(item, false)
                return item
            }

            item = item.copy(
                currentUrl = nextUrl,
                status = NovelQueueStatus.ACTIVE,
                statusMessage = buildSpeedSummary(item.savedCount, item.targetLimit, avgSec, cpm),
            )
            queueStore.enqueueOrUpdate(item)
            _state.value = _state.value.copy(activeItem = item)
            onProgress(item, false)

            delay(interChapterDelayMs)
        }

        val completed = item.copy(
            status = NovelQueueStatus.COMPLETED,
            statusMessage = "Completed (${item.savedCount}/${item.targetLimit}).",
            completedAtMillis = System.currentTimeMillis(),
        )
        queueStore.enqueueOrUpdate(completed)
        modeStore.recordHistoryEntry(completed.toLegacySession())
        return completed
    }

    private suspend fun fetchHtmlWithRetry(
        url: String,
        maxRetries: Int,
        baseDelayMs: Long,
    ): String? = withContext(Dispatchers.IO) {
        val cookieHeader = runCatching {
            CookieManager.getInstance().getCookie(url)
        }.getOrNull().orEmpty()

        var attempt = 0
        while (attempt < maxRetries) {
            if (pauseRequested || cancelRequested) return@withContext null
            attempt++
            try {
                val requestBuilder = Request.Builder()
                    .url(url)
                    .header(
                        "User-Agent",
                        "Mozilla/5.0 (Linux; Android 11; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36",
                    )
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .header("Accept-Language", "en-US,en;q=0.9")
                    .header("Cache-Control", "no-cache")
                if (cookieHeader.isNotBlank()) {
                    requestBuilder.header("Cookie", cookieHeader)
                }

                httpClient.newCall(requestBuilder.build()).execute().use { response ->
                    if (response.isSuccessful) {
                        val contentType = response.header("Content-Type").orEmpty()
                        if (contentType.isBlank() || contentType.contains("html", ignoreCase = true) || contentType.contains("text", ignoreCase = true)) {
                            val body = response.body?.string().orEmpty()
                            if (body.isNotBlank()) return@withContext body
                        }
                    }
                    // Don't retry client auth/paywall/404 errors aggressively
                    if (response.code in listOf(401, 403, 404, 410, 451)) {
                        return@withContext null
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: IOException) {
                // Retry below with backoff
            } catch (_: Exception) {
                // Retry below
            }
            if (attempt < maxRetries) {
                delay(baseDelayMs * attempt)
            }
        }
        null
    }

    private fun extractPatternHint(currentUrl: String, nextUrl: String): String {
        if (nextUrl.isBlank()) return ""
        val pathSegment = runCatching { java.net.URI(nextUrl).path.orEmpty() }.getOrDefault("")
        return when {
            pathSegment.contains("chapter", true) -> "chapter"
            pathSegment.contains("chap", true) -> "chap"
            pathSegment.contains("episode", true) -> "episode"
            currentUrl.contains("/ch-", true) && nextUrl.contains("/ch-", true) -> "/ch-"
            else -> ""
        }
    }

    private fun buildSpeedSummary(saved: Int, limit: Int, avgSec: Double, cpm: Double): String {
        val speedPart = if (cpm >= 0.5) {
            String.format("%.1f ch/m (%.1fs/ch)", cpm, avgSec)
        } else {
            "Measuring speed…"
        }
        return "$saved/$limit · $speedPart"
    }

    private fun NovelQueueItem.toLegacySession(): NovelAutomationSession = NovelAutomationSession(
        isActive = status == NovelQueueStatus.ACTIVE || status == NovelQueueStatus.PAUSED,
        state = when (status) {
            NovelQueueStatus.ACTIVE -> NovelAutomationState.RUNNING
            NovelQueueStatus.PAUSED, NovelQueueStatus.WAITING_NETWORK -> NovelAutomationState.PAUSED
            NovelQueueStatus.COMPLETED -> NovelAutomationState.COMPLETED
            NovelQueueStatus.CANCELED -> NovelAutomationState.STOPPED
            NovelQueueStatus.FAILED -> NovelAutomationState.FAILED
            NovelQueueStatus.QUEUED -> NovelAutomationState.IDLE
        },
        novelTitle = novelTitle,
        currentChapterTitle = currentChapterLabel,
        currentUrl = currentUrl,
        targetLimit = targetLimit,
        savedCount = savedCount,
        currentOperation = statusMessage,
        statusMessage = statusMessage,
        savedUrls = savedUrls,
        savedContentHashes = savedHashes,
        savedChapterNumbers = savedChapterNumbers,
        updatedAtMillis = updatedAtMillis,
        pausedForNetwork = status == NovelQueueStatus.WAITING_NETWORK,
        startedAtMillis = startedAtMillis,
        failedChapters = failedChapters,
    )

    companion object {
        /**
         * Returns true ONLY when the active chapter exposes a distinct `http(s)` next-chapter URL
         * that differs from the current page URL — ensuring SPA/JS-only readers (like CSNovels,
         * which often stay on a root URL or use icon-click state transitions) stay on the live
         * WebView fallback engine instead of failing in plain OkHttp.
         */
        fun shouldPreferBackgroundEngine(currentPageUrl: String, nextHref: String?): Boolean {
            val next = nextHref?.trim().orEmpty()
            if (!next.startsWith("http://", ignoreCase = true) && !next.startsWith("https://", ignoreCase = true)) {
                return false
            }
            val normCurrent = NovelIdentity.normalizeUrl(currentPageUrl)
            val normNext = NovelIdentity.normalizeUrl(next)
            if (normCurrent.isNotBlank() && normCurrent == normNext) return false
            val currentPath = runCatching { java.net.URI(currentPageUrl).path.orEmpty().trim('/') }.getOrDefault("")
            val nextPath = runCatching { java.net.URI(next).path.orEmpty().trim('/') }.getOrDefault("")
            val currentQuery = runCatching { java.net.URI(currentPageUrl).query.orEmpty() }.getOrDefault("")
            val nextQuery = runCatching { java.net.URI(next).query.orEmpty() }.getOrDefault("")
            if (currentPath.isEmpty() && currentQuery.isEmpty() && nextPath.isEmpty() && nextQuery.isEmpty()) {
                return false
            }
            val host = runCatching { java.net.URI(currentPageUrl).host.orEmpty().lowercase() }.getOrDefault("")
            if (host.endsWith("csnovels.com") && currentPath.isEmpty()) {
                return false
            }
            return true
        }

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .connectionPool(ConnectionPool(5, 3, TimeUnit.MINUTES))
            .build()
    }
}
