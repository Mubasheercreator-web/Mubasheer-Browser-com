package com.example

import com.example.data.AdTrackerBlocker
import com.example.data.ReaderAnnotationsStore
import com.example.data.ReaderNote
import com.example.music.MelodyPitchAnalyzer
import com.example.music.MetadataSearchService
import com.example.novel.FailedChapterRecord
import com.example.novel.NovelQueueItem
import com.example.novel.NovelQueueStatus
import com.example.novel.NovelQueueStore
import com.example.novel.UniversalHtmlChapterParser
import com.example.utils.AppShareHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.PI
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class V7UpgradeTests {

    @Test
    fun htmlParser_detectsRelNextDecimalChapterAndBuildsStandaloneHtml() {
        val longBody = (1..12).joinToString("\n") { i ->
            "<p>Paragraph $i tells the story of our hero walking quietly across the sunlit valley toward the river city harbor with determination.</p>"
        }
        val html = """
            <!DOCTYPE html>
            <html>
              <head>
                <title>Starlight Journey - Chapter 1.5 | ReaderHub</title>
                <meta property="og:site_name" content="ReaderHub" />
                <link rel="next" href="/novel/starlight/chapter-2" />
              </head>
              <body>
                <h1>Chapter 1.5: River Crossing</h1>
                <article>$longBody</article>
                <a href="/novel/starlight/chapter-1">Previous Chapter</a>
                <a href="/novel/starlight/chapter-2" class="btn-next">Next &gt;</a>
              </body>
            </html>
        """.trimIndent()

        val parsed = UniversalHtmlChapterParser.parse(html, "https://readerhub.example/novel/starlight/chapter-1-5")
        assertTrue(parsed.isNovelChapter)
        assertFalse(parsed.isBlockedOrPaywalled)
        assertEquals("Starlight Journey", parsed.novelTitle)
        assertEquals(1.5, parsed.chapterNumberDecimal!!, 0.01)
        assertEquals("https://readerhub.example/novel/starlight/chapter-2", parsed.nextUrl)
        assertEquals("https://readerhub.example/novel/starlight/chapter-1", parsed.prevUrl)
        assertTrue(parsed.contentHash.isNotBlank())

        val standalone = parsed.toStandaloneHtml()
        assertTrue(standalone.contains("Starlight Journey"))
        assertTrue(standalone.contains("Chapter 1.5"))
        assertFalse(standalone.contains("<script", ignoreCase = true))
    }

    @Test
    fun htmlParser_detectsIconArrowNextAndReverseChronology() {
        val filler = (1..8).joinToString("\n") { i ->
            "<p>Scene line $i continues the dialogue inside the quiet mountain inn as lantern light flickers softly outside the wooden window frame.</p>"
        }
        val reverseHtml = """
            <html>
              <head><title>Iron Blade - Chapter 12</title></head>
              <body>
                <h1>Chapter 12</h1>
                $filler
                <a href="/story/chapter-13" class="nav-prev">Previous</a>
              </body>
            </html>
        """.trimIndent()

        val parsedReverse = UniversalHtmlChapterParser.parse(reverseHtml, "https://blog.example/story/chapter-12")
        assertEquals("https://blog.example/story/chapter-13", parsedReverse.nextUrl)
        assertTrue(parsedReverse.isReverseChronological)

        val iconHtml = """
            <html>
              <head><title>Iron Blade - Chapter 12</title></head>
              <body>
                <h1>Chapter 12</h1>
                $filler
                <a href="/story/chapter-13" aria-label="Next">&gt;</a>
              </body>
            </html>
        """.trimIndent()
        val parsedIcon = UniversalHtmlChapterParser.parse(iconHtml, "https://blog.example/story/chapter-12")
        assertEquals("https://blog.example/story/chapter-13", parsedIcon.nextUrl)
    }

    @Test
    fun htmlParser_detectsPaywallLoginAndBotChallengeHonestly() {
        val paywall = UniversalHtmlChapterParser.parse(
            "<html><head><title>Chapter 50</title></head><body><p>Please purchase coins to unlock this chapter before reading further.</p></body></html>",
            "https://novel.example/ch/50",
        )
        assertTrue(paywall.isBlockedOrPaywalled)
        assertFalse(paywall.isNovelChapter)

        val loginWall = UniversalHtmlChapterParser.parse(
            "<html><head><title>Sign In</title></head><body><form><input type=\"password\" /></form><p>Sign in to continue reading.</p></body></html>",
            "https://novel.example/login",
        )
        assertTrue(loginWall.isBlockedOrPaywalled)

        val bot = UniversalHtmlChapterParser.parse(
            "<html><head><title>Just a moment...</title></head><body><p>Checking your browser before accessing the site.</p></body></html>",
            "https://novel.example/ch/51",
        )
        assertTrue(bot.isBlockedOrPaywalled)
    }

    @Test
    fun novelQueueStore_roundTripEncodesAndDecodesAllFieldsAndEta() {
        val original = listOf(
            NovelQueueItem(
                id = "q-1",
                novelTitle = "Epic Saga",
                startUrl = "https://novels.example/1",
                currentUrl = "https://novels.example/15",
                currentChapterLabel = "Chapter 15",
                targetLimit = 50,
                savedCount = 14,
                status = NovelQueueStatus.ACTIVE,
                statusMessage = "Downloading Chapter 15",
                speedChaptersPerMinute = 12.0,
                avgSecondsPerChapter = 5.0,
                totalBytesSaved = 140_000L,
                savedUrls = setOf("https://novels.example/1"),
                savedHashes = setOf("abc123"),
                savedChapterNumbers = setOf(1, 2, 14),
                failedChapters = listOf(
                    FailedChapterRecord("Chapter 8", 8, "https://novels.example/8", "HTTP 503", 123L),
                ),
            ),
        )
        assertEquals(180L, original.first().estimatedRemainingSeconds)
        val decoded = NovelQueueStore.decodeQueue(NovelQueueStore.encodeQueue(original))
        assertEquals(1, decoded.size)
        val item = decoded.first()
        assertEquals("q-1", item.id)
        assertEquals(NovelQueueStatus.ACTIVE, item.status)
        assertEquals(14, item.savedCount)
        assertEquals(setOf(1, 2, 14), item.savedChapterNumbers)
        assertEquals(1, item.failedChapters.size)
        assertEquals("HTTP 503", item.failedChapters.first().reason)
    }

    @Test
    fun melodyPitchAnalyzer_detectsA4SineWaveAndRejectsSilence() {
        val sampleRate = 16_000
        val sine = DoubleArray(1024) { i ->
            0.5 * sin(2.0 * PI * 440.0 * i / sampleRate)
        }
        val hz = MelodyPitchAnalyzer.estimatePitchHz(sine, sampleRate)
        assertNotNull(hz)
        assertEquals(440.0, hz!!, 15.0)
        assertEquals(69, MelodyPitchAnalyzer.frequencyToMidi(440.0))
        assertEquals("A4", MelodyPitchAnalyzer.midiToNoteName(69))

        val silence = DoubleArray(1024) { 0.0 }
        assertNull(MelodyPitchAnalyzer.estimatePitchHz(silence, sampleRate))
    }

    @Test
    fun metadataSearchService_parsesItunesAndMusicBrainzJson() {
        val itunes = """
            {"results":[{"trackName":"City Lights","artistName":"2Rich","collectionName":"Single","releaseDate":"2025-04-01T00:00:00Z","trackViewUrl":"https://music.apple.com/test"}]}
        """.trimIndent()
        val parsedItunes = MetadataSearchService.parseItunesJson(itunes)
        assertEquals(1, parsedItunes.size)
        assertEquals("City Lights", parsedItunes.first().title)
        assertEquals("2Rich", parsedItunes.first().artist)
        assertEquals("2025", parsedItunes.first().releaseYear)
        assertTrue(parsedItunes.first().audiomackSearchUrl.contains("audiomack.com"))

        val mb = """
            {"recordings":[{"title":"Sunrise","artist-credit":[{"name":"Akirus"}],"releases":[{"title":"Roots","date":"2024-11-10"}]}]}
        """.trimIndent()
        val parsedMb = MetadataSearchService.parseMusicBrainzJson(mb)
        assertEquals(1, parsedMb.size)
        assertEquals("Sunrise", parsedMb.first().title)
        assertEquals("Akirus", parsedMb.first().artist)
        assertEquals("Roots", parsedMb.first().album)
        assertEquals("2024", parsedMb.first().releaseYear)
    }

    @Test
    fun adTrackerBlocker_blocksThirdPartyTrackersNeverFirstPartyOrBenignSites() {
        assertTrue(AdTrackerBlocker.shouldBlock("https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js", "csnovels.com"))
        assertTrue(AdTrackerBlocker.shouldBlock("https://trc.taboola.com/lib/trc.js", "news.example"))
        assertTrue(AdTrackerBlocker.shouldBlock("https://securepubads.g.doubleclick.net/tag/js/gpt.js", "example.com"))

        assertFalse(AdTrackerBlocker.shouldBlock("https://csnovels.com/chapter/im-a-quadrillionaire/41", "csnovels.com"))
        assertFalse(AdTrackerBlocker.shouldBlock("https://www.google.com/search?q=novels", "google.com"))
        assertFalse(AdTrackerBlocker.shouldBlock("https://en.wikipedia.org/wiki/Android", "wikipedia.org"))
        // Never block first-party even if domain matches itself
        assertFalse(AdTrackerBlocker.shouldBlock("https://cdn.doubleclick.net/asset.png", "doubleclick.net"))
    }

    @Test
    fun readerAnnotationsStore_roundTripEncodesNotesAndLastRead() {
        val notes = listOf(
            ReaderNote(
                id = "n-1",
                pageId = 42L,
                novelKey = "starlight journey",
                chapterTitle = "Chapter 12",
                quoteText = "Dawn broke over the valley.",
                noteText = "Foreshadowing for the finale.",
                createdAtMillis = 999L,
            ),
        )
        val decodedNotes = ReaderAnnotationsStore.decodeNotes(ReaderAnnotationsStore.encodeNotes(notes))
        assertEquals(1, decodedNotes.size)
        assertEquals("Dawn broke over the valley.", decodedNotes.first().quoteText)
        assertEquals(42L, decodedNotes.first().pageId)

        val lastRead = mapOf("starlight journey" to 42L, "iron blade" to 9L)
        val decodedMap = ReaderAnnotationsStore.decodeLastRead(ReaderAnnotationsStore.encodeLastRead(lastRead))
        assertEquals(lastRead, decodedMap)
    }

    @Test
    fun appShareHelper_buildsCleanOfficialMessageWithoutSecrets() {
        val msg = AppShareHelper.buildShareMessage(versionName = "7.0", sizeMb = 18.4)
        assertTrue(msg.contains("Mubasheer Browser v7.0"))
        assertTrue(msg.contains("18.4 MB"))
        assertTrue(msg.contains(AppShareHelper.OFFICIAL_WEBSITE_URL))
        assertFalse(msg.contains("API_KEY"))
        assertFalse(msg.contains("AUDD_"))
    }

    @Test
    fun backgroundEngineRouting_keepsSpaAndCsNovelsRootOnWebViewAndRoutesDistinctHtmlLinks() {
        assertFalse(com.example.novel.BackgroundNovelEngine.shouldPreferBackgroundEngine("https://csnovels.com/", "https://csnovels.com/"))
        assertFalse(com.example.novel.BackgroundNovelEngine.shouldPreferBackgroundEngine("https://csnovels.com/", ""))
        assertFalse(com.example.novel.BackgroundNovelEngine.shouldPreferBackgroundEngine("https://csnovels.com/", "javascript:void(0)"))
        assertFalse(com.example.novel.BackgroundNovelEngine.shouldPreferBackgroundEngine("https://spa.example/", "https://spa.example/#ch2"))
        assertTrue(
            com.example.novel.BackgroundNovelEngine.shouldPreferBackgroundEngine(
                "https://novels.example/saga/chapter-1",
                "https://novels.example/saga/chapter-2",
            ),
        )
        assertTrue(
            com.example.novel.BackgroundNovelEngine.shouldPreferBackgroundEngine(
                "https://csnovels.com/chapter/im-a-quadrillionaire/155",
                "https://csnovels.com/chapter/im-a-quadrillionaire/156",
            ),
        )
    }

    @Test
    fun htmlParser_extractsEmbeddedJsonNextChapterUrlSameOriginOnly() {
        val filler = (1..8).joinToString("\n") { i ->
            "<p>Chapter paragraph $i describes the bright morning harbor and quiet stone bridge leading toward the citadel gates.</p>"
        }
        val ssrHtml = """
            <html>
              <head>
                <title>Sky Tower - Chapter 20</title>
                <script id="__NEXT_DATA__" type="application/json">{"props":{"nextChapterUrl":"/novel/sky-tower/chapter-21"}}</script>
              </head>
              <body><h1>Chapter 20</h1>$filler</body>
            </html>
        """.trimIndent()
        val parsed = UniversalHtmlChapterParser.parse(ssrHtml, "https://ssr.example/novel/sky-tower/chapter-20")
        assertEquals("https://ssr.example/novel/sky-tower/chapter-21", parsed.nextUrl)
        assertEquals("embedded-json-next", parsed.nextDetectionMethod)

        // Cross-origin embedded URL must be ignored for safety
        val crossOriginHtml = """
            <html>
              <head>
                <title>Sky Tower - Chapter 20</title>
                <script>{"nextChapterUrl":"https://evil.example/chapter-21"}</script>
              </head>
              <body><h1>Chapter 20</h1>$filler</body>
            </html>
        """.trimIndent()
        val parsedCross = UniversalHtmlChapterParser.parse(crossOriginHtml, "https://ssr.example/novel/sky-tower/chapter-20")
        assertNull(parsedCross.nextUrl)
    }
}
