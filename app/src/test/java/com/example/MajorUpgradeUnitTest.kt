package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.LibrarySortMode
import com.example.data.NetworkPerformanceMode
import com.example.data.NovelIdentity
import com.example.data.ReaderPreferencesRepository
import com.example.data.ReaderScrollMode
import com.example.data.SavedPageEntity
import com.example.data.SearchSuggestionsService
import com.example.data.SitePermissionDecision
import com.example.data.SitePermissionEntry
import com.example.data.SitePermissionType
import com.example.data.SitePermissionsStore
import com.example.data.TabSessionStore
import com.example.data.network.NetworkStatusEvaluator
import com.example.data.network.WebViewCachePolicy
import com.example.music.MusicRecognitionResult
import com.example.music.MusicRecognitionService
import com.example.novel.ArchiveSaveOutcome
import com.example.novel.FailedChapterRecord
import com.example.novel.NextControlOutcome
import com.example.novel.NovelAutomationEngine
import com.example.novel.NovelAutomationHost
import com.example.novel.NovelAutomationSession
import com.example.novel.NovelAutomationState
import com.example.novel.NovelDetectionResult
import com.example.novel.NovelDownloadHistoryEntry
import com.example.novel.NovelModeStore
import com.example.novel.NovelNavControl
import com.example.novel.NovelPageInspector
import com.example.novel.PageLoadOutcome
import com.example.security.SafeBrowsingResult
import com.example.security.SafeBrowsingService
import com.example.ui.BrowserTab
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30]) // Android 11 verification
class MajorUpgradeUnitTest {

    // --- VPN Compatibility & Network Performance Modes ---

    @Test
    fun networkStatusEvaluator_acceptsVpnEvenWhenValidatedFlagsFalse() {
        val vpnUnvalidated = NetworkStatusEvaluator.evaluate(
            hasInternet = true,
            isValidated = false,
            isVpn = true,
            isWifi = true,
            isCellular = false,
            isMetered = false,
            downstreamKbps = 0, // Common unknown bandwidth on free VPN tunnels
        )
        assertTrue(vpnUnvalidated.isOnline)
        assertTrue(vpnUnvalidated.isVpnActive)
        assertFalse(vpnUnvalidated.isSlowConnection)
        assertEquals("Wi-Fi · VPN", vpnUnvalidated.transportLabel)

        val vpnCellular = NetworkStatusEvaluator.evaluate(
            hasInternet = true,
            isValidated = false,
            isVpn = true,
            isWifi = false,
            isCellular = true,
            isMetered = true,
            downstreamKbps = 12_000,
        )
        assertTrue(vpnCellular.isOnline)
        assertEquals("Mobile · VPN", vpnCellular.transportLabel)

        val nonVpnUnvalidated = NetworkStatusEvaluator.evaluate(
            hasInternet = true,
            isValidated = false,
            isVpn = false,
            isWifi = true,
            isCellular = false,
            isMetered = false,
            downstreamKbps = 5_000,
        )
        assertFalse(nonVpnUnvalidated.isOnline)
        assertEquals("Offline", nonVpnUnvalidated.transportLabel)
    }

    @Test
    fun networkStatus_appliesDataSaverAutomaticBalancedAndFastPolicies() {
        val slowMobile = NetworkStatusEvaluator.evaluate(
            hasInternet = true,
            isValidated = true,
            isVpn = false,
            isWifi = false,
            isCellular = true,
            isMetered = true,
            downstreamKbps = 1_200,
        )
        assertTrue(slowMobile.isSlowConnection)
        assertEquals("Mobile (Slow)", slowMobile.transportLabel)

        // AUTOMATIC slows down images & online suggestions on weak 3G
        assertFalse(slowMobile.shouldLoadImages(NetworkPerformanceMode.AUTOMATIC, userAutoLoadImages = true))
        assertFalse(slowMobile.shouldFetchOnlineSuggestions(NetworkPerformanceMode.AUTOMATIC))
        assertEquals(WebViewCachePolicy.CACHE_ELSE_NETWORK, slowMobile.preferredWebViewCachePolicy(NetworkPerformanceMode.AUTOMATIC))

        // DATA_SAVER suppresses images & online suggestions even on Wi-Fi
        val fastWifi = NetworkStatusEvaluator.evaluate(
            hasInternet = true,
            isValidated = true,
            isVpn = false,
            isWifi = true,
            isCellular = false,
            isMetered = false,
            downstreamKbps = 45_000,
        )
        assertFalse(fastWifi.shouldLoadImages(NetworkPerformanceMode.DATA_SAVER, userAutoLoadImages = true))
        assertFalse(fastWifi.shouldFetchOnlineSuggestions(NetworkPerformanceMode.DATA_SAVER))
        assertEquals(WebViewCachePolicy.CACHE_ELSE_NETWORK, fastWifi.preferredWebViewCachePolicy(NetworkPerformanceMode.DATA_SAVER))

        // BALANCED / FAST keep images and suggestions active on slow connections
        assertTrue(slowMobile.shouldLoadImages(NetworkPerformanceMode.BALANCED, userAutoLoadImages = true))
        assertTrue(slowMobile.shouldLoadImages(NetworkPerformanceMode.FAST_BROWSING, userAutoLoadImages = true))
        assertTrue(slowMobile.shouldFetchOnlineSuggestions(NetworkPerformanceMode.FAST_BROWSING))
        assertEquals(WebViewCachePolicy.DEFAULT, fastWifi.preferredWebViewCachePolicy(NetworkPerformanceMode.BALANCED))

        // Respects user master image toggle
        assertFalse(fastWifi.shouldLoadImages(NetworkPerformanceMode.FAST_BROWSING, userAutoLoadImages = false))
    }

    // --- Search Suggestions Parsing ---

    @Test
    fun searchSuggestions_parsesOpenSearchJsonAndHandlesMalformedInput() {
        val sample = """["novel",["novel reader","novel updates","novel ai"]]"""
        assertEquals(
            listOf("novel reader", "novel updates", "novel ai"),
            SearchSuggestionsService.parseOpenSearchSuggestions(sample),
        )
        assertTrue(SearchSuggestionsService.parseOpenSearchSuggestions("").isEmpty())
        assertTrue(SearchSuggestionsService.parseOpenSearchSuggestions("not-json").isEmpty())
        assertTrue(SearchSuggestionsService.parseOpenSearchSuggestions("""["only-one"]""").isEmpty())
    }

    // --- Safe Browsing ---

    @Test
    fun safeBrowsing_stripsQueryAndFragment_andAvoidsFalsePositives() {
        assertEquals(
            "https://example.com/login",
            SafeBrowsingService.stripSensitiveQueryAndFragment("https://example.com/login?token=secret#section"),
        )
        assertEquals(
            "https://example.com:8443/",
            SafeBrowsingService.stripSensitiveQueryAndFragment("https://example.com:8443?foo=bar"),
        )
        // Ordinary sites must NEVER be flagged
        assertNull(SafeBrowsingService.detectSuspiciousUrlTrick("https://csnovels.com/chapter/im-a-quadrillionaire/41"))
        assertNull(SafeBrowsingService.detectSuspiciousUrlTrick("https://www.google.com/search?q=login"))
        assertNull(SafeBrowsingService.detectSuspiciousUrlTrick("https://en.wikipedia.org/wiki/Security"))

        // High-confidence decoy authority trick IS flagged
        val decoy = SafeBrowsingService.detectSuspiciousUrlTrick("https://trusted-bank.com@evil-host.example/login")
        assertNotNull(decoy)
        assertTrue(decoy!!.threatCategory.contains("Phishing", ignoreCase = true))

        // Punycode + sensitive login keyword IS flagged
        val punycodeLogin = SafeBrowsingService.detectSuspiciousUrlTrick("https://xn--pypal-4ve.com/signin")
        assertNotNull(punycodeLogin)
    }

    @Test
    fun safeBrowsing_parsesDirectGoogleV4AndWorkerFormats_andSkipsIncognitoCloud() = runBlocking {
        val empty = SafeBrowsingService.parseSafeBrowsingResponse("{}", "https://example.com/")
        assertEquals(SafeBrowsingResult.NoThreatFound, empty)

        val googleMatch = """
            {"matches":[{"threatType":"SOCIAL_ENGINEERING","platformType":"ANY_PLATFORM","threat":{"url":"https://bad.example/"}}]}
        """.trimIndent()
        val parsedGoogle = SafeBrowsingService.parseSafeBrowsingResponse(googleMatch, "https://bad.example/")
        assertTrue(parsedGoogle is SafeBrowsingResult.Threat)
        assertEquals("Phishing / Deceptive Site", (parsedGoogle as SafeBrowsingResult.Threat).threatCategory)

        val workerMatch = """{"threat":true,"threatType":"MALWARE","reason":"Harmful downloads detected."}"""
        val parsedWorker = SafeBrowsingService.parseSafeBrowsingResponse(workerMatch, "https://malware.example/")
        assertTrue(parsedWorker is SafeBrowsingResult.Threat)
        assertEquals("Malware", (parsedWorker as SafeBrowsingResult.Threat).threatCategory)

        val workerClean = """{"threat":false}"""
        assertEquals(
            SafeBrowsingResult.NoThreatFound,
            SafeBrowsingService.parseSafeBrowsingResponse(workerClean, "https://clean.example/"),
        )

        val service = SafeBrowsingService(
            apiKeyProvider = { "fake-key-unused-in-incognito" },
            backendUrlProvider = { "" },
        )
        val incognitoRes = service.checkUrl(
            rawUrl = "https://ordinary.example/page",
            enabled = true,
            isIncognito = true,
            isOnline = true,
        )
        assertTrue(incognitoRes is SafeBrowsingResult.Unverified)

        service.allowHostTemporarily("https://trusted-bank.com@evil-host.example/login")
        assertTrue(service.isHostTemporarilyAllowed("https://evil-host.example/other"))
    }

    // --- Music Discovery ---

    @Test
    fun musicRecognition_reportsUnconfiguredHonestlyWithoutFakeMatches() = runBlocking {
        val service = MusicRecognitionService(
            apiKeyProvider = { "" },
            backendUrlProvider = { "" },
        )
        assertFalse(service.isConfigured())
        val tmp = File.createTempFile("music_test", ".m4a").apply { writeBytes(ByteArray(2048)) }
        try {
            val result = service.recognizeAudioFile(tmp)
            assertTrue(result is MusicRecognitionResult.ProviderNotConfigured)
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun musicRecognition_parsesAudDMatchNoMatchAndError() {
        val matchJson = """
            {
              "status": "success",
              "result": {
                "artist": "Burna Boy",
                "title": "Last Last",
                "album": "Love, Damini",
                "release_date": "2022-05-13",
                "spotify": {
                  "external_urls": { "spotify": "https://open.spotify.com/track/abc123" },
                  "album": { "images": [{ "url": "https://i.scdn.co/image/cover.jpg" }] }
                },
                "apple_music": {
                  "url": "https://music.apple.com/track/123"
                }
              }
            }
        """.trimIndent()
        val match = MusicRecognitionService.parseAudDResponse(matchJson)
        assertTrue(match is MusicRecognitionResult.Match)
        val track = (match as MusicRecognitionResult.Match).track
        assertEquals("Last Last", track.title)
        assertEquals("Burna Boy", track.artist)
        assertEquals("https://open.spotify.com/track/abc123", track.spotifyUrl)
        assertEquals("https://i.scdn.co/image/cover.jpg", track.artworkUrl)
        assertTrue(track.youtubeUrl.contains("youtube.com/results"))
        assertTrue(track.audiomackUrl.contains("audiomack.com/search"))

        val noMatch = MusicRecognitionService.parseAudDResponse("""{"status":"success","result":null}""")
        assertEquals(MusicRecognitionResult.NoMatch, noMatch)

        val err = MusicRecognitionService.parseAudDResponse(
            """{"status":"error","error":{"error_message":"Invalid api_token"}}""",
        )
        assertTrue(err is MusicRecognitionResult.Error)
        assertEquals("Invalid api_token", (err as MusicRecognitionResult.Error).message)
    }

    // --- Site Permissions & Tab Session Encoding ---

    @Test
    fun sitePermissions_normalizeOriginAndRoundTripEncodeDecode() {
        assertEquals("csnovels.com", SitePermissionsStore.normalizeOrigin("https://www.CSNovels.com/chapter/1"))
        val original = listOf(
            SitePermissionEntry("example.com", SitePermissionType.CAMERA, SitePermissionDecision.ALLOW, 100L),
            SitePermissionEntry("meet.example", SitePermissionType.MICROPHONE, SitePermissionDecision.DENY, 200L),
        )
        val encoded = SitePermissionsStore.encodeEntries(original)
        val decoded = SitePermissionsStore.decodeEntries(encoded)
        assertEquals(2, decoded.size)
        assertEquals("example.com", decoded[0].origin)
        assertEquals(SitePermissionType.CAMERA, decoded[0].type)
        assertEquals(SitePermissionDecision.ALLOW, decoded[0].decision)
        assertEquals(SitePermissionDecision.DENY, decoded[1].decision)
    }

    @Test
    fun tabSession_excludesIncognitoAndRestoresActiveTab() {
        val tabs = listOf(
            BrowserTab(id = "t1", title = "Home", url = "", showHome = true),
            BrowserTab(id = "t2", title = "CSNovels", url = "https://csnovels.com/", showHome = false),
            BrowserTab(id = "t3", title = "Private", url = "https://secret.example/", showHome = false, isIncognito = true),
        )
        val json = TabSessionStore.encodeSession(tabs, activeTabId = "t2")
        val restored = TabSessionStore.decodeSession(json)
        assertNotNull(restored)
        assertEquals(listOf("t1", "t2"), restored!!.tabs.map { it.id })
        assertEquals("t2", restored.activeTabId)
        assertFalse(restored.tabs.any { it.isIncognito })
    }

    // --- Library Sort Progress ---

    @Test
    fun librarySort_ordersDecimalAndZeroPaddedNumbersAndLetteringCorrectly() {
        val c10 = SavedPageEntity(id = 1, title = "Saga - Chapter 10", originalUrl = "https://a/10", archiveFileName = "10.html", fileSizeBytes = 100, savedAtMillis = 100L)
        val c01 = SavedPageEntity(id = 2, title = "Saga - Chapter 01", originalUrl = "https://a/1", archiveFileName = "1.html", fileSizeBytes = 100, savedAtMillis = 200L)
        val c15 = SavedPageEntity(id = 3, title = "Saga - Chapter 1.5", originalUrl = "https://a/1-5", archiveFileName = "15.html", fileSizeBytes = 100, savedAtMillis = 300L)
        val c2 = SavedPageEntity(id = 4, title = "Saga - Chapter 2", originalUrl = "https://a/2", archiveFileName = "2.html", fileSizeBytes = 100, savedAtMillis = 400L)

        assertEquals(
            listOf(c01.id, c15.id, c2.id, c10.id),
            NovelIdentity.sortSavedPages(listOf(c10, c2, c15, c01), LibrarySortMode.NUMBERING_ASC).map { it.id },
        )
        assertEquals(
            listOf(c10.id, c2.id, c15.id, c01.id),
            NovelIdentity.sortSavedPages(listOf(c10, c2, c15, c01), LibrarySortMode.NUMBERING_DESC).map { it.id },
        )

        val alphaA = SavedPageEntity(id = 10, title = "Alpha Story", originalUrl = "https://a/a", archiveFileName = "a.html", fileSizeBytes = 100, savedAtMillis = 100L)
        val betaB = SavedPageEntity(id = 11, title = "Beta Story", originalUrl = "https://a/b", archiveFileName = "b.html", fileSizeBytes = 100, savedAtMillis = 200L)
        assertEquals(
            listOf(alphaA.id, betaB.id),
            NovelIdentity.sortSavedPages(listOf(betaB, alphaA), LibrarySortMode.LETTERING).map { it.id },
        )
    }

    // --- Novel Downloader: 155+ Chapters, Manual Pause vs Network Auto-Resume, Speed & ETA ---

    private class LargeRunFakeHost(private val totalChapters: Int) : NovelAutomationHost {
        var online: Boolean = true
        var currentChapter: Int = 1
        val savedChapters = mutableSetOf<Int>()
        val historyEntries = mutableListOf<NovelDownloadHistoryEntry>()

        override fun isNetworkAvailable(): Boolean = online

        override suspend fun inspectCurrentPage(): NovelDetectionResult {
            val num = currentChapter
            val hasNext = num < totalChapters
            return NovelDetectionResult(
                pageUrl = "https://novels.example/epic/chapter-$num",
                pageTitle = "Epic Saga - Chapter $num",
                novelTitle = "Epic Saga",
                chapterTitle = "Chapter $num",
                chapterNumber = num,
                wordCount = 1_200,
                paragraphCount = 24,
                contentHash = "epic_hash_$num",
                nextControl = if (hasNext) {
                    NovelNavControl("Next", "https://novels.example/epic/chapter-${num + 1}", "#next", 95, false)
                } else null,
                isLikelyLastChapter = !hasNext,
                confidenceScore = 100,
                isNovelChapter = true,
            )
        }

        override suspend fun saveAndVerifyChapter(
            novelTitle: String,
            chapterTitle: String,
            url: String,
        ): ArchiveSaveOutcome {
            val num = url.substringAfterLast("chapter-").toInt()
            savedChapters.add(num)
            return ArchiveSaveOutcome.Success("epic_$num.html", 8_192L, true)
        }

        override suspend fun existsInArchive(
            novelTitle: String,
            chapterTitle: String,
            chapterNumber: Int?,
            url: String,
            contentHash: String,
        ): Boolean = chapterNumber != null && chapterNumber in savedChapters

        override suspend fun clickNextControl(control: NovelNavControl): NextControlOutcome {
            if (!online) return NextControlOutcome.Unavailable("No internet")
            currentChapter = control.href.substringAfterLast("chapter-").toInt()
            return NextControlOutcome.Navigated
        }

        override suspend fun waitForPageLoad(previousUrl: String, timeoutMs: Long): PageLoadOutcome =
            PageLoadOutcome.Loaded("https://novels.example/epic/chapter-$currentChapter")

        override suspend fun persistSession(session: NovelAutomationSession) = Unit
        override fun onForegroundStatusChanged(session: NovelAutomationSession) = Unit
        override fun onForegroundStopped() = Unit
        override fun onSessionFinished(session: NovelAutomationSession) {
            historyEntries.add(
                NovelDownloadHistoryEntry(
                    novelTitle = session.novelTitle,
                    savedCount = session.savedCount,
                    targetLimit = session.targetLimit,
                    failedCount = session.failedChapters.size,
                    finalState = session.state,
                    finishedAtMillis = session.updatedAtMillis,
                ),
            )
        }
    }

    @Test
    fun novelEngine_completes155SequentialChaptersWithoutDuplicatesAndRecordsHistory() = runTest {
        val host = LargeRunFakeHost(totalChapters = 155)
        val engine = NovelAutomationEngine(
            host = host,
            scope = this,
            retryDelayMs = 0L,
            pageSettleDelayMs = 0L,
            politenessDelayMs = 0L,
        )
        val startPage = host.inspectCurrentPage()
        engine.startFresh(startPage, targetLimit = 155)
        advanceUntilIdle()

        val state = engine.session.value
        assertEquals(NovelAutomationState.COMPLETED, state.state)
        assertEquals(155, state.savedCount)
        assertEquals(0, state.remainingCount)
        assertEquals(155, host.savedChapters.size)
        assertEquals(1, host.historyEntries.size)
        assertEquals(NovelAutomationState.COMPLETED, host.historyEntries.first().finalState)
    }

    @Test
    fun novelEngine_manualPauseStaysPausedOnReconnect_whileNetworkPauseAutoResumes() = runTest {
        val host = LargeRunFakeHost(totalChapters = 5)
        val engine = NovelAutomationEngine(
            host = host,
            scope = this,
            retryDelayMs = 0L,
            pageSettleDelayMs = 0L,
            politenessDelayMs = 0L,
        )

        // Manual pause must NOT auto-resume when network returns
        engine.restorePersistedSession(
            NovelAutomationSession(
                isActive = true,
                state = NovelAutomationState.PAUSED,
                novelTitle = "Epic Saga",
                targetLimit = 5,
                savedCount = 1,
                pausedForNetwork = false,
            ),
        )
        engine.onNetworkRestored()
        advanceUntilIdle()
        assertEquals(NovelAutomationState.PAUSED, engine.session.value.state)

        // Network pause (pausedForNetwork = true) MUST auto-resume when network returns
        host.savedChapters.add(1)
        host.currentChapter = 2
        engine.restorePersistedSession(
            NovelAutomationSession(
                isActive = true,
                state = NovelAutomationState.PAUSED,
                novelTitle = "Epic Saga",
                currentUrl = "https://novels.example/epic/chapter-2",
                targetLimit = 5,
                savedCount = 1,
                savedUrls = setOf(NovelPageInspector.normalizeChapterUrl("https://novels.example/epic/chapter-1")),
                savedChapterNumbers = setOf(1),
                pausedForNetwork = true,
            ),
        )
        engine.onNetworkRestored()
        advanceUntilIdle()
        assertEquals(NovelAutomationState.COMPLETED, engine.session.value.state)
        assertEquals(5, engine.session.value.savedCount)
        assertFalse(engine.session.value.pausedForNetwork)
    }

    @Test
    fun novelSession_computesSpeedRemainingAndEtaFormatting() {
        val start = 1_000_000L
        val now = start + 60_000L // 1 minute elapsed
        val session = NovelAutomationSession(
            targetLimit = 100,
            savedCount = 20,
            startedAtMillis = start,
        )
        assertEquals(80, session.remainingCount)
        assertEquals(20.0, session.chaptersPerMinute(now), 0.1)
        assertEquals(240L, session.estimatedRemainingSeconds(now))
        assertEquals("4m 0s", NovelAutomationSession.formatEta(240L))
        assertEquals("1h 5m", NovelAutomationSession.formatEta(3_900L))
        assertEquals("42s", NovelAutomationSession.formatEta(42L))
        assertEquals("—", NovelAutomationSession.formatEta(null))
    }

    // --- Persistence Round-Trip for New Preferences & Novel Mode Store ---

    @Test
    fun readerPreferences_persistsNewUpgradeSettings() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = ReaderPreferencesRepository(context)
        repo.setNetworkMode(NetworkPerformanceMode.DATA_SAVER)
        repo.setReaderScrollMode(ReaderScrollMode.HORIZONTAL)
        repo.setWebDarkMode(true)
        repo.setSafeBrowsingEnabled(false)
        repo.setSearchSuggestionsEnabled(false)
        repo.setRestoreTabsOnStart(false)
        repo.setLiveReaderModeEnabled(true)

        val prefs = repo.preferences.first()
        assertEquals(NetworkPerformanceMode.DATA_SAVER, prefs.networkMode)
        assertEquals(ReaderScrollMode.HORIZONTAL, prefs.readerScrollMode)
        assertTrue(prefs.webDarkMode)
        assertFalse(prefs.safeBrowsingEnabled)
        assertFalse(prefs.searchSuggestionsEnabled)
        assertFalse(prefs.restoreTabsOnStart)
        assertTrue(prefs.liveReaderModeEnabled)
    }

    @Test
    fun novelModeStore_persistsPausedForNetworkFailedChaptersAndHistory() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = NovelModeStore(context)
        val failed = listOf(
            FailedChapterRecord("Chapter 12", 12, "https://novels.example/12", "Timeout", 1234L),
        )
        store.saveSession(
            NovelAutomationSession(
                isActive = true,
                state = NovelAutomationState.PAUSED,
                novelTitle = "Epic Saga",
                targetLimit = 50,
                savedCount = 11,
                pausedForNetwork = true,
                startedAtMillis = 999L,
                failedChapters = failed,
            ),
        )
        val finishedSession = NovelAutomationSession(
            isActive = false,
            state = NovelAutomationState.COMPLETED,
            novelTitle = "Epic Saga",
            targetLimit = 50,
            savedCount = 50,
            pausedForNetwork = false,
            startedAtMillis = 999L,
            failedChapters = emptyList(),
        )
        store.recordHistoryEntry(finishedSession)

        val loadedSession = store.loadSession()
        assertNotNull(loadedSession)
        assertTrue(loadedSession.pausedForNetwork)
        assertEquals(999L, loadedSession.startedAtMillis)
        assertEquals(1, loadedSession.failedChapters.size)
        assertEquals("Chapter 12", loadedSession.failedChapters.first().chapterTitle)

        val history = store.historyFlow.first()
        assertTrue(history.any { it.novelTitle == "Epic Saga" && it.savedCount == 50 })
    }
}
