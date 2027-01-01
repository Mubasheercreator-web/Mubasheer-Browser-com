package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.test.core.app.ApplicationProvider
import com.example.data.CapturedPageSnapshot
import com.example.data.ChapterNavigator
import com.example.data.LibrarySortMode
import com.example.data.MubasheerDatabase
import com.example.data.NovelIdentity
import com.example.data.OfflineSnapshotStore
import com.example.data.SavedPageEntity
import com.example.data.SavedPageRepository
import com.example.data.SearchEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30]) // Android 11 verification
class MubasheerUpgradeTests {

    @Test
    fun appName_isExactlyMubasheerBrowser() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Mubasheer Browser", context.getString(R.string.app_name))
        assertEquals("MUBASHEER BROWSER", context.getString(R.string.brand_title))
    }

    @Test
    fun searchEngines_defaultToGoogleAndEncodeQueries() {
        assertEquals(SearchEngine.GOOGLE, SearchEngine.fromId(null))
        assertEquals(SearchEngine.GOOGLE, SearchEngine.fromId("unknown"))
        assertTrue(SearchEngine.GOOGLE.buildSearchUrl("android 11").startsWith("https://www.google.com/search?q="))
        assertTrue(SearchEngine.BING.buildSearchUrl("test").startsWith("https://www.bing.com/search?q="))
        assertTrue(SearchEngine.YAHOO.buildSearchUrl("test").startsWith("https://search.yahoo.com/search?p="))
        assertTrue(SearchEngine.DUCKDUCKGO.buildSearchUrl("test").startsWith("https://duckduckgo.com/?q="))
        assertTrue(SearchEngine.ECOSIA.buildSearchUrl("test").startsWith("https://www.ecosia.org/search?q="))
        assertTrue(SearchEngine.BRAVE.buildSearchUrl("test").startsWith("https://search.brave.com/search?q="))
        assertTrue(
            SearchEngine.buildWikipediaSearchUrl("quantum computing")
                .startsWith("https://en.wikipedia.org/wiki/Special:Search?search="),
        )
    }

    @Test
    fun novelIdentity_extractsCsNovelsTitleAndChapterNumber() {
        val title155 = "I'm A Quadrillionaire - Chapter 155 | CS Novels"
        assertEquals("I'm A Quadrillionaire", NovelIdentity.extractNovelName("", title155, "https://csnovels.com/"))
        assertEquals(155, NovelIdentity.extractChapterNumber(title155, "https://csnovels.com/"))
        assertEquals(154, NovelIdentity.extractChapterNumber("I'm A Quadrillionaire - Chapter 154 | CS Novels", "https://csnovels.com/"))
        assertEquals(
            NovelIdentity.normalizeNovelKey("", "I'm A Quadrillionaire - Chapter 154 | CS Novels", "https://csnovels.com/"),
            NovelIdentity.normalizeNovelKey("", "I'm A Quadrillionaire - Chapter 155 | CS Novels", "https://csnovels.com/"),
        )
    }

    @Test
    fun sortSavedPages_recentVsName_matchesExactRequiredOrder() {
        // Simulated save sequence: Ch 1 (t=100), Ch 3 (t=200), Ch 2 (t=300), Ch 10 (t=50)
        val ch1 = SavedPageEntity(id = 1, title = "I'm A Quadrillionaire - Chapter 1 | CS Novels", originalUrl = "https://csnovels.com/", archiveFileName = "c1.html", fileSizeBytes = 1000, savedAtMillis = 100L)
        val ch3 = SavedPageEntity(id = 2, title = "I'm A Quadrillionaire - Chapter 3 | CS Novels", originalUrl = "https://csnovels.com/", archiveFileName = "c3.html", fileSizeBytes = 1000, savedAtMillis = 200L)
        val ch2 = SavedPageEntity(id = 3, title = "I'm A Quadrillionaire - Chapter 2 | CS Novels", originalUrl = "https://csnovels.com/", archiveFileName = "c2.html", fileSizeBytes = 1000, savedAtMillis = 300L)
        val ch10 = SavedPageEntity(id = 4, title = "I'm A Quadrillionaire - Chapter 10 | CS Novels", originalUrl = "https://csnovels.com/", archiveFileName = "c10.html", fileSizeBytes = 1000, savedAtMillis = 50L)

        // Four exact supported sort modes: Recent, Numbering (1 → 100), Numbering (100 → 1), Lettering (A–Z)
        assertEquals(
            listOf("Recent", "Numbering (1 → 100)", "Numbering (100 → 1)", "Lettering (A–Z)"),
            LibrarySortMode.entries.map { it.label },
        )

        // Recent: Ch 2 (300), Ch 3 (200), Ch 1 (100), Ch 10 (50)
        assertEquals(
            listOf(ch2.id, ch3.id, ch1.id, ch10.id),
            NovelIdentity.sortSavedPages(listOf(ch1, ch3, ch2, ch10), LibrarySortMode.RECENT).map { it.id },
        )

        // Numbering (1 → 100): Ch 1, Ch 2, Ch 3, Ch 10
        assertEquals(
            listOf(ch1.id, ch2.id, ch3.id, ch10.id),
            NovelIdentity.sortSavedPages(listOf(ch1, ch3, ch2, ch10), LibrarySortMode.NUMBERING_ASC).map { it.id },
        )

        // Numbering (100 → 1): Ch 10, Ch 3, Ch 2, Ch 1
        assertEquals(
            listOf(ch10.id, ch3.id, ch2.id, ch1.id),
            NovelIdentity.sortSavedPages(listOf(ch1, ch3, ch2, ch10), LibrarySortMode.NUMBERING_DESC).map { it.id },
        )

        // Backward-compat ID mapping
        assertEquals(LibrarySortMode.LETTERING, LibrarySortMode.fromId("name"))
        assertEquals(LibrarySortMode.RECENT, LibrarySortMode.fromId("progress"))
    }

    @Test
    fun chapterNavigator_usesNumericalChapterOrderAndSkipsMissingGaps() {
        // Saved chapters: 1, 2, 3, 5 (missing 4) saved out of order
        val c1 = SavedPageEntity(id = 10, title = "I'm A Quadrillionaire - Chapter 1 | CS Novels", originalUrl = "https://csnovels.com/", archiveFileName = "c1.mht", fileSizeBytes = 1000, savedAtMillis = 400L)
        val c2 = SavedPageEntity(id = 20, title = "I'm A Quadrillionaire - Chapter 2 | CS Novels", originalUrl = "https://csnovels.com/", archiveFileName = "c2.mht", fileSizeBytes = 1000, savedAtMillis = 100L)
        val c3 = SavedPageEntity(id = 30, title = "I'm A Quadrillionaire - Chapter 3 | CS Novels", originalUrl = "https://csnovels.com/", archiveFileName = "c3.mht", fileSizeBytes = 1000, savedAtMillis = 300L)
        val c5 = SavedPageEntity(id = 50, title = "I'm A Quadrillionaire - Chapter 5 | CS Novels", originalUrl = "https://csnovels.com/", archiveFileName = "c5.mht", fileSizeBytes = 1000, savedAtMillis = 200L)
        val otherNovel = SavedPageEntity(id = 99, title = "Space Saga - Chapter 4 | Other", originalUrl = "https://other.example/4", archiveFileName = "o4.mht", fileSizeBytes = 1000, savedAtMillis = 250L)

        val shuffled = listOf(c5, otherNovel, c2, c3, c1)

        val at3 = ChapterNavigator.findNeighbors(c3, shuffled)
        assertEquals(c2.id, at3.previous?.id)
        assertEquals(c5.id, at3.next?.id) // jumps cleanly from 3 -> 5, never invents 4 or crosses into Space Saga
        assertEquals(4, at3.totalInNovel)
        assertEquals(2, at3.currentIndex)

        val at1 = ChapterNavigator.findNeighbors(c1, shuffled)
        assertNull(at1.previous)
        assertEquals(c2.id, at1.next?.id)

        val at5 = ChapterNavigator.findNeighbors(c5, shuffled)
        assertEquals(c3.id, at5.previous?.id)
        assertNull(at5.next)
    }

    @Test
    fun chapterNavigator_isolatesExplicitNovelTagGroups() {
        val novelACh1 = SavedPageEntity(
            id = 1,
            title = "Ch 1",
            originalUrl = "https://novels.example/a/1",
            archiveFileName = "a_1.mht",
            fileSizeBytes = 1000,
            savedAtMillis = 100L,
            novelTag = "Quadrillionaire",
        )
        val novelBCh1 = SavedPageEntity(
            id = 2,
            title = "Other Story",
            originalUrl = "https://novels.example/b/1",
            archiveFileName = "b_1.mht",
            fileSizeBytes = 1000,
            savedAtMillis = 200L,
            novelTag = "Space Saga",
        )
        val novelACh2 = SavedPageEntity(
            id = 3,
            title = "Ch 2",
            originalUrl = "https://novels.example/a/2",
            archiveFileName = "a_2.mht",
            fileSizeBytes = 1000,
            savedAtMillis = 300L,
            novelTag = "Quadrillionaire",
        )

        val all = listOf(novelACh2, novelBCh1, novelACh1)

        val firstA = ChapterNavigator.findNeighbors(novelACh1, all)
        assertNull(firstA.previous)
        assertEquals(novelACh2.id, firstA.next?.id)
        assertEquals(2, firstA.totalInNovel)
        assertEquals("Quadrillionaire", firstA.novelLabel)

        val secondA = ChapterNavigator.findNeighbors(novelACh2, all)
        assertEquals(novelACh1.id, secondA.previous?.id)
        assertNull(secondA.next)
        assertEquals(1, secondA.currentIndex)

        val soloB = ChapterNavigator.findNeighbors(novelBCh1, all)
        assertNull(soloB.previous)
        assertNull(soloB.next)
        assertEquals(1, soloB.totalInNovel)
    }

    @Test
    fun offlineSnapshotStore_buildsZeroScriptCspHtmlAndPersistsDurableQueue() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = MubasheerDatabase.getInstance(context)
        val repo = SavedPageRepository(context, db.savedPageDao())
        val store = OfflineSnapshotStore(context, repo)

        val snapshot = CapturedPageSnapshot(
            jobId = "test-job-155",
            originalUrl = "https://csnovels.com/",
            pageTitle = "I'm A Quadrillionaire - Chapter 155 | CS Novels",
            novelTitle = "I'm A Quadrillionaire",
            chapterTitle = "Chapter 155",
            chapterNumber = 155,
            contentHtml = "<p>After David left Bobby's house, David asked Wayne and Gordon to drive a car to Aunt Sally's house.</p>",
            plainTextPreview = "After David left Bobby's house, David asked Wayne and Gordon to drive a car to Aunt Sally's house.",
            wordCount = 19,
            contentHash = "hash155test",
        )

        val html = store.buildStandaloneOfflineHtml(snapshot)
        assertFalse(html.contains("<script", ignoreCase = true))
        assertTrue(html.contains("default-src 'none'"))
        assertTrue(html.contains("After David left Bobby's house"))
        assertTrue(html.contains("Chapter 155"))

        val queuedFile = store.enqueueJob(snapshot)
        assertTrue(queuedFile.exists())
        val pending = store.loadPendingJobs()
        assertTrue(pending.any { it.jobId == "test-job-155" && it.chapterNumber == 155 })

        store.removeJob("test-job-155")
        assertFalse(File(context.filesDir, "${OfflineSnapshotStore.QUEUE_FOLDER}/test-job-155.json").exists())
    }

    @Test
    fun databaseMigration_2To3_preservesExistingSavedPages() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(null) // in-memory SQLite
                .callback(object : SupportSQLiteOpenHelper.Callback(2) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            """
                            CREATE TABLE `saved_pages` (
                                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `title` TEXT NOT NULL,
                                `originalUrl` TEXT NOT NULL,
                                `archiveFileName` TEXT NOT NULL,
                                `fileSizeBytes` INTEGER NOT NULL,
                                `savedAtMillis` INTEGER NOT NULL,
                                `isBookmarked` INTEGER NOT NULL,
                                `novelTag` TEXT NOT NULL,
                                `scrollProgress` REAL NOT NULL
                            )
                            """.trimIndent(),
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build(),
        )

        val db = helper.writableDatabase
        db.execSQL(
            """
            INSERT INTO `saved_pages` (`id`, `title`, `originalUrl`, `archiveFileName`, `fileSizeBytes`, `savedAtMillis`, `isBookmarked`, `novelTag`, `scrollProgress`)
            VALUES (1, 'I''m A Quadrillionaire - Chapter 155 | CS Novels', 'https://csnovels.com/', 'legacy_155.mht', 1400000, 1735570000000, 1, '', 0.95)
            """.trimIndent(),
        )

        MubasheerDatabase.MIGRATION_2_3.migrate(db)

        db.query("SELECT `title`, `archiveFileName`, `chapterNumber`, `novelKey`, `normalizedUrl`, `contentHash`, `isBookmarked`, `scrollProgress` FROM `saved_pages` WHERE `id` = 1").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("I'm A Quadrillionaire - Chapter 155 | CS Novels", cursor.getString(0))
            assertEquals("legacy_155.mht", cursor.getString(1))
            assertTrue(cursor.isNull(2))
            assertEquals("", cursor.getString(3))
            assertEquals("", cursor.getString(4))
            assertEquals("", cursor.getString(5))
            assertEquals(1, cursor.getInt(6))
            assertEquals(0.95f, cursor.getFloat(7), 0.001f)
        }
        helper.close()
    }

    @Test
    fun saveStatusBanner_holdsTopNotificationMessageAndState() {
        val saving = com.example.ui.SaveNotificationBanner(
            type = com.example.ui.SaveStatusType.SAVING,
            message = "Saving page for offline reading…",
            token = 1L,
        )
        val saved = saving.copy(
            type = com.example.ui.SaveStatusType.SUCCESS,
            message = "Page saved successfully.",
            token = 2L,
        )
        assertEquals(com.example.ui.SaveStatusType.SAVING, saving.type)
        assertEquals(com.example.ui.SaveStatusType.SUCCESS, saved.type)
        assertEquals("Page saved successfully.", saved.message)
    }

    @Test
    fun urlResolver_preservesCsNovelsPathsQueriesAndSearchesQueries() {
        val searchUrl = com.example.ui.BrowserViewModel.resolveUrlOrSearch("I'm A Quadrillionaire", SearchEngine.GOOGLE)
        assertTrue(searchUrl.startsWith("https://www.google.com/search?q="))

        assertEquals(
            "https://csnovels.com/book/im-a-quadrillionaire",
            com.example.ui.BrowserViewModel.resolveUrlOrSearch("https://csnovels.com/book/im-a-quadrillionaire", SearchEngine.GOOGLE),
        )
        assertEquals(
            "https://csnovels.com/chapter/im-a-quadrillionaire/2",
            com.example.ui.BrowserViewModel.resolveUrlOrSearch("http://csnovels.com/chapter/im-a-quadrillionaire/2", SearchEngine.GOOGLE),
        )
        assertEquals(
            "https://csnovels.com/chapter/im-a-quadrillionaire/2?ref=1",
            com.example.ui.BrowserViewModel.resolveUrlOrSearch("Http://csnovels.com/chapter/im-a-quadrillionaire/2?ref=1", SearchEngine.GOOGLE),
        )
        assertEquals(
            "https://csnovels.com/book-search?by=type&type=action&url=action-img",
            com.example.ui.BrowserViewModel.resolveUrlOrSearch(
                "https://csnovels.com/book-search?by=type&type=action&url=action-img",
                SearchEngine.GOOGLE,
            ),
        )
    }

    @Test
    fun offlineArchive_savesChapters2And3And10_supportsPrevNextAndNumericalSort() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = MubasheerDatabase.getInstance(context)
        val repo = SavedPageRepository(context, db.savedPageDao())
        val store = OfflineSnapshotStore(context, repo)

        fun makeSnap(num: Int) = CapturedPageSnapshot(
            jobId = "e2e-cs-$num",
            originalUrl = "https://csnovels.com/chapter/im-a-quadrillionaire/$num",
            pageTitle = "I'm A Quadrillionaire Chapter $num | CSNovels",
            novelTitle = "I'm A Quadrillionaire",
            chapterTitle = "Chapter $num",
            chapterNumber = num,
            contentHtml = "<p>Offline content for chapter $num of I'm A Quadrillionaire.</p>",
            plainTextPreview = "Offline content for chapter $num of I'm A Quadrillionaire.",
            wordCount = 120,
            contentHash = "hash_e2e_$num",
        )

        val r10 = store.commitSnapshot(makeSnap(10)).getOrThrow()
        val r2 = store.commitSnapshot(makeSnap(2)).getOrThrow()
        val r3 = store.commitSnapshot(makeSnap(3)).getOrThrow()

        assertTrue(repo.archiveExists(r2.archiveFileName))
        assertTrue(repo.archiveExists(r3.archiveFileName))
        assertTrue(repo.archiveExists(r10.archiveFileName))

        val stored = listOf(r10, r2, r3)
        val sortedByNum = NovelIdentity.sortSavedPages(stored, LibrarySortMode.NUMBERING_ASC)
        assertEquals(listOf(2, 3, 10), sortedByNum.map { it.chapterNumber })

        val navCh3 = ChapterNavigator.findNeighbors(r3, stored)
        assertEquals(r2.id, navCh3.previous?.id)
        assertEquals(r10.id, navCh3.next?.id)
    }
}

