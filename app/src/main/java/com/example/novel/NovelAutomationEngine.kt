package com.example.novel

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface ArchiveSaveOutcome {
    data class Success(
        val archiveFileName: String,
        val fileSizeBytes: Long,
        val verifiedInArchive: Boolean,
    ) : ArchiveSaveOutcome

    data class Failure(val reason: String) : ArchiveSaveOutcome
}

sealed interface NextControlOutcome {
    data object Navigated : NextControlOutcome
    data class Unavailable(val reason: String) : NextControlOutcome
}

sealed interface PageLoadOutcome {
    data class Loaded(val url: String) : PageLoadOutcome
    data class Failed(val reason: String) : PageLoadOutcome
}

interface NovelAutomationHost {
    fun isNetworkAvailable(): Boolean
    suspend fun inspectCurrentPage(): NovelDetectionResult
    suspend fun saveAndVerifyChapter(
        novelTitle: String,
        chapterTitle: String,
        url: String,
    ): ArchiveSaveOutcome
    suspend fun existsInArchive(
        novelTitle: String,
        chapterTitle: String,
        chapterNumber: Int?,
        url: String,
        contentHash: String,
    ): Boolean
    suspend fun clickNextControl(control: NovelNavControl): NextControlOutcome
    suspend fun waitForPageLoad(previousUrl: String, timeoutMs: Long): PageLoadOutcome
    suspend fun persistSession(session: NovelAutomationSession)
    fun onForegroundStatusChanged(session: NovelAutomationSession)
    fun onForegroundStopped()
    fun onPausedForNetwork() {}
    fun onSessionFinished(session: NovelAutomationSession) {}
}

/**
 * Deterministic sequential automation controller for AI Novel Mode.
 *
 * Key guarantees:
 * - Saves and verifies the current chapter in the offline archive BEFORE clicking Next.
 * - Counts the starting chapter as chapter 1 and stops strictly at `targetLimit`.
 * - NEVER reports "Reached last chapter" merely because Next Chapter detection failed;
 *   pauses with a clear diagnostic message instead.
 * - Supports BOTH classic multi-page sites AND SPA readers (like csnovels.com) where
 *   the URL may stay at root while chapter number / content changes.
 * - Retries transient save failures up to `MAX_SAVE_RETRIES` times; never silently skips.
 */
class NovelAutomationEngine(
    private val host: NovelAutomationHost,
    private val scope: CoroutineScope,
    private val retryDelayMs: Long = 1_200L,
    private val pageSettleDelayMs: Long = 900L,
    private val politenessDelayMs: Long = 800L,
    private val loadTimeoutMs: Long = 20_000L,
    private val verifyPollAttempts: Int = 10,
    private val verifyPollDelayMs: Long = 1_000L,
    private val timingProvider: (() -> NovelTimingConfig)? = null,
) {
    private fun settleDelay(): Long = timingProvider?.invoke()?.pageSettleDelayMs ?: pageSettleDelayMs
    private fun politeDelay(): Long = timingProvider?.invoke()?.politenessDelayMs ?: politenessDelayMs
    private fun retryDelay(): Long = timingProvider?.invoke()?.retryDelayMs ?: retryDelayMs
    private fun loadTimeout(): Long = timingProvider?.invoke()?.loadTimeoutMs ?: loadTimeoutMs
    private val _session = MutableStateFlow(NovelAutomationSession())
    val session: StateFlow<NovelAutomationSession> = _session.asStateFlow()

    private var runnerJob: Job? = null

    fun restorePersistedSession(persisted: NovelAutomationSession) {
        if (runnerJob?.isActive == true) return
        val restored = if (persisted.state == NovelAutomationState.RUNNING) {
            persisted.copy(
                state = NovelAutomationState.PAUSED,
                currentOperation = "Paused after restart",
                statusMessage = "Progress restored (${persisted.savedCount}/${persisted.targetLimit}). Open the novel and tap Resume.",
            )
        } else {
            persisted
        }
        _session.value = restored
    }

    fun startFresh(
        detection: NovelDetectionResult,
        targetLimit: Int,
        skipConfirmation: Boolean = false,
    ): NovelAutomationSession {
        val safeLimit = targetLimit.coerceAtLeast(1)
        if (detection.isBlockedOrLogin) {
            val paused = NovelAutomationSession(
                isActive = true,
                state = NovelAutomationState.PAUSED,
                novelTitle = detection.displayNovelTitle,
                currentChapterTitle = detection.displayChapterLabel,
                currentChapterNumber = detection.chapterNumber,
                currentUrl = detection.pageUrl,
                targetLimit = safeLimit,
                savedCount = 0,
                currentOperation = "Blocked by website",
                statusMessage = detection.blockReason.ifBlank { "Website requires login or verification." },
            )
            updateAndPersist(paused, notifyRunning = false)
            return paused
        }

        if (!detection.isNovelChapter && !skipConfirmation) {
            val confirm = NovelAutomationSession(
                isActive = false,
                state = NovelAutomationState.NEEDS_CONFIRMATION,
                novelTitle = detection.displayNovelTitle,
                currentChapterTitle = detection.displayChapterLabel,
                currentChapterNumber = detection.chapterNumber,
                currentUrl = detection.pageUrl,
                targetLimit = safeLimit,
                savedCount = 0,
                currentOperation = "Waiting for confirmation",
                statusMessage = "This page may not be a novel chapter. Confirm before starting.",
            )
            updateAndPersist(confirm, notifyRunning = false)
            return confirm
        }

        val initial = NovelAutomationSession(
            isActive = true,
            state = NovelAutomationState.RUNNING,
            novelTitle = detection.displayNovelTitle,
            currentChapterTitle = detection.displayChapterLabel,
            currentChapterNumber = detection.chapterNumber,
            currentUrl = detection.pageUrl,
            targetLimit = safeLimit,
            savedCount = 0,
            currentOperation = "Preparing chapter 1",
            statusMessage = "Starting AI Novel Mode…",
            pausedForNetwork = false,
            startedAtMillis = System.currentTimeMillis(),
            failedChapters = emptyList(),
        )
        updateAndPersist(initial, notifyRunning = true)
        launchLoop(initialDetection = detection, isResuming = false)
        return initial
    }

    fun resume() {
        val current = _session.value
        if (runnerJob?.isActive == true && current.state == NovelAutomationState.RUNNING) return
        if (current.savedCount >= current.targetLimit) {
            val completed = current.copy(
                isActive = false,
                state = NovelAutomationState.COMPLETED,
                currentOperation = "Completed",
                statusMessage = "Saved all ${current.savedCount} / ${current.targetLimit} chapters.",
            )
            updateAndPersist(completed, notifyRunning = false)
            host.onForegroundStopped()
            return
        }
        val resumed = current.copy(
            isActive = true,
            state = NovelAutomationState.RUNNING,
            currentOperation = "Resuming session",
            statusMessage = "Inspecting current chapter before continuing…",
            pausedForNetwork = false,
            startedAtMillis = if (current.startedAtMillis > 0L) current.startedAtMillis else System.currentTimeMillis(),
        )
        updateAndPersist(resumed, notifyRunning = true)
        launchLoop(initialDetection = null, isResuming = true)
    }

    /**
     * Automatically resumes ONLY when paused due to lost internet connectivity.
     * Manual user pauses (`pausedForNetwork == false`) are strictly respected and never auto-resumed.
     */
    fun onNetworkRestored(): Boolean {
        val current = _session.value
        if (current.state == NovelAutomationState.PAUSED && current.pausedForNetwork && current.isActive) {
            resume()
            return true
        }
        return false
    }

    fun retryFailedChapters(): Boolean {
        val current = _session.value
        if (current.failedChapters.isEmpty() && current.state != NovelAutomationState.FAILED) return false
        resume()
        return true
    }

    fun pause(reason: String = "Paused by user.", forNetwork: Boolean = false) {
        runnerJob?.cancel()
        runnerJob = null
        val current = _session.value
        if (current.state == NovelAutomationState.IDLE ||
            current.state == NovelAutomationState.COMPLETED ||
            current.state == NovelAutomationState.STOPPED
        ) {
            return
        }
        val paused = current.copy(
            isActive = true,
            state = NovelAutomationState.PAUSED,
            currentOperation = if (forNetwork) "Waiting for internet" else "Paused",
            statusMessage = reason,
            pausedForNetwork = forNetwork,
        )
        updateAndPersist(paused, notifyRunning = false)
        host.onForegroundStatusChanged(paused)
        if (forNetwork) host.onPausedForNetwork()
    }

    fun stop() {
        runnerJob?.cancel()
        runnerJob = null
        val current = _session.value
        val stopped = current.copy(
            isActive = false,
            state = NovelAutomationState.STOPPED,
            currentOperation = "Stopped",
            pausedForNetwork = false,
            statusMessage = if (current.savedCount > 0) {
                "Stopped after saving ${current.savedCount} / ${current.targetLimit} chapters."
            } else {
                "Automation stopped."
            },
        )
        updateAndPersist(stopped, notifyRunning = false)
        host.onSessionFinished(stopped)
        host.onForegroundStopped()
    }

    private fun launchLoop(
        initialDetection: NovelDetectionResult?,
        isResuming: Boolean,
    ) {
        runnerJob?.cancel()
        runnerJob = scope.launch {
            try {
                var pendingDetection = initialDetection
                var expectAlreadySavedOnFirstPass = isResuming
                var steppedAfterNextClick = false
                var previousChapterNumber: Int? = null
                var previousContentHash = ""

                while (true) {
                    if (_session.value.state != NovelAutomationState.RUNNING) return@launch

                    if (!host.isNetworkAvailable()) {
                        pauseForNetworkInternal("Internet connection lost. Will automatically resume when reconnected.")
                        return@launch
                    }

                    // 1. Inspect current chapter
                    val detection = if (pendingDetection != null) {
                        val reused = pendingDetection
                        pendingDetection = null
                        reused
                    } else {
                        updateSession {
                            it.copy(currentOperation = "Inspecting chapter ${it.nextChapterOrdinal}")
                        }
                        val settle = settleDelay()
                        if (settle > 0L) delay(settle)
                        host.inspectCurrentPage()
                    }

                    val active = _session.value
                    if (detection.isBlockedOrLogin) {
                        pauseInternal(
                            detection.blockReason.ifBlank {
                                "Website requires login or verification. Complete it manually, then tap Resume."
                            },
                        )
                        return@launch
                    }

                    val novelTitle = active.novelTitle.ifBlank { detection.displayNovelTitle }
                    val chapterTitle = detection.displayChapterLabel
                    val normalizedUrl = NovelPageInspector.normalizeChapterUrl(detection.pageUrl)

                    if (detection.pageUrl.isBlank() ||
                        (!detection.pageUrl.startsWith("http://") && !detection.pageUrl.startsWith("https://"))
                    ) {
                        pauseInternal("Current page is not a live webpage. Open the novel chapter and tap Resume.")
                        return@launch
                    }

                    updateSession {
                        it.copy(
                            novelTitle = novelTitle,
                            currentChapterTitle = chapterTitle,
                            currentChapterNumber = detection.chapterNumber,
                            currentUrl = detection.pageUrl,
                        )
                    }

                    // If we just clicked Next on an SPA page, confirm the actual chapter changed
                    if (steppedAfterNextClick) {
                        val sameNum = previousChapterNumber != null && detection.chapterNumber == previousChapterNumber
                        val sameHash = previousContentHash.isNotBlank() && detection.contentHash == previousContentHash
                        if (sameNum && (sameHash || detection.contentHash.isBlank())) {
                            pauseInternal("Next Chapter stayed on $chapterTitle. Paused to prevent an endless loop.")
                            return@launch
                        }
                    }

                    // 2. Duplicate detection
                    val isDupInSession = NovelPageInspector.isDuplicateChapter(
                        candidateUrl = detection.pageUrl,
                        candidateContentHash = detection.contentHash,
                        candidateChapterNumber = detection.chapterNumber,
                        savedNormalizedUrls = _session.value.savedUrls,
                        savedContentHashes = _session.value.savedContentHashes,
                        savedChapterNumbers = _session.value.savedChapterNumbers,
                    )

                    if (isDupInSession) {
                        if (expectAlreadySavedOnFirstPass) {
                            expectAlreadySavedOnFirstPass = false
                            val nextControl = resolveEffectiveNextControl(detection)
                            if (nextControl == null) {
                                pauseInternal("Could not identify the Next Chapter (>) icon on $chapterTitle. Open AI Novel Mode and tap \"Pick Next (>) icon\" to teach it, then tap Resume.")
                                return@launch
                            }
                            if (nextControl.isDisabled || detection.isLikelyLastChapter) {
                                completeLastChapter(_session.value.savedCount)
                                return@launch
                            }
                            previousChapterNumber = detection.chapterNumber
                            previousContentHash = detection.contentHash
                            val nextLoaded = advanceToNextChapter(detection, nextControl) ?: return@launch
                            pendingDetection = nextLoaded
                            steppedAfterNextClick = true
                            continue
                        } else if (steppedAfterNextClick) {
                            pauseInternal("Next Chapter opened an already-saved chapter ($chapterTitle). Paused to prevent duplicates.")
                            return@launch
                        }
                    }
                    expectAlreadySavedOnFirstPass = false

                    // 3. Check existing offline archive so we never duplicate across sessions
                    val alreadyInArchive = if (isResuming && isDupInSession) {
                        true
                    } else {
                        host.existsInArchive(
                            novelTitle = novelTitle,
                            chapterTitle = chapterTitle,
                            chapterNumber = detection.chapterNumber,
                            url = detection.pageUrl,
                            contentHash = detection.contentHash,
                        )
                    }

                    if (alreadyInArchive && !steppedAfterNextClick) {
                        val updatedUrls = if (normalizedUrl.isNotBlank()) _session.value.savedUrls + normalizedUrl else _session.value.savedUrls
                        val updatedHashes = if (detection.contentHash.isNotBlank()) _session.value.savedContentHashes + detection.contentHash else _session.value.savedContentHashes
                        val updatedNums = if (detection.chapterNumber != null) _session.value.savedChapterNumbers + detection.chapterNumber else _session.value.savedChapterNumbers
                        updateAndPersist(
                            _session.value.copy(
                                savedUrls = updatedUrls,
                                savedContentHashes = updatedHashes,
                                savedChapterNumbers = updatedNums,
                                currentOperation = "Already saved — advancing",
                                statusMessage = "$chapterTitle is already in your offline archive.",
                            ),
                            notifyRunning = true,
                        )
                        val nextControl = resolveEffectiveNextControl(detection)
                        if (nextControl == null) {
                            // CRITICAL: NEVER say "Reached last chapter" when Next Chapter detection simply failed!
                            pauseInternal("$chapterTitle is already saved, but AI Novel Mode could not identify the Next (>) icon. Tap \"Pick Next (>) icon\" to point it out, then Resume.")
                            return@launch
                        }
                        if (nextControl.isDisabled || detection.isLikelyLastChapter) {
                            completeLastChapter(_session.value.savedCount)
                            return@launch
                        }
                        previousChapterNumber = detection.chapterNumber
                        previousContentHash = detection.contentHash
                        val nextLoaded = advanceToNextChapter(detection, nextControl) ?: return@launch
                        pendingDetection = nextLoaded
                        steppedAfterNextClick = true
                        continue
                    }

                    // 4. Capture, save, and verify current chapter with retries — NEVER silently skip an unsaved chapter
                    val ordinal = _session.value.nextChapterOrdinal
                    updateSession {
                        it.copy(
                            currentOperation = "Capturing chapter $ordinal",
                            statusMessage = "Capturing $chapterTitle…",
                        )
                    }
                    val saveOutcome = saveWithRetries(
                        novelTitle = novelTitle,
                        chapterTitle = chapterTitle,
                        url = detection.pageUrl,
                        ordinal = ordinal,
                    )

                    when (saveOutcome) {
                        is ArchiveSaveOutcome.Failure -> {
                            val record = FailedChapterRecord(
                                chapterTitle = chapterTitle,
                                chapterNumber = detection.chapterNumber,
                                url = detection.pageUrl,
                                reason = saveOutcome.reason,
                            )
                            failInternal(
                                "Failed to save $chapterTitle after ${NovelAutomationSession.MAX_SAVE_RETRIES} attempts: ${saveOutcome.reason}",
                                failedRecord = record,
                            )
                            return@launch
                        }
                        is ArchiveSaveOutcome.Success -> {
                            updateSession {
                                it.copy(
                                    currentOperation = "Verifying chapter $ordinal",
                                    statusMessage = "Verifying $chapterTitle in offline storage…",
                                )
                            }
                            if (!saveOutcome.verifiedInArchive) {
                                failInternal("Saved file could not be verified in the offline archive. Automation failed safely to prevent skipping $chapterTitle.")
                                return@launch
                            }
                            val before = _session.value
                            val newCount = before.savedCount + 1
                            val updatedSession = before.copy(
                                savedCount = newCount,
                                lastSavedUrl = detection.pageUrl,
                                lastSavedArchiveFileName = saveOutcome.archiveFileName,
                                lastSavedChapterNumber = detection.chapterNumber,
                                lastSavedContentHash = detection.contentHash,
                                savedUrls = if (normalizedUrl.isNotBlank()) before.savedUrls + normalizedUrl else before.savedUrls,
                                savedContentHashes = if (detection.contentHash.isNotBlank()) before.savedContentHashes + detection.contentHash else before.savedContentHashes,
                                savedChapterNumbers = if (detection.chapterNumber != null) before.savedChapterNumbers + detection.chapterNumber else before.savedChapterNumbers,
                                currentOperation = "Verified chapter $newCount",
                                statusMessage = "Saved $chapterTitle ($newCount / ${before.targetLimit})",
                            )
                            updateAndPersist(updatedSession, notifyRunning = true)

                            // 5. Stop strictly once requested chapter limit is reached
                            if (newCount >= updatedSession.targetLimit) {
                                val done = updatedSession.copy(
                                    isActive = false,
                                    state = NovelAutomationState.COMPLETED,
                                    currentOperation = "Completed",
                                    pausedForNetwork = false,
                                    statusMessage = "Successfully saved $newCount / ${updatedSession.targetLimit} chapters.",
                                )
                                updateAndPersist(done, notifyRunning = false)
                                host.onSessionFinished(done)
                                host.onForegroundStopped()
                                return@launch
                            }

                            // 6. Locate and click the real Next Chapter control (or chapter-list fallback)
                            val nextControl = resolveEffectiveNextControl(detection)
                            if (nextControl == null) {
                                pauseInternal("Saved $newCount / ${updatedSession.targetLimit} chapters, but could not identify the Next (>) icon. Open AI Novel Mode and tap \"Pick Next (>) icon\", then tap Resume.")
                                return@launch
                            }
                            if (nextControl.isDisabled || detection.isLikelyLastChapter) {
                                completeLastChapter(newCount)
                                return@launch
                            }

                            previousChapterNumber = detection.chapterNumber
                            previousContentHash = detection.contentHash
                            val polite = politeDelay()
                            if (polite > 0L) delay(polite)
                            val nextLoaded = advanceToNextChapter(detection, nextControl) ?: return@launch
                            pendingDetection = nextLoaded
                            steppedAfterNextClick = true
                        }
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                pauseInternal(t.message?.takeIf { it.isNotBlank() } ?: "Automation encountered an unexpected error.")
            }
        }
    }

    private suspend fun saveWithRetries(
        novelTitle: String,
        chapterTitle: String,
        url: String,
        ordinal: Int,
    ): ArchiveSaveOutcome {
        var lastFailure: ArchiveSaveOutcome.Failure? = null
        for (attempt in 1..NovelAutomationSession.MAX_SAVE_RETRIES) {
            val opLabel = if (attempt == 1) {
                "Saving chapter $ordinal"
            } else {
                "Retrying chapter $ordinal (attempt $attempt/${NovelAutomationSession.MAX_SAVE_RETRIES})"
            }
            updateSession { it.copy(currentOperation = opLabel) }
            val result = host.saveAndVerifyChapter(novelTitle, chapterTitle, url)
            when (result) {
                is ArchiveSaveOutcome.Success -> {
                    updateSession { it.copy(currentOperation = "Verifying save") }
                    return result
                }
                is ArchiveSaveOutcome.Failure -> {
                    lastFailure = result
                    val rDelay = retryDelay()
                    if (attempt < NovelAutomationSession.MAX_SAVE_RETRIES && rDelay > 0L) {
                        delay(rDelay)
                    }
                }
            }
        }
        return lastFailure ?: ArchiveSaveOutcome.Failure("Unable to archive chapter.")
    }

    private fun resolveEffectiveNextControl(detection: NovelDetectionResult): NovelNavControl? {
        detection.nextControl?.let { return it }
        val fallbackUrl = detection.chapterListNextUrl.trim()
        if (fallbackUrl.startsWith("http://", ignoreCase = true) || fallbackUrl.startsWith("https://", ignoreCase = true)) {
            return NovelNavControl(
                text = "Next from chapter list",
                href = fallbackUrl,
                role = "next",
                score = 88,
                detectionMethod = "Chapter list link",
            )
        }
        return null
    }

    private suspend fun advanceToNextChapter(
        currentDetection: NovelDetectionResult,
        control: NovelNavControl,
    ): NovelDetectionResult? {
        val nextOrd = _session.value.nextChapterOrdinal
        updateSession {
            it.copy(
                currentOperation = "Opening next chapter",
                statusMessage = "Opening chapter $nextOrd…",
            )
        }
        when (val clickResult = host.clickNextControl(control)) {
            is NextControlOutcome.Unavailable -> {
                pauseInternal("Could not open Next Chapter: ${clickResult.reason}")
                return null
            }
            NextControlOutcome.Navigated -> Unit
        }

        updateSession {
            it.copy(
                currentOperation = "Loading chapter $nextOrd",
                statusMessage = "Waiting for chapter $nextOrd to finish loading…",
            )
        }
        val loadResult = host.waitForPageLoad(currentDetection.pageUrl, loadTimeout())

        // Poll after both Loaded AND Failed (SPA/AJAX readers often render content asynchronously
        // after navigation or without firing onPageFinished).
        val prevNormalizedUrl = NovelPageInspector.normalizeChapterUrl(currentDetection.pageUrl)
        val attempts = verifyPollAttempts.coerceAtLeast(1)
        var lastCheck: NovelDetectionResult? = null
        val settle = settleDelay()
        for (attempt in 1..attempts) {
            if (_session.value.state != NovelAutomationState.RUNNING) return null
            if (attempt == 1 && settle > 0L) {
                delay(settle)
            } else if (attempt > 1 && verifyPollDelayMs > 0L) {
                delay(verifyPollDelayMs)
            }
            val check = host.inspectCurrentPage()
            lastCheck = check
            if (check.isBlockedOrLogin) {
                return check
            }
            val numChanged = check.chapterNumber != null &&
                check.chapterNumber != currentDetection.chapterNumber
            val hashChanged = check.contentHash.isNotBlank() &&
                check.contentHash != currentDetection.contentHash
            val nextNormalizedUrl = NovelPageInspector.normalizeChapterUrl(check.pageUrl)
            val urlChanged = nextNormalizedUrl.isNotBlank() && nextNormalizedUrl != prevNormalizedUrl
            val readableContent = check.wordCount >= 100 || check.isNovelChapter

            if (readableContent && (numChanged || hashChanged || urlChanged)) {
                return check
            }
        }

        val reason = when (loadResult) {
            is PageLoadOutcome.Failed -> loadResult.reason
            is PageLoadOutcome.Loaded -> {
                val stalledLabel = lastCheck?.displayChapterLabel?.ifBlank { currentDetection.displayChapterLabel }
                    ?: currentDetection.displayChapterLabel
                "Page loaded but chapter content did not change from $stalledLabel."
            }
        }
        pauseInternal("Next chapter did not load: $reason")
        return null
    }

    private fun completeLastChapter(savedCount: Int) {
        val done = _session.value.copy(
            isActive = false,
            state = NovelAutomationState.COMPLETED,
            currentOperation = "Reached last chapter",
            pausedForNetwork = false,
            statusMessage = "Reached the last available chapter. Saved $savedCount chapter(s) offline.",
        )
        updateAndPersist(done, notifyRunning = false)
        host.onSessionFinished(done)
        host.onForegroundStopped()
    }

    private fun pauseForNetworkInternal(reason: String) {
        val paused = _session.value.copy(
            isActive = true,
            state = NovelAutomationState.PAUSED,
            currentOperation = "Waiting for internet",
            statusMessage = reason,
            pausedForNetwork = true,
        )
        updateAndPersist(paused, notifyRunning = false)
        host.onForegroundStatusChanged(paused)
        host.onPausedForNetwork()
    }

    private fun pauseInternal(reason: String) {
        val paused = _session.value.copy(
            isActive = true,
            state = NovelAutomationState.PAUSED,
            currentOperation = "Paused",
            statusMessage = reason,
            pausedForNetwork = false,
        )
        updateAndPersist(paused, notifyRunning = false)
        host.onForegroundStatusChanged(paused)
    }

    private fun failInternal(reason: String, failedRecord: FailedChapterRecord? = null) {
        val current = _session.value
        val updatedFailures = if (failedRecord != null) {
            (current.failedChapters.filterNot { it.url.isNotBlank() && it.url == failedRecord.url } + failedRecord)
                .takeLast(50)
        } else {
            current.failedChapters
        }
        val failed = current.copy(
            isActive = true,
            state = NovelAutomationState.FAILED,
            currentOperation = "Failed",
            statusMessage = reason,
            pausedForNetwork = false,
            failedChapters = updatedFailures,
        )
        updateAndPersist(failed, notifyRunning = false)
        host.onForegroundStatusChanged(failed)
    }

    private fun updateSession(transform: (NovelAutomationSession) -> NovelAutomationSession) {
        val next = transform(_session.value).copy(updatedAtMillis = System.currentTimeMillis())
        _session.value = next
        if (next.state == NovelAutomationState.RUNNING) {
            host.onForegroundStatusChanged(next)
        }
    }

    private fun updateAndPersist(next: NovelAutomationSession, notifyRunning: Boolean) {
        val stamped = next.copy(updatedAtMillis = System.currentTimeMillis())
        _session.value = stamped
        scope.launch { host.persistSession(stamped) }
        if (notifyRunning) {
            host.onForegroundStatusChanged(stamped)
        }
    }
}
