package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

// Keeps the exact same DataStore name so existing user settings survive the upgrade.
private val Context.readerPrefsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "mubasheer_reader_prefs",
)

data class ReaderPreferences(
    // Existing keys preserved verbatim
    val textZoom: Int = 105,
    val readerDarkTint: Boolean = true,
    val javaScriptEnabled: Boolean = true,
    val loadImagesAutomatically: Boolean = true,
    val offlineOnlyMode: Boolean = false,
    val defaultHomeUrl: String = "",
    // New upgrade keys
    val searchEngine: SearchEngine = SearchEngine.GOOGLE,
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val desktopMode: Boolean = false,
    val readerLineHeightPercent: Int = 165, // 1.65x comfortable Opera-style spacing
    val readerSideMarginDp: Int = 16, // Comfortable left/right margins
    val blockThirdPartyCookies: Boolean = true,
    val allowGeolocation: Boolean = false,
    val confirmExternalLinks: Boolean = true,
    val showDownloadNotifications: Boolean = true,
    val librarySortMode: LibrarySortMode = LibrarySortMode.RECENT,
    // Major upgrade keys
    val networkMode: NetworkPerformanceMode = NetworkPerformanceMode.AUTOMATIC,
    val readerScrollMode: ReaderScrollMode = ReaderScrollMode.VERTICAL,
    val webDarkMode: Boolean = false,
    val safeBrowsingEnabled: Boolean = true,
    val searchSuggestionsEnabled: Boolean = true,
    val restoreTabsOnStart: Boolean = true,
    val liveReaderModeEnabled: Boolean = false,
    // v7.0 upgrade keys
    val readerThemeMode: ReaderThemeMode = ReaderThemeMode.DARK,
    val autoNextChapter: Boolean = false,
    val adBlockEnabled: Boolean = true,
    val estimatedBlockedRequests: Long = 0L,
    val estimatedBytesSaved: Long = 0L,
)

class ReaderPreferencesRepository(private val context: Context) {
    val preferences: Flow<ReaderPreferences> = context.readerPrefsDataStore.data.map { prefs ->
        ReaderPreferences(
            textZoom = (prefs[KEY_TEXT_ZOOM] ?: 105).coerceIn(75, 200),
            readerDarkTint = prefs[KEY_READER_DARK_TINT] ?: true,
            javaScriptEnabled = prefs[KEY_JS_ENABLED] ?: true,
            loadImagesAutomatically = prefs[KEY_LOAD_IMAGES] ?: true,
            offlineOnlyMode = prefs[KEY_OFFLINE_ONLY] ?: false,
            defaultHomeUrl = prefs[KEY_DEFAULT_HOME_URL].orEmpty(),
            searchEngine = SearchEngine.fromId(prefs[KEY_SEARCH_ENGINE]),
            themeMode = AppThemeMode.fromId(prefs[KEY_THEME_MODE]),
            desktopMode = prefs[KEY_DESKTOP_MODE] ?: false,
            readerLineHeightPercent = (prefs[KEY_READER_LINE_HEIGHT] ?: 165).coerceIn(120, 220),
            readerSideMarginDp = (prefs[KEY_READER_SIDE_MARGIN] ?: 16).coerceIn(6, 36),
            blockThirdPartyCookies = prefs[KEY_BLOCK_3P_COOKIES] ?: true,
            allowGeolocation = prefs[KEY_ALLOW_GEO] ?: false,
            confirmExternalLinks = prefs[KEY_CONFIRM_EXTERNAL] ?: true,
            showDownloadNotifications = prefs[KEY_DOWNLOAD_NOTIFICATIONS] ?: true,
            librarySortMode = LibrarySortMode.fromId(prefs[KEY_LIBRARY_SORT_MODE]),
            networkMode = NetworkPerformanceMode.fromId(prefs[KEY_NETWORK_MODE]),
            readerScrollMode = ReaderScrollMode.fromId(prefs[KEY_READER_SCROLL_MODE]),
            webDarkMode = prefs[KEY_WEB_DARK_MODE] ?: false,
            safeBrowsingEnabled = prefs[KEY_SAFE_BROWSING] ?: true,
            searchSuggestionsEnabled = prefs[KEY_SEARCH_SUGGESTIONS] ?: true,
            restoreTabsOnStart = prefs[KEY_RESTORE_TABS] ?: true,
            liveReaderModeEnabled = prefs[KEY_LIVE_READER_MODE] ?: false,
            readerThemeMode = ReaderThemeMode.fromId(
                prefs[KEY_READER_THEME_MODE],
                fallbackDarkTint = prefs[KEY_READER_DARK_TINT] ?: true,
            ),
            autoNextChapter = prefs[KEY_AUTO_NEXT_CHAPTER] ?: false,
            adBlockEnabled = prefs[KEY_AD_BLOCK_ENABLED] ?: true,
            estimatedBlockedRequests = prefs[KEY_EST_BLOCKED_REQUESTS] ?: 0L,
            estimatedBytesSaved = prefs[KEY_EST_BYTES_SAVED] ?: 0L,
        )
    }

    suspend fun setTextZoom(zoomPercent: Int) {
        context.readerPrefsDataStore.edit { it[KEY_TEXT_ZOOM] = zoomPercent.coerceIn(75, 200) }
    }

    suspend fun setReaderDarkTint(enabled: Boolean) {
        context.readerPrefsDataStore.edit { it[KEY_READER_DARK_TINT] = enabled }
    }

    suspend fun setJavaScriptEnabled(enabled: Boolean) {
        context.readerPrefsDataStore.edit { it[KEY_JS_ENABLED] = enabled }
    }

    suspend fun setLoadImagesAutomatically(enabled: Boolean) {
        context.readerPrefsDataStore.edit { it[KEY_LOAD_IMAGES] = enabled }
    }

    suspend fun setOfflineOnlyMode(enabled: Boolean) {
        context.readerPrefsDataStore.edit { it[KEY_OFFLINE_ONLY] = enabled }
    }

    suspend fun setDefaultHomeUrl(url: String) {
        context.readerPrefsDataStore.edit { it[KEY_DEFAULT_HOME_URL] = url.trim() }
    }

    suspend fun setSearchEngine(engine: SearchEngine) {
        context.readerPrefsDataStore.edit { it[KEY_SEARCH_ENGINE] = engine.id }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.readerPrefsDataStore.edit { it[KEY_THEME_MODE] = mode.id }
    }

    suspend fun setDesktopMode(enabled: Boolean) {
        context.readerPrefsDataStore.edit { it[KEY_DESKTOP_MODE] = enabled }
    }

    suspend fun setReaderLineHeightPercent(percent: Int) {
        context.readerPrefsDataStore.edit { it[KEY_READER_LINE_HEIGHT] = percent.coerceIn(120, 220) }
    }

    suspend fun setReaderSideMarginDp(dp: Int) {
        context.readerPrefsDataStore.edit { it[KEY_READER_SIDE_MARGIN] = dp.coerceIn(6, 36) }
    }

    suspend fun setBlockThirdPartyCookies(enabled: Boolean) {
        context.readerPrefsDataStore.edit { it[KEY_BLOCK_3P_COOKIES] = enabled }
    }

    suspend fun setAllowGeolocation(enabled: Boolean) {
        context.readerPrefsDataStore.edit { it[KEY_ALLOW_GEO] = enabled }
    }

    suspend fun setConfirmExternalLinks(enabled: Boolean) {
        context.readerPrefsDataStore.edit { it[KEY_CONFIRM_EXTERNAL] = enabled }
    }

    suspend fun setShowDownloadNotifications(enabled: Boolean) {
        context.readerPrefsDataStore.edit { it[KEY_DOWNLOAD_NOTIFICATIONS] = enabled }
    }

    suspend fun setLibrarySortMode(mode: LibrarySortMode) {
        context.readerPrefsDataStore.edit { it[KEY_LIBRARY_SORT_MODE] = mode.id }
    }

    suspend fun setNetworkMode(mode: NetworkPerformanceMode) {
        context.readerPrefsDataStore.edit { it[KEY_NETWORK_MODE] = mode.id }
    }

    suspend fun setReaderScrollMode(mode: ReaderScrollMode) {
        context.readerPrefsDataStore.edit { it[KEY_READER_SCROLL_MODE] = mode.id }
    }

    suspend fun setWebDarkMode(enabled: Boolean) {
        context.readerPrefsDataStore.edit { it[KEY_WEB_DARK_MODE] = enabled }
    }

    suspend fun setSafeBrowsingEnabled(enabled: Boolean) {
        context.readerPrefsDataStore.edit { it[KEY_SAFE_BROWSING] = enabled }
    }

    suspend fun setSearchSuggestionsEnabled(enabled: Boolean) {
        context.readerPrefsDataStore.edit { it[KEY_SEARCH_SUGGESTIONS] = enabled }
    }

    suspend fun setRestoreTabsOnStart(enabled: Boolean) {
        context.readerPrefsDataStore.edit { it[KEY_RESTORE_TABS] = enabled }
    }

    suspend fun setLiveReaderModeEnabled(enabled: Boolean) {
        context.readerPrefsDataStore.edit { it[KEY_LIVE_READER_MODE] = enabled }
    }

    suspend fun setReaderThemeMode(mode: ReaderThemeMode) {
        context.readerPrefsDataStore.edit {
            it[KEY_READER_THEME_MODE] = mode.id
            it[KEY_READER_DARK_TINT] = (mode == ReaderThemeMode.DARK)
        }
    }

    suspend fun setAutoNextChapter(enabled: Boolean) {
        context.readerPrefsDataStore.edit { it[KEY_AUTO_NEXT_CHAPTER] = enabled }
    }

    suspend fun setAdBlockEnabled(enabled: Boolean) {
        context.readerPrefsDataStore.edit { it[KEY_AD_BLOCK_ENABLED] = enabled }
    }

    suspend fun recordBlockedRequests(count: Long, estimatedBytes: Long) {
        if (count <= 0L && estimatedBytes <= 0L) return
        context.readerPrefsDataStore.edit {
            it[KEY_EST_BLOCKED_REQUESTS] = (it[KEY_EST_BLOCKED_REQUESTS] ?: 0L) + count
            it[KEY_EST_BYTES_SAVED] = (it[KEY_EST_BYTES_SAVED] ?: 0L) + estimatedBytes
        }
    }

    suspend fun resetDataSaverStats() {
        context.readerPrefsDataStore.edit {
            it[KEY_EST_BLOCKED_REQUESTS] = 0L
            it[KEY_EST_BYTES_SAVED] = 0L
        }
    }

    private companion object {
        // Existing keys preserved exactly
        val KEY_TEXT_ZOOM = intPreferencesKey("text_zoom")
        val KEY_READER_DARK_TINT = booleanPreferencesKey("reader_dark_tint")
        val KEY_JS_ENABLED = booleanPreferencesKey("js_enabled")
        val KEY_LOAD_IMAGES = booleanPreferencesKey("load_images")
        val KEY_OFFLINE_ONLY = booleanPreferencesKey("offline_only")
        val KEY_DEFAULT_HOME_URL = stringPreferencesKey("default_home_url")
        // Previous upgrade keys
        val KEY_SEARCH_ENGINE = stringPreferencesKey("search_engine")
        val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        val KEY_DESKTOP_MODE = booleanPreferencesKey("desktop_mode")
        val KEY_READER_LINE_HEIGHT = intPreferencesKey("reader_line_height")
        val KEY_READER_SIDE_MARGIN = intPreferencesKey("reader_side_margin")
        val KEY_BLOCK_3P_COOKIES = booleanPreferencesKey("block_3p_cookies")
        val KEY_ALLOW_GEO = booleanPreferencesKey("allow_geo")
        val KEY_CONFIRM_EXTERNAL = booleanPreferencesKey("confirm_external_links")
        val KEY_DOWNLOAD_NOTIFICATIONS = booleanPreferencesKey("download_notifications")
        val KEY_LIBRARY_SORT_MODE = stringPreferencesKey("library_sort_mode")
        // Major upgrade keys
        val KEY_NETWORK_MODE = stringPreferencesKey("network_mode")
        val KEY_READER_SCROLL_MODE = stringPreferencesKey("reader_scroll_mode")
        val KEY_WEB_DARK_MODE = booleanPreferencesKey("web_dark_mode")
        val KEY_SAFE_BROWSING = booleanPreferencesKey("safe_browsing_enabled")
        val KEY_SEARCH_SUGGESTIONS = booleanPreferencesKey("search_suggestions_enabled")
        val KEY_RESTORE_TABS = booleanPreferencesKey("restore_tabs_on_start")
        val KEY_LIVE_READER_MODE = booleanPreferencesKey("live_reader_mode_enabled")
        // v7.0 upgrade keys
        val KEY_READER_THEME_MODE = stringPreferencesKey("reader_theme_mode")
        val KEY_AUTO_NEXT_CHAPTER = booleanPreferencesKey("auto_next_chapter")
        val KEY_AD_BLOCK_ENABLED = booleanPreferencesKey("ad_block_enabled")
        val KEY_EST_BLOCKED_REQUESTS = longPreferencesKey("est_blocked_requests")
        val KEY_EST_BYTES_SAVED = longPreferencesKey("est_bytes_saved")
    }
}
