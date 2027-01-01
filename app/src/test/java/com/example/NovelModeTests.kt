package com.example

import com.example.novel.ArchiveSaveOutcome
import com.example.novel.NextControlOutcome
import com.example.novel.NovelAutomationEngine
import com.example.novel.NovelAutomationHost
import com.example.novel.NovelAutomationSession
import com.example.novel.NovelAutomationState
import com.example.novel.NovelDetectionResult
import com.example.novel.NovelNavControl
import com.example.novel.NovelPageInspector
import com.example.novel.PageLoadOutcome
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30]) // Android 11 verification
class NovelModeTests {

    private class FakeNovelHost(
        val pages: MutableMap<String, NovelDetectionResult>,
        private val initialUrl: String,
    ) : NovelAutomationHost {
        var online: Boolean = true
        var currentUrl: String = initialUrl
        var failSavesRemaining: Int = 0
        var alwaysFailSave: Boolean = false
        var verifyArchive: Boolean = true
        var clickCount: Int = 0
        var savedRecords: MutableList<Triple<String, String, String>> = mutableListOf()
        var existingArchiveUrls: MutableSet<String> = mutableSetOf()
        var persistedSessions: MutableList<NovelAutomationSession> = mutableListOf()
        var foregroundStoppedCount: Int = 0

        override fun isNetworkAvailable(): Boolean = online

        override suspend fun inspectCurrentPage(): NovelDetectionResult {
            return pages[currentUrl] ?: error("No fake page registered for $currentUrl")
        }

        override suspend fun saveAndVerifyChapter(
            novelTitle: String,
            chapterTitle: String,
            url: String,
        ): ArchiveSaveOutcome {
            if (alwaysFailSave) return ArchiveSaveOutcome.Failure("Disk full")
            if (failSavesRemaining > 0) {
                failSavesRemaining--
                return ArchiveSaveOutcome.Failure("Transient write error")
            }
            savedRecords.add(Triple(novelTitle, chapterTitle, url))
            existingArchiveUrls.add(NovelPageInspector.normalizeChapterUrl(url))
            return ArchiveSaveOutcome.Success(
                archiveFileName = "chapter_${savedRecords.size}.mht",
                fileSizeBytes = 12_345L,
                verifiedInArchive = verifyArchive,
            )
        }

        var forceExistsInArchive: Boolean = false

        override suspend fun existsInArchive(
            novelTitle: String,
            chapterTitle: String,
            chapterNumber: Int?,
            url: String,
            contentHash: String,
        ): Boolean {
            if (forceExistsInArchive) return true
            val isRoot = NovelPageInspector.normalizeChapterUrl(url).let { norm ->
                runCatching {
                    val p = java.net.URI(norm).path.orEmpty()
                    p.isBlank() || p == "/"
                }.getOrDefault(false)
            }
            if (!isRoot && NovelPageInspector.normalizeChapterUrl(url) in existingArchiveUrls) return true
            return false
        }

        var onSpaClick: (() -> Unit)? = null

        override suspend fun clickNextControl(control: NovelNavControl): NextControlOutcome {
            if (control.href.isBlank()) {
                val spa = onSpaClick ?: return NextControlOutcome.Unavailable("Missing href")
                clickCount++
                spa()
                return NextControlOutcome.Navigated
            }
            clickCount++
            currentUrl = control.href
            return NextControlOutcome.Navigated
        }

        override suspend fun waitForPageLoad(previousUrl: String, timeoutMs: Long): PageLoadOutcome {
            return PageLoadOutcome.Loaded(currentUrl)
        }

        override suspend fun persistSession(session: NovelAutomationSession) {
            persistedSessions.add(session)
        }

        override fun onForegroundStatusChanged(session: NovelAutomationSession) = Unit

        override fun onForegroundStopped() {
            foregroundStoppedCount++
        }
    }

    private fun chapterPage(
        num: Int,
        novel: String = "Shadow Monarch",
        nextUrl: String? = "https://novels.example/shadow-monarch/chapter-${num + 1}",
        nextDisabled: Boolean = false,
        contentHash: String = "hash_ch_$num",
        url: String = "https://novels.example/shadow-monarch/chapter-$num",
    ): NovelDetectionResult {
        val next = if (nextUrl != null || nextDisabled) {
            NovelNavControl(
                text = "Next Chapter",
                href = nextUrl.orEmpty(),
                selector = "#next-chap",
                score = 95,
                isDisabled = nextDisabled,
            )
        } else null
        return NovelDetectionResult(
            pageUrl = url,
            pageTitle = "$novel - Chapter $num",
            novelTitle = novel,
            chapterTitle = "Chapter $num: Trial",
            chapterNumber = num,
            wordCount = 1_450,
            paragraphCount = 28,
            contentHash = contentHash,
            previousControl = if (num > 1) {
                NovelNavControl("Previous Chapter", "https://novels.example/shadow-monarch/chapter-${num - 1}", "#prev-chap", 95, false)
            } else null,
            nextControl = next,
            confidenceScore = 100,
            isNovelChapter = true,
        )
    }

    @Test
    fun inspector_parsesConfidentNovelChapterFromQuotedWebViewJson() {
        val raw = """
            "{\"url\":\"https://csnovels.example/book/chapter-41\",\"pageTitle\":\"I'm A Quadrillionaire - Chapter 41\",\"novelTitle\":\"I'm A Quadrillionaire\",\"chapterTitle\":\"Chapter 41\",\"chapterNumber\":41,\"wordCount\":1820,\"paragraphCount\":34,\"contentPreview\":\"Lake City was a city by the sea with many tall towers and bright lights across the harbor.\",\"blocked\":false,\"blockReason\":\"\",\"prev\":{\"text\":\"Previous Chapter\",\"href\":\"https://csnovels.example/book/chapter-40\",\"selector\":\"#prev\",\"score\":90,\"isDisabled\":false},\"next\":{\"text\":\"Next Chapter\",\"href\":\"https://csnovels.example/book/chapter-42\",\"selector\":\"#next\",\"score\":95,\"isDisabled\":false}}"
        """.trimIndent()

        val result = NovelPageInspector.parseInspectionResult(raw)
        assertTrue(result.isNovelChapter)
        assertFalse(result.isBlockedOrLogin)
        assertEquals("I'm A Quadrillionaire", result.novelTitle)
        assertEquals(41, result.chapterNumber)
        assertEquals("Chapter 41", result.chapterTitle)
        assertEquals("https://csnovels.example/book/chapter-42", result.nextControl?.href)
        assertEquals("https://csnovels.example/book/chapter-40", result.previousControl?.href)
        assertTrue(result.confidenceScore >= 90)
    }

    @Test
    fun inspector_detectsLoginAndCaptchaBlockPages() {
        val raw = """
            "{\"url\":\"https://novels.example/login\",\"pageTitle\":\"Just a moment...\",\"novelTitle\":\"\",\"chapterTitle\":\"\",\"chapterNumber\":-1,\"wordCount\":25,\"paragraphCount\":1,\"contentPreview\":\"Verify you are human\",\"blocked\":true,\"blockReason\":\"Security check or CAPTCHA detected.\",\"prev\":null,\"next\":null}"
        """.trimIndent()

        val result = NovelPageInspector.parseInspectionResult(raw)
        assertTrue(result.isBlockedOrLogin)
        assertFalse(result.isNovelChapter)
        assertEquals(0, result.confidenceScore)
        assertNull(result.nextControl)
    }

    @Test
    fun duplicateDetection_normalizesUrlsAndTracksFingerprints() {
        val normalized = NovelPageInspector.normalizeChapterUrl("https://www.novels.example/book/ch-1/?utm_source=x#top")
        assertEquals("https://novels.example/book/ch-1", normalized)

        assertTrue(
            NovelPageInspector.isDuplicateChapter(
                candidateUrl = "https://novels.example/book/ch-1/",
                candidateContentHash = "",
                candidateChapterNumber = null,
                savedNormalizedUrls = setOf(normalized),
                savedContentHashes = emptySet(),
                savedChapterNumbers = emptySet(),
            ),
        )
        assertTrue(
            NovelPageInspector.isDuplicateChapter(
                candidateUrl = "https://other.example/mirror",
                candidateContentHash = "abc123",
                candidateChapterNumber = null,
                savedNormalizedUrls = emptySet(),
                savedContentHashes = setOf("abc123"),
                savedChapterNumbers = emptySet(),
            ),
        )
        assertFalse(
            NovelPageInspector.isDuplicateChapter(
                candidateUrl = "https://novels.example/book/ch-2",
                candidateContentHash = "def456",
                candidateChapterNumber = 2,
                savedNormalizedUrls = setOf(normalized),
                savedContentHashes = setOf("abc123"),
                savedChapterNumbers = setOf(1),
            ),
        )
    }

    @Test
    fun engine_savesExactTargetLimitSequentiallyStartingAtChapterOne() = runTest {
        val pages = mutableMapOf(
            "https://novels.example/shadow-monarch/chapter-1" to chapterPage(1),
            "https://novels.example/shadow-monarch/chapter-2" to chapterPage(2),
            "https://novels.example/shadow-monarch/chapter-3" to chapterPage(3),
            "https://novels.example/shadow-monarch/chapter-4" to chapterPage(4),
        )
        val host = FakeNovelHost(pages, "https://novels.example/shadow-monarch/chapter-1")
        val engine = NovelAutomationEngine(
            host = host,
            scope = this,
            retryDelayMs = 0L,
            pageSettleDelayMs = 0L,
            politenessDelayMs = 0L,
        )

        engine.startFresh(pages.getValue(host.currentUrl), targetLimit = 3)
        advanceUntilIdle()

        val finalState = engine.session.value
        assertEquals(NovelAutomationState.COMPLETED, finalState.state)
        assertEquals(3, finalState.savedCount)
        assertEquals(100, finalState.progressPercent)
        assertEquals(3, host.savedRecords.size)
        assertEquals(2, host.clickCount)
        assertEquals(1, host.foregroundStoppedCount)
    }

    @Test
    fun engine_retriesTransientSaveFailureAndNeverSilentlySkips() = runTest {
        val p1 = chapterPage(1)
        val p2 = chapterPage(2, nextUrl = null, nextDisabled = true)
        val host = FakeNovelHost(
            mutableMapOf(p1.pageUrl to p1, p2.pageUrl to p2),
            p1.pageUrl,
        )
        host.failSavesRemaining = 2

        val engine = NovelAutomationEngine(host, this, 0L, 0L, 0L)
        engine.startFresh(p1, targetLimit = 5)
        advanceUntilIdle()

        assertEquals(NovelAutomationState.COMPLETED, engine.session.value.state)
        assertEquals(2, engine.session.value.savedCount)
        assertTrue(engine.session.value.currentOperation.contains("last chapter", ignoreCase = true))

        // Always failing save must transition to FAILED, never skip or claim saved
        val p3 = chapterPage(3)
        val failHost = FakeNovelHost(mutableMapOf(p3.pageUrl to p3), p3.pageUrl).apply {
            alwaysFailSave = true
        }
        val failEngine = NovelAutomationEngine(failHost, this, 0L, 0L, 0L)
        failEngine.startFresh(p3, targetLimit = 5)
        advanceUntilIdle()

        assertEquals(NovelAutomationState.FAILED, failEngine.session.value.state)
        assertEquals(0, failEngine.session.value.savedCount)
        assertEquals(0, failHost.clickCount)
    }

    @Test
    fun engine_requiresConfirmationForOrdinaryWebPageAndPausesOnLoginOrDuplicate() = runTest {
        val ordinary = NovelDetectionResult(
            pageUrl = "https://www.google.com/search?q=weather",
            pageTitle = "weather - Google Search",
            wordCount = 60,
            isNovelChapter = false,
            confidenceScore = 10,
        )
        val host = FakeNovelHost(mutableMapOf(ordinary.pageUrl to ordinary), ordinary.pageUrl)
        val engine = NovelAutomationEngine(host, this, 0L, 0L, 0L)

        engine.startFresh(ordinary, targetLimit = 10)
        advanceUntilIdle()
        assertEquals(NovelAutomationState.NEEDS_CONFIRMATION, engine.session.value.state)
        assertEquals(0, host.savedRecords.size)

        // Duplicate loop after clicking Next must pause instead of looping
        val ch1 = chapterPage(1, nextUrl = "https://novels.example/shadow-monarch/chapter-1-dup", contentHash = "same_body")
        val ch1Dup = chapterPage(1, nextUrl = "https://novels.example/shadow-monarch/chapter-1", contentHash = "same_body", url = "https://novels.example/shadow-monarch/chapter-1-dup")
        val dupHost = FakeNovelHost(mutableMapOf(ch1.pageUrl to ch1, ch1Dup.pageUrl to ch1Dup), ch1.pageUrl)
        val dupEngine = NovelAutomationEngine(dupHost, this, 0L, 0L, 0L)

        dupEngine.startFresh(ch1, targetLimit = 10)
        advanceUntilIdle()
        assertEquals(NovelAutomationState.PAUSED, dupEngine.session.value.state)
        assertEquals(1, dupEngine.session.value.savedCount)
        assertTrue(
            dupEngine.session.value.statusMessage.contains("duplicate", ignoreCase = true) ||
                dupEngine.session.value.statusMessage.contains("stayed on", ignoreCase = true),
        )
    }

    @Test
    fun engine_restoresPersistedSessionPausedAndResumesWithoutDuplicates() = runTest {
        val ch1 = chapterPage(1)
        val ch2 = chapterPage(2)
        val ch3 = chapterPage(3)
        val host = FakeNovelHost(
            mutableMapOf(ch1.pageUrl to ch1, ch2.pageUrl to ch2, ch3.pageUrl to ch3),
            ch1.pageUrl,
        )
        host.existingArchiveUrls.add(NovelPageInspector.normalizeChapterUrl(ch1.pageUrl))

        val engine = NovelAutomationEngine(host, this, 0L, 0L, 0L)
        engine.restorePersistedSession(
            NovelAutomationSession(
                isActive = true,
                state = NovelAutomationState.RUNNING,
                novelTitle = "Shadow Monarch",
                targetLimit = 3,
                savedCount = 1,
                savedUrls = setOf(NovelPageInspector.normalizeChapterUrl(ch1.pageUrl)),
                savedContentHashes = setOf(ch1.contentHash),
                savedChapterNumbers = setOf(1),
            ),
        )
        assertEquals(NovelAutomationState.PAUSED, engine.session.value.state)

        engine.resume()
        advanceUntilIdle()

        assertEquals(NovelAutomationState.COMPLETED, engine.session.value.state)
        assertEquals(3, engine.session.value.savedCount)
        assertEquals(listOf(ch2.pageUrl, ch3.pageUrl), host.savedRecords.map { it.third })
    }

    @Test
    fun engine_pausesWhenNextControlMissingAndStopsCleanly() = runTest {
        val ch1 = chapterPage(1, nextUrl = null, nextDisabled = false)
        val host = FakeNovelHost(mutableMapOf(ch1.pageUrl to ch1), ch1.pageUrl)
        val engine = NovelAutomationEngine(host, this, 0L, 0L, 0L)

        engine.startFresh(ch1, targetLimit = 20)
        advanceUntilIdle()

        assertEquals(NovelAutomationState.PAUSED, engine.session.value.state)
        assertEquals(1, engine.session.value.savedCount)
        assertTrue(engine.session.value.statusMessage.contains("Next (>) icon", ignoreCase = true))
        assertTrue(engine.session.value.statusMessage.contains("Pick Next", ignoreCase = true))

        engine.stop()
        assertEquals(NovelAutomationState.STOPPED, engine.session.value.state)
        assertFalse(engine.session.value.isActive)
    }

    @Test
    fun inspector_parsesDetectionMethodAndLastChapterFlag() {
        val raw = """
            "{\"url\":\"https://csnovels.com/\",\"pageTitle\":\"I'm A Quadrillionaire - Chapter 155 | CS Novels\",\"novelTitle\":\"I'm A Quadrillionaire\",\"chapterTitle\":\"Chapter 155\",\"chapterNumber\":155,\"wordCount\":777,\"paragraphCount\":22,\"contentPreview\":\"After David left Bobby's house, David asked Wayne and Gordon to drive a car to Aunt Sally's house to help them to move their things.\",\"blocked\":false,\"blockReason\":\"\",\"isLikelyLastChapter\":false,\"prev\":{\"text\":\"Previous Chapter (<)\",\"href\":\"\",\"selector\":\"div.reader-bar > button:nth-of-type(1)\",\"score\":84,\"isDisabled\":false,\"method\":\"Reader bar left arrow\"},\"next\":{\"text\":\"Next Chapter (>)\",\"href\":\"\",\"selector\":\"div.reader-bar > button:nth-of-type(4)\",\"score\":84,\"isDisabled\":false,\"method\":\"Reader bar right arrow\"}}"
        """.trimIndent()

        val result = NovelPageInspector.parseInspectionResult(raw)
        assertTrue(result.isNovelChapter)
        assertFalse(result.isLikelyLastChapter)
        assertEquals("I'm A Quadrillionaire", result.novelTitle)
        assertEquals(155, result.chapterNumber)
        assertEquals("Reader bar right arrow", result.nextControl?.detectionMethod)
        assertEquals("Reader bar left arrow", result.previousControl?.detectionMethod)
        assertTrue(result.detectionNotes.any { it.contains("Reader bar right arrow") })
    }

    @Test
    fun duplicateDetection_neverFlagsRootSpaUrlAsDuplicate() {
        assertFalse(
            NovelPageInspector.isDuplicateChapter(
                candidateUrl = "https://csnovels.com/",
                candidateContentHash = "hash_156",
                candidateChapterNumber = 156,
                savedNormalizedUrls = setOf("https://csnovels.com/"),
                savedContentHashes = setOf("hash_155"),
                savedChapterNumbers = setOf(155),
            ),
        )
        assertTrue(
            NovelPageInspector.isDuplicateChapter(
                candidateUrl = "https://csnovels.com/",
                candidateContentHash = "hash_155",
                candidateChapterNumber = 155,
                savedNormalizedUrls = setOf("https://csnovels.com/"),
                savedContentHashes = setOf("hash_155"),
                savedChapterNumbers = setOf(155),
            ),
        )
    }

    @Test
    fun engine_csnovelsSpa_noNextControl_pausesNeverClaimsLastChapter() = runTest {
        val ch155 = chapterPage(
            num = 155,
            novel = "I'm A Quadrillionaire",
            nextUrl = null,
            nextDisabled = false,
            contentHash = "hash_cs_155",
            url = "https://csnovels.com/",
        )
        val host = FakeNovelHost(mutableMapOf(ch155.pageUrl to ch155), ch155.pageUrl).apply {
            forceExistsInArchive = true
        }
        val engine = NovelAutomationEngine(host, this, 0L, 0L, 0L)

        // Reproduce Screenshot 6: Chapter 155 already in archive and Next was NOT detected
        engine.startFresh(ch155, targetLimit = 20)
        advanceUntilIdle()

        val state = engine.session.value
        assertEquals(NovelAutomationState.PAUSED, state.state)
        assertFalse(state.currentOperation.contains("last chapter", ignoreCase = true))
        assertTrue(state.statusMessage.contains("Next", ignoreCase = true))
    }

    @Test
    fun engine_csnovelsSpa_advances155To156ViaReaderBarArrowOnSameRootUrl() = runTest {
        val ch155 = NovelDetectionResult(
            pageUrl = "https://csnovels.com/",
            pageTitle = "I'm A Quadrillionaire - Chapter 155 | CS Novels",
            novelTitle = "I'm A Quadrillionaire",
            chapterTitle = "Chapter 155",
            chapterNumber = 155,
            wordCount = 777,
            paragraphCount = 24,
            contentHash = "hash_cs_155",
            previousControl = NovelNavControl("Previous Chapter (<)", "", "div > button:first-child", 84, false, "Reader bar left arrow"),
            nextControl = NovelNavControl("Next Chapter (>)", "", "div > button:last-child", 84, false, "Reader bar right arrow"),
            confidenceScore = 100,
            isNovelChapter = true,
        )
        val ch156 = ch155.copy(
            pageTitle = "I'm A Quadrillionaire - Chapter 156 | CS Novels",
            chapterTitle = "Chapter 156",
            chapterNumber = 156,
            contentHash = "hash_cs_156",
        )
        val pages = mutableMapOf("https://csnovels.com/" to ch155)
        val host = FakeNovelHost(pages, "https://csnovels.com/").apply {
            onSpaClick = { pages["https://csnovels.com/"] = ch156 }
        }
        val engine = NovelAutomationEngine(host, this, 0L, 0L, 0L)

        engine.startFresh(ch155, targetLimit = 2)
        advanceUntilIdle()

        assertEquals(NovelAutomationState.COMPLETED, engine.session.value.state)
        assertEquals(2, engine.session.value.savedCount)
        assertEquals(1, host.clickCount)
        assertEquals(listOf("Chapter 155", "Chapter 156"), host.savedRecords.map { it.second })
    }

    @Test
    fun inspector_parsesTapCoordinatesAndCoordinateOnlyControlIsUsable() {
        val raw = """
            "{\"url\":\"https://csnovels.com/\",\"pageTitle\":\"I'm A Quadrillionaire - Chapter 155\",\"novelTitle\":\"I'm A Quadrillionaire\",\"chapterTitle\":\"Chapter 155\",\"chapterNumber\":155,\"wordCount\":777,\"paragraphCount\":22,\"contentPreview\":\"After David left Bobby's house, David asked Wayne and Gordon to drive a car to Aunt Sally's house to help them move.\",\"blocked\":false,\"blockReason\":\"\",\"isLikelyLastChapter\":false,\"prev\":{\"text\":\"Previous Chapter (<)\",\"href\":\"\",\"selector\":\"\",\"score\":72,\"isDisabled\":false,\"method\":\"Visual bottom-left icon (<)\",\"tapX\":0.08,\"tapY\":0.94},\"next\":{\"text\":\"Next Chapter (>)\",\"href\":\"\",\"selector\":\"\",\"score\":72,\"isDisabled\":false,\"method\":\"Visual bottom-right icon (>)\",\"tapX\":0.92,\"tapY\":0.94}}"
        """.trimIndent()

        val result = NovelPageInspector.parseInspectionResult(raw)
        val next = result.nextControl
        assertTrue(next != null)
        assertEquals(0.92f, next!!.tapXPercent!!, 0.001f)
        assertEquals(0.94f, next.tapYPercent!!, 0.001f)
        assertTrue(next.hasTapCoordinates)
        assertTrue(next.isUsable)

        val prev = result.previousControl
        assertEquals(0.08f, prev!!.tapXPercent!!, 0.001f)
        assertEquals(0.94f, prev.tapYPercent!!, 0.001f)
    }

    @Test
    fun learnedArrowRule_buildsHighConfidenceUsableControlAndNativeTapScript() {
        val rule = com.example.novel.LearnedArrowRule(
            host = "csnovels.com",
            nextSelector = "",
            tapXPercent = 0.92f,
            tapYPercent = 0.93f,
        )
        val ctrl = rule.toNextControl()
        assertTrue(ctrl.isUsable)
        assertTrue(ctrl.hasTapCoordinates)
        assertEquals(99, ctrl.score)
        assertTrue(ctrl.detectionMethod.contains("csnovels.com"))
        assertEquals(0.92f, ctrl.tapXPercent!!, 0.001f)
        assertEquals(0.93f, ctrl.tapYPercent!!, 0.001f)

        val script = NovelPageInspector.buildClickNextScript(ctrl)
        assertTrue(script.contains("elementFromPoint"))
        assertTrue(script.contains("NEED_NATIVE_TAP"))
        assertTrue(script.contains("0.92"))
        assertTrue(script.contains("0.93"))

        val pickerScript = NovelPageInspector.buildSelectorAtPointScript(0.92f, 0.93f)
        assertTrue(pickerScript.contains("elementFromPoint"))
        assertTrue(pickerScript.contains("0.92"))
        assertTrue(pickerScript.contains("0.93"))
    }

    @Test
    fun novelModeStore_persistsLearnedRuleAndKeepsItAcrossClearSession() = runTest {
        assertEquals("csnovels.com", com.example.novel.NovelModeStore.extractHostKey("https://www.csnovels.com/chapter-155"))
        assertEquals("csnovels.com", com.example.novel.NovelModeStore.extractHostKey("https://m.csnovels.com/"))

        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val store = com.example.novel.NovelModeStore(context)

        store.saveSession(
            NovelAutomationSession(
                isActive = true,
                state = NovelAutomationState.PAUSED,
                novelTitle = "I'm A Quadrillionaire",
                targetLimit = 20,
                savedCount = 1,
            ),
        )
        store.saveLearnedRule(
            com.example.novel.LearnedArrowRule(
                host = "https://www.csnovels.com/",
                nextSelector = "div.bottom-bar > button:nth-of-type(4)",
                tapXPercent = 0.91f,
                tapYPercent = 0.94f,
            ),
        )

        val loadedBeforeClear = store.getLearnedRuleForUrl("https://csnovels.com/any-chapter")
        assertTrue(loadedBeforeClear != null)
        assertEquals("csnovels.com", loadedBeforeClear!!.host)
        assertEquals("div.bottom-bar > button:nth-of-type(4)", loadedBeforeClear.nextSelector)
        assertEquals(0.91f, loadedBeforeClear.tapXPercent, 0.001f)
        assertEquals(0.94f, loadedBeforeClear.tapYPercent, 0.001f)

        // Clearing an automation session must NOT erase the user's learned site icon position
        store.clearSession()
        val keptAfterClear = store.getLearnedRuleForUrl("https://csnovels.com/")
        assertTrue(keptAfterClear != null)
        assertEquals(0.91f, keptAfterClear!!.tapXPercent, 0.001f)

        // Explicit remove clears only that host
        store.removeLearnedRuleForUrl("https://www.csnovels.com/")
        assertNull(store.getLearnedRuleForUrl("https://csnovels.com/"))
    }

    @Test
    fun inspector_parsesAllFourCsNovelsControlsAndGuardsSettingsAndList() {
        val raw = """
            "{\"url\":\"https://csnovels.com/chapter/im-a-quadrillionaire/2\",\"pageTitle\":\"I'm A Quadrillionaire Chapter 2 | CSNovels\",\"novelTitle\":\"\",\"chapterTitle\":\"I'm A Quadrillionaire – Chapter 2\",\"chapterNumber\":2,\"wordCount\":1386,\"paragraphCount\":42,\"contentPreview\":\"After David left River City he saw the hotel lobby and realized the whole world had changed.\",\"blocked\":false,\"blockReason\":\"\",\"isLikelyLastChapter\":false,\"readerBarSource\":\"4-control reader bar\",\"chapterListPrevUrl\":\"https://csnovels.com/chapter/im-a-quadrillionaire/1\",\"chapterListNextUrl\":\"https://csnovels.com/chapter/im-a-quadrillionaire/3\",\"prev\":{\"text\":\"Previous Chapter\",\"href\":\"https://csnovels.com/chapter/im-a-quadrillionaire/1\",\"selector\":\"#prvious-chap-button\",\"score\":98,\"isDisabled\":false,\"method\":\"Reader Previous button (previousCh)\",\"role\":\"prev\",\"jsHandler\":\"previousCh\"},\"settings\":{\"text\":\"Settings (gear)\",\"href\":\"\",\"selector\":\".popup-setting-btn\",\"score\":90,\"isDisabled\":false,\"method\":\"Reader bar gear icon\",\"role\":\"settings\",\"jsHandler\":\"\"},\"chapterList\":{\"text\":\"Chapter List (menu)\",\"href\":\"\",\"selector\":\".popup-table-btn\",\"score\":90,\"isDisabled\":false,\"method\":\"Reader bar chapter list icon\",\"role\":\"chapter_list\",\"jsHandler\":\"\"},\"next\":{\"text\":\"Next Chapter\",\"href\":\"https://csnovels.com/chapter/im-a-quadrillionaire/3\",\"selector\":\"#next-chap-button\",\"score\":98,\"isDisabled\":false,\"method\":\"Reader Next button (readNextChapter)\",\"role\":\"next\",\"jsHandler\":\"readNextChapter\"}}"
        """.trimIndent()

        val result = NovelPageInspector.parseInspectionResult(raw)
        assertTrue(result.isNovelChapter)
        assertEquals("I'm A Quadrillionaire", result.displayNovelTitle)
        assertEquals(2, result.chapterNumber)
        assertEquals("4-control reader bar", result.readerBarSource)
        assertEquals("previousCh", result.previousControl?.jsHandler)
        assertEquals("prev", result.previousControl?.role)
        assertEquals("settings", result.settingsControl?.role)
        assertEquals("chapter_list", result.chapterListControl?.role)
        assertEquals("readNextChapter", result.nextControl?.jsHandler)
        assertEquals("next", result.nextControl?.role)
        assertEquals("https://csnovels.com/chapter/im-a-quadrillionaire/3", result.chapterListNextUrl)

        val clickScript = NovelPageInspector.buildClickNextScript(result.nextControl!!)
        assertTrue(clickScript.contains("readNextChapter"))
        assertTrue(clickScript.contains("popup-setting-btn|popup-table-btn"))
        assertTrue(clickScript.contains("next-chap-button"))
    }

    @Test
    fun engine_csnovelsTwoChapterTest_savesCh2ThenCh3WithExplicitStates() = runTest {
        val ch2 = chapterPage(
            num = 2,
            novel = "I'm A Quadrillionaire",
            nextUrl = "https://csnovels.com/chapter/im-a-quadrillionaire/3",
            contentHash = "hash_cs_ch2",
            url = "https://csnovels.com/chapter/im-a-quadrillionaire/2",
        )
        val ch3 = chapterPage(
            num = 3,
            novel = "I'm A Quadrillionaire",
            nextUrl = "https://csnovels.com/chapter/im-a-quadrillionaire/4",
            contentHash = "hash_cs_ch3",
            url = "https://csnovels.com/chapter/im-a-quadrillionaire/3",
        )
        val host = FakeNovelHost(
            mutableMapOf(ch2.pageUrl to ch2, ch3.pageUrl to ch3),
            ch2.pageUrl,
        )
        val observedOperations = mutableListOf<String>()
        val engine = NovelAutomationEngine(
            host = host,
            scope = this,
            retryDelayMs = 0L,
            pageSettleDelayMs = 0L,
            politenessDelayMs = 0L,
            verifyPollAttempts = 3,
            verifyPollDelayMs = 0L,
        )
        val collectorJob = backgroundScope.launch(kotlinx.coroutines.Dispatchers.Unconfined) {
            engine.session.collect { observedOperations.add(it.currentOperation) }
        }

        engine.startFresh(ch2, targetLimit = 2)
        advanceUntilIdle()
        collectorJob.cancel()

        assertEquals(NovelAutomationState.COMPLETED, engine.session.value.state)
        assertEquals(2, engine.session.value.savedCount)
        assertEquals(1, host.clickCount)
        assertEquals(listOf(ch2.pageUrl, ch3.pageUrl), host.savedRecords.map { it.third })
        assertTrue(observedOperations.any { it.contains("Capturing chapter", ignoreCase = true) })
        assertTrue(observedOperations.any { it.contains("Saving chapter", ignoreCase = true) })
        assertTrue(observedOperations.any { it.contains("Verifying", ignoreCase = true) })
        assertTrue(observedOperations.any { it.contains("Opening next chapter", ignoreCase = true) })
        assertEquals("Completed", engine.session.value.currentOperation)
    }

    @Test
    fun engine_pollsUntilDelayedChapter3RendersAfterNextClick() = runTest {
        val ch2 = chapterPage(
            num = 2,
            novel = "I'm A Quadrillionaire",
            nextUrl = "https://csnovels.com/chapter/im-a-quadrillionaire/3",
            contentHash = "hash_cs_ch2",
            url = "https://csnovels.com/chapter/im-a-quadrillionaire/2",
        )
        val ch3 = chapterPage(
            num = 3,
            novel = "I'm A Quadrillionaire",
            nextUrl = "https://csnovels.com/chapter/im-a-quadrillionaire/4",
            contentHash = "hash_cs_ch3",
            url = "https://csnovels.com/chapter/im-a-quadrillionaire/3",
        )
        var polls = 0
        val host = object : NovelAutomationHost {
            var saved = mutableListOf<String>()
            var onCh3 = false
            override fun isNetworkAvailable() = true
            override suspend fun inspectCurrentPage(): NovelDetectionResult {
                if (!onCh3) return ch2
                polls++
                // First two polls return stale/loading Chapter 2; third poll returns rendered Chapter 3
                return if (polls < 3) ch2.copy(wordCount = 20) else ch3
            }
            override suspend fun saveAndVerifyChapter(novelTitle: String, chapterTitle: String, url: String): ArchiveSaveOutcome {
                saved.add(url)
                return ArchiveSaveOutcome.Success("cs_${saved.size}.html", 4096L, true)
            }
            override suspend fun existsInArchive(novelTitle: String, chapterTitle: String, chapterNumber: Int?, url: String, contentHash: String) = false
            override suspend fun clickNextControl(control: NovelNavControl): NextControlOutcome {
                onCh3 = true
                return NextControlOutcome.Navigated
            }
            override suspend fun waitForPageLoad(previousUrl: String, timeoutMs: Long): PageLoadOutcome =
                PageLoadOutcome.Failed("AJAX transition")
            override suspend fun persistSession(session: NovelAutomationSession) = Unit
            override fun onForegroundStatusChanged(session: NovelAutomationSession) = Unit
            override fun onForegroundStopped() = Unit
        }

        val engine = NovelAutomationEngine(
            host = host,
            scope = this,
            retryDelayMs = 0L,
            pageSettleDelayMs = 0L,
            politenessDelayMs = 0L,
            verifyPollAttempts = 5,
            verifyPollDelayMs = 0L,
        )
        engine.startFresh(ch2, targetLimit = 2)
        advanceUntilIdle()

        assertEquals(NovelAutomationState.COMPLETED, engine.session.value.state)
        assertEquals(2, engine.session.value.savedCount)
        assertEquals(3, polls)
        assertEquals(listOf(ch2.pageUrl, ch3.pageUrl), host.saved)
    }

    @Test
    fun engine_resumesFromSavedChapter2UsingChapterListFallbackWithoutRepeatingOrSkipping() = runTest {
        val ch2NoNextIcon = NovelDetectionResult(
            pageUrl = "https://csnovels.com/chapter/im-a-quadrillionaire/2",
            pageTitle = "I'm A Quadrillionaire - Chapter 2 | CSNovels",
            novelTitle = "I'm A Quadrillionaire",
            chapterTitle = "Chapter 2",
            chapterNumber = 2,
            wordCount = 900,
            paragraphCount = 24,
            contentHash = "hash_cs_ch2",
            nextControl = null,
            chapterListNextUrl = "https://csnovels.com/chapter/im-a-quadrillionaire/3",
            confidenceScore = 80,
            isNovelChapter = true,
        )
        val ch3 = chapterPage(
            num = 3,
            novel = "I'm A Quadrillionaire",
            nextUrl = "https://csnovels.com/chapter/im-a-quadrillionaire/4",
            contentHash = "hash_cs_ch3",
            url = "https://csnovels.com/chapter/im-a-quadrillionaire/3",
        )
        val host = FakeNovelHost(
            mutableMapOf(ch2NoNextIcon.pageUrl to ch2NoNextIcon, ch3.pageUrl to ch3),
            ch2NoNextIcon.pageUrl,
        )
        val engine = NovelAutomationEngine(
            host = host,
            scope = this,
            retryDelayMs = 0L,
            pageSettleDelayMs = 0L,
            politenessDelayMs = 0L,
            verifyPollAttempts = 3,
            verifyPollDelayMs = 0L,
        )

        // Start from a persisted paused session where Chapter 2 (1/2) is already saved
        host.existingArchiveUrls.add(NovelPageInspector.normalizeChapterUrl(ch2NoNextIcon.pageUrl))
        engine.restorePersistedSession(
            NovelAutomationSession(
                isActive = true,
                state = NovelAutomationState.PAUSED,
                novelTitle = "I'm A Quadrillionaire",
                currentChapterTitle = "Chapter 2",
                currentChapterNumber = 2,
                currentUrl = ch2NoNextIcon.pageUrl,
                targetLimit = 2,
                savedCount = 1,
                savedUrls = setOf(NovelPageInspector.normalizeChapterUrl(ch2NoNextIcon.pageUrl)),
                savedContentHashes = setOf(ch2NoNextIcon.contentHash),
                savedChapterNumbers = setOf(2),
            ),
        )

        engine.resume()
        advanceUntilIdle()

        assertEquals(NovelAutomationState.COMPLETED, engine.session.value.state)
        assertEquals(2, engine.session.value.savedCount)
        assertEquals(1, host.clickCount)
        assertEquals(listOf(ch3.pageUrl), host.savedRecords.map { it.third })
    }
}
