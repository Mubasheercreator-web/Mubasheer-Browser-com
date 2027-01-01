package com.example.ui

import com.example.data.SavedPageEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow

enum class AppScreen {
    BROWSER,
    TABS,
    SAVED_PAGES,
    BOOKMARKS,
    HISTORY,
    DOWNLOADS,
    MUSIC_DISCOVERY,
    WEBSITE_PERMISSIONS,
    SETTINGS,
}

enum class LibraryFilter {
    ALL,
    BOOKMARKS,
    RECENT,
}

enum class SaveStatusType {
    SAVING,
    SUCCESS,
    ERROR,
}

data class SaveNotificationBanner(
    val type: SaveStatusType,
    val message: String,
    val token: Long,
)

data class BrowserTab(
    val id: String,
    val title: String = "New tab",
    val url: String = "",
    val urlInput: String = "",
    val showHome: Boolean = true,
    val isIncognito: Boolean = false,
    val isLoading: Boolean = false,
    val loadProgress: Int = 0,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val isDesktopMode: Boolean = false,
    val isViewingOfflineArchive: Boolean = false,
    val activeOfflinePage: SavedPageEntity? = null,
    val lastErrorMessage: String? = null,
)

sealed interface WebViewCommand {
    val token: Long

    data class LoadUrl(val url: String, val isIncognito: Boolean, val desktopMode: Boolean, override val token: Long) : WebViewCommand
    data class LoadOfflineFile(
        val absolutePath: String,
        val initialScrollProgress: Float,
        override val token: Long,
    ) : WebViewCommand

    data class GoBack(override val token: Long) : WebViewCommand
    data class GoForward(override val token: Long) : WebViewCommand
    data class Reload(override val token: Long) : WebViewCommand
    data class StopLoading(override val token: Long) : WebViewCommand
    data class SaveOfflineArchive(val destinationPath: String, override val token: Long) : WebViewCommand
    data class CapturePageSnapshot(
        val overrideNovelTitle: String = "",
        val overrideChapterTitle: String = "",
        override val token: Long,
    ) : WebViewCommand
    data class InspectNovelPage(override val token: Long) : WebViewCommand
    data class ClickNextChapter(val control: com.example.novel.NovelNavControl, override val token: Long) : WebViewCommand
    data class ClearCache(override val token: Long) : WebViewCommand
    data class ClearCookiesAndSiteData(override val token: Long) : WebViewCommand
    data class SwitchTab(val oldTabId: String?, val newTabId: String, val targetUrl: String?, val desktopMode: Boolean, override val token: Long) : WebViewCommand
    data class FindInPage(val query: String, val forward: Boolean? = null, override val token: Long) : WebViewCommand
    data class ClearFindMatches(override val token: Long) : WebViewCommand
    data class PrintSaveAsPdf(val jobName: String, override val token: Long) : WebViewCommand
}

data class BrowserUiState(
    val currentScreen: AppScreen = AppScreen.BROWSER,
    val tabs: List<BrowserTab> = listOf(BrowserTab(id = "tab_initial")),
    val activeTabId: String = "tab_initial",
    val isSavingArchive: Boolean = false,
    val pendingSaveQueueCount: Int = 0,
    val saveBanner: SaveNotificationBanner? = null,
    val isOnline: Boolean = true,
    val isImmersiveReader: Boolean = false,
    val isCurrentUrlBookmarked: Boolean = false,
    val showBrowserMenu: Boolean = false,
    val showReaderQuickSheet: Boolean = false,
    val pendingExternalUrl: String? = null,
    val librarySearchQuery: String = "",
    val libraryFilter: LibraryFilter = LibraryFilter.ALL,
    val historySearchQuery: String = "",
    val bookmarkSearchQuery: String = "",
    val networkStatus: com.example.data.network.NetworkStatus = com.example.data.network.NetworkStatus(),
    val searchSuggestions: List<com.example.data.SearchSuggestionItem> = emptyList(),
    val showSearchSuggestions: Boolean = false,
    val safeBrowsingWarning: com.example.security.SafeBrowsingWarningState? = null,
    val pendingCommands: List<WebViewCommand> = emptyList(),
    // v7.0 upgrade UI state
    val isAddressBarFocused: Boolean = false,
    val showFindInPage: Boolean = false,
    val findInPageQuery: String = "",
    val findMatchIndex: Int = 0,
    val findMatchTotal: Int = 0,
    val recentlyClosedTabs: List<BrowserTab> = emptyList(),
    val showChapterTocSheet: Boolean = false,
    val showReaderNotesSheet: Boolean = false,
    val showQrShareSheet: Boolean = false,
) {
    val pendingCommand: WebViewCommand?
        get() = pendingCommands.firstOrNull()

    val activeTab: BrowserTab
        get() = tabs.firstOrNull { it.id == activeTabId } ?: tabs.first()
}

fun formatByteSize(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    val units = arrayOf("B", "KB", "MB", "GB")
    val exp = (ln(bytes.toDouble()) / ln(1024.0)).toInt().coerceIn(0, units.lastIndex)
    val value = bytes / 1024.0.pow(exp.toDouble())
    return if (exp == 0) {
        "$bytes B"
    } else {
        String.format(Locale.US, "%.1f %s", value, units[exp])
    }
}

fun formatSavedTimestamp(millis: Long): String {
    if (millis <= 0L) return ""
    val now = System.currentTimeMillis()
    val diffMinutes = (now - millis) / 60_000L
    return when {
        diffMinutes < 1 -> "Just now"
        diffMinutes < 60 -> "${diffMinutes}m ago"
        diffMinutes < 60 * 24 -> "${diffMinutes / 60}h ago"
        diffMinutes < 60 * 24 * 7 -> "${diffMinutes / (60 * 24)}d ago"
        else -> SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(millis))
    }
}

fun extractDisplayHost(url: String): String {
    if (url.isBlank()) return ""
    return runCatching {
        val host = android.net.Uri.parse(url).host.orEmpty()
        host.removePrefix("www.").ifEmpty { url }
    }.getOrDefault(url)
}
