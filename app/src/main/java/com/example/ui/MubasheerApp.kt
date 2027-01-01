package com.example.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.novel.NovelAutomationState
import com.example.ui.components.BrowserMenuSheet
import com.example.ui.components.ChapterTocSheet
import com.example.ui.components.ReaderNotesSheet
import com.example.ui.components.SmartAddressBarOverlay
import com.example.data.NovelIdentity
import com.example.ui.components.NovelModeSheet
import com.example.ui.screens.BookmarksScreen
import com.example.ui.screens.BrowserScreen
import com.example.ui.screens.DownloadsScreen
import com.example.ui.screens.HistoryScreen
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import com.example.data.SitePermissionDecision
import com.example.data.SitePermissionType
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.MubasheerSplashScreen
import com.example.ui.screens.MusicDiscoveryScreen
import com.example.ui.screens.SafeBrowsingWarningScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TabsScreen
import com.example.ui.screens.WebsitePermissionsScreen

@Composable
fun MubasheerApp(
    viewModel: BrowserViewModel,
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val allSavedPages by viewModel.allSavedPages.collectAsStateWithLifecycle()
    val filteredSavedPages by viewModel.filteredSavedPages.collectAsStateWithLifecycle()
    val filteredHistory by viewModel.filteredHistory.collectAsStateWithLifecycle()
    val historyEntries by viewModel.historyEntries.collectAsStateWithLifecycle()
    val frequentSites by viewModel.frequentSites.collectAsStateWithLifecycle()
    val filteredBookmarks by viewModel.filteredBookmarks.collectAsStateWithLifecycle()
    val shortcuts by viewModel.shortcuts.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val readerPreferences by viewModel.readerPreferences.collectAsStateWithLifecycle()
    val chapterNeighbors by viewModel.chapterNeighbors.collectAsStateWithLifecycle()
    val novelModeState by viewModel.novelModeUiState.collectAsStateWithLifecycle()
    val novelQueue by viewModel.novelQueue.collectAsStateWithLifecycle()
    val readerNotes by viewModel.readerNotes.collectAsStateWithLifecycle()
    val lastReadByNovel by viewModel.lastReadByNovel.collectAsStateWithLifecycle()
    val sitePermissions by viewModel.sitePermissions.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var showSplash by remember { mutableStateOf(true) }
    var pendingNovelAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var pendingWebPermission by remember { mutableStateOf<PermissionRequest?>(null) }
    var pendingFileChooserCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }

    val fileChooserLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        pendingFileChooserCallback?.onReceiveValue(
            if (uris.isNullOrEmpty()) null else uris.toTypedArray(),
        )
        pendingFileChooserCallback = null
    }

    val webRuntimePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        val req = pendingWebPermission
        pendingWebPermission = null
        if (req != null) {
            val allGranted = results.values.all { it }
            if (allGranted) {
                runCatching { req.grant(req.resources) }.onFailure { req.deny() }
            } else {
                req.deny()
            }
        }
    }

    val notificationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        // Proceed regardless: in-app controls still work even if notification permission is denied
        pendingNovelAction?.invoke()
        pendingNovelAction = null
    }

    val runWithNotificationPermission: (() -> Unit) -> Unit = { action ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingNovelAction = action
            notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            action()
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.toastMessages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    val safeInsets = if (uiState.isImmersiveReader && uiState.currentScreen == AppScreen.BROWSER) {
        WindowInsets(0, 0, 0, 0)
    } else {
        WindowInsets.safeDrawing
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = safeInsets,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                BackHandler(enabled = uiState.currentScreen != AppScreen.BROWSER) {
                    viewModel.navigateToScreen(AppScreen.BROWSER)
                }

                // Keep BrowserScreen mounted so the WebView session never drops when opening Menus/Tabs/History
                BrowserScreen(
                    uiState = uiState,
                    preferences = readerPreferences,
                    chapterNeighbors = chapterNeighbors,
                    shortcuts = shortcuts,
                    frequentSites = frequentSites,
                    recentHistory = historyEntries,
                    recentSavedPages = allSavedPages,
                    isActiveScreen = uiState.currentScreen == AppScreen.BROWSER,
                    onUrlInputChange = viewModel::onUrlInputChanged,
                    onClearUrl = viewModel::clearUrlInput,
                    onSubmitUrlOrSearch = { viewModel.navigateToInput() },
                    onHomeSearchSubmit = { viewModel.navigateToInput(it) },
                    onWikipediaSearch = viewModel::searchWikipedia,
                    onOpenUrl = { viewModel.navigateToInput(it) },
                    onAddShortcut = viewModel::addShortcut,
                    onRemoveShortcut = viewModel::deleteShortcut,
                    onOpenSavedOffline = { viewModel.openSavedPageOffline(it) },
                    onOpenSavedPagesScreen = { viewModel.navigateToScreen(AppScreen.SAVED_PAGES) },
                    onOpenHistoryScreen = { viewModel.navigateToScreen(AppScreen.HISTORY) },
                    onOpenTabsScreen = { viewModel.navigateToScreen(AppScreen.TABS) },
                    onOpenMenuSheet = { viewModel.toggleBrowserMenu(true) },
                    onBack = viewModel::goBack,
                    onForward = viewModel::goForward,
                    onReloadOrStop = viewModel::reloadOrStop,
                    onSaveOffline = viewModel::requestSaveOffline,
                    onDismissSaveBanner = viewModel::dismissSaveBanner,
                    onHome = viewModel::openHomePage,
                    onExitOfflineToLive = viewModel::exitOfflineArchiveToLive,
                    onPrevChapter = viewModel::openPreviousOfflineChapter,
                    onNextChapter = viewModel::openNextOfflineChapter,
                    onToggleImmersiveReader = viewModel::toggleImmersiveReader,
                    onToggleQuickSheet = viewModel::toggleReaderQuickSheet,
                    onTextZoomChange = viewModel::setTextZoom,
                    onLineHeightChange = viewModel::setReaderLineHeight,
                    onSideMarginChange = viewModel::setReaderSideMargin,
                    onReaderDarkTintChange = viewModel::setReaderDarkTint,
                    onOfflineOnlyChange = viewModel::setOfflineOnlyMode,
                    onCommandConsumed = viewModel::onCommandConsumed,
                    onPageStarted = viewModel::onWebPageStarted,
                    onProgressChanged = viewModel::onWebProgressChanged,
                    onTitleReceived = viewModel::onWebTitleReceived,
                    onPageFinished = viewModel::onWebPageFinished,
                    onNavStateChanged = viewModel::onNavigationStateChanged,
                    onLoadError = viewModel::onWebLoadError,
                    onArchiveSaved = viewModel::onWebArchiveSaved,
                    onScrollProgressChanged = viewModel::onScrollProgressChanged,
                    onDownloadRequested = viewModel::onDownloadRequested,
                    onExternalLinkRequested = viewModel::onExternalLinkRequested,
                    novelSession = novelModeState.session,
                    onOpenNovelModePanel = viewModel::openNovelModePanel,
                    onPauseNovelMode = viewModel::pauseNovelMode,
                    onResumeNovelMode = { runWithNotificationPermission { viewModel.resumeNovelMode() } },
                    onNovelPageInspected = viewModel::onNovelPageInspected,
                    onNextChapterClicked = viewModel::onNextChapterClicked,
                    onPageSnapshotCaptured = viewModel::onPageSnapshotCaptured,
                    isPickingNextArrow = novelModeState.isPickingNextArrow,
                    onCancelPickNextArrow = viewModel::cancelPickNextArrow,
                    onNextArrowPicked = viewModel::onNextArrowPicked,
                    onSuggestionSelected = viewModel::onSuggestionSelected,
                    onReaderScrollModeChange = viewModel::setReaderScrollMode,
                    onWebDarkModeChange = viewModel::setWebDarkMode,
                    onLiveReaderModeChange = viewModel::setLiveReaderModeEnabled,
                    onExitImmersiveReader = viewModel::exitImmersiveReader,
                    onWebsitePermissionRequest = { req ->
                        pendingWebPermission?.deny()
                        pendingWebPermission = req
                    },
                    onShowFileChooserRequest = { callback, params ->
                        pendingFileChooserCallback?.onReceiveValue(null)
                        pendingFileChooserCallback = callback
                        val mimeTypes = params?.acceptTypes
                            ?.filter { it.isNotBlank() }
                            ?.toTypedArray()
                            ?.takeIf { it.isNotEmpty() }
                            ?: arrayOf("*/*")
                        runCatching { fileChooserLauncher.launch(mimeTypes) }
                            .onFailure {
                                callback.onReceiveValue(null)
                                pendingFileChooserCallback = null
                            }
                            .isSuccess
                    },
                    onExpandAddressBar = { viewModel.setAddressBarFocused(true) },
                    onFindQueryChange = viewModel::onFindQueryChange,
                    onFindPrevMatch = { viewModel.findNextMatch(forward = false) },
                    onFindNextMatch = { viewModel.findNextMatch(forward = true) },
                    onCloseFindInPage = { viewModel.toggleFindInPage(false) },
                    onFindMatchesUpdated = viewModel::onFindMatchesUpdated,
                    onAdTrackerBlocked = viewModel::onAdTrackerBlocked,
                    onReaderThemeModeChange = viewModel::setReaderThemeMode,
                    onAutoNextChapterChange = viewModel::setAutoNextChapter,
                    onOpenChapterToc = { viewModel.showChapterTocSheet(true) },
                    onOpenReaderNotes = { viewModel.showReaderNotesSheet(true) },
                )

                when (uiState.currentScreen) {
                    AppScreen.BROWSER -> Unit
                    AppScreen.TABS -> Surface(Modifier.fillMaxSize()) {
                        TabsScreen(
                            tabs = uiState.tabs,
                            activeTabId = uiState.activeTabId,
                            onBackToBrowser = { viewModel.navigateToScreen(AppScreen.BROWSER) },
                            onSelectTab = viewModel::switchToTab,
                            onCloseTab = viewModel::closeTab,
                            onNewTab = { viewModel.openNewTab(isIncognito = false) },
                            onNewPrivateTab = { viewModel.openNewTab(isIncognito = true) },
                            onCloseAllTabs = viewModel::closeAllTabs,
                        )
                    }
                    AppScreen.SAVED_PAGES -> Surface(Modifier.fillMaxSize()) {
                        LibraryScreen(
                            allPages = allSavedPages,
                            filteredPages = filteredSavedPages,
                            searchQuery = uiState.librarySearchQuery,
                            activeFilter = uiState.libraryFilter,
                            sortMode = readerPreferences.librarySortMode,
                            onBack = { viewModel.navigateToScreen(AppScreen.BROWSER) },
                            onSearchQueryChange = viewModel::setLibrarySearchQuery,
                            onFilterSelected = viewModel::setLibraryFilter,
                            onSortModeSelected = viewModel::setLibrarySortMode,
                            onOpenOffline = { viewModel.openSavedPageOffline(it) },
                            onOpenLive = viewModel::openSavedPageLive,
                            onToggleBookmark = viewModel::toggleSavedPageBookmark,
                            onRenameConfirmed = viewModel::renameSavedPage,
                            onDeleteConfirmed = viewModel::deleteSavedPage,
                            onDeleteSelectedConfirmed = viewModel::deleteSavedPages,
                        )
                    }
                    AppScreen.BOOKMARKS -> Surface(Modifier.fillMaxSize()) {
                        BookmarksScreen(
                            bookmarks = filteredBookmarks,
                            searchQuery = uiState.bookmarkSearchQuery,
                            onSearchQueryChange = viewModel::setBookmarkSearchQuery,
                            onBack = { viewModel.navigateToScreen(AppScreen.BROWSER) },
                            onOpenBookmark = { viewModel.navigateToInput(it) },
                            onUpdateBookmark = viewModel::updateBookmark,
                            onDeleteBookmark = viewModel::deleteBookmark,
                        )
                    }
                    AppScreen.HISTORY -> Surface(Modifier.fillMaxSize()) {
                        HistoryScreen(
                            entries = filteredHistory,
                            searchQuery = uiState.historySearchQuery,
                            onSearchQueryChange = viewModel::setHistorySearchQuery,
                            onBack = { viewModel.navigateToScreen(AppScreen.BROWSER) },
                            onOpenUrl = { viewModel.navigateToInput(it) },
                            onDeleteItem = viewModel::deleteHistoryItem,
                            onClearAll = viewModel::clearAllHistory,
                        )
                    }
                    AppScreen.DOWNLOADS -> Surface(Modifier.fillMaxSize()) {
                        DownloadsScreen(
                            downloads = downloads,
                            onBack = { viewModel.navigateToScreen(AppScreen.BROWSER) },
                            onDeleteDownload = viewModel::deleteDownload,
                            onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
                            novelQueue = novelQueue,
                            onEnqueueNovel = { title, url, limit ->
                                runWithNotificationPermission { viewModel.enqueueBackgroundNovel(title, url, limit) }
                            },
                            onPauseQueueItem = viewModel::pauseQueueItem,
                            onResumeQueueItem = { id -> runWithNotificationPermission { viewModel.resumeQueueItem(id) } },
                            onRetryQueueItem = { id -> runWithNotificationPermission { viewModel.retryQueueItem(id) } },
                            onCancelQueueItem = viewModel::cancelQueueItem,
                            onPauseAllQueue = viewModel::pauseAllQueueItems,
                            onResumeAllQueue = { runWithNotificationPermission { viewModel.resumeAllQueueItems() } },
                            onRetryFailedQueue = { runWithNotificationPermission { viewModel.retryFailedQueueItems() } },
                            onClearCompletedQueue = viewModel::clearCompletedQueueItems,
                        )
                    }
                    AppScreen.MUSIC_DISCOVERY -> Surface(Modifier.fillMaxSize()) {
                        MusicDiscoveryScreen(
                            isOnline = uiState.isOnline,
                            onBack = { viewModel.navigateToScreen(AppScreen.BROWSER) },
                            onOpenUrlInBrowser = { url -> viewModel.navigateToInput(url) },
                        )
                    }
                    AppScreen.WEBSITE_PERMISSIONS -> Surface(Modifier.fillMaxSize()) {
                        WebsitePermissionsScreen(
                            entries = sitePermissions,
                            onBack = { viewModel.navigateToScreen(AppScreen.SETTINGS) },
                            onRevoke = viewModel::revokeSitePermission,
                            onClearAll = viewModel::clearAllSitePermissions,
                        )
                    }
                    AppScreen.SETTINGS -> Surface(Modifier.fillMaxSize()) {
                        SettingsScreen(
                            preferences = readerPreferences,
                            savedPages = allSavedPages,
                            onBack = { viewModel.navigateToScreen(AppScreen.BROWSER) },
                            onSearchEngineChange = viewModel::setSearchEngine,
                            onThemeModeChange = viewModel::setThemeMode,
                            onDesktopModeChange = viewModel::setDesktopModeDefault,
                            onTextZoomChange = viewModel::setTextZoom,
                            onLineHeightChange = viewModel::setReaderLineHeight,
                            onSideMarginChange = viewModel::setReaderSideMargin,
                            onReaderDarkTintChange = viewModel::setReaderDarkTint,
                            onJavaScriptChange = viewModel::setJavaScriptEnabled,
                            onLoadImagesChange = viewModel::setLoadImagesAutomatically,
                            onOfflineOnlyChange = viewModel::setOfflineOnlyMode,
                            onBlockThirdPartyCookiesChange = viewModel::setBlockThirdPartyCookies,
                            onAllowGeolocationChange = viewModel::setAllowGeolocation,
                            onConfirmExternalLinksChange = viewModel::setConfirmExternalLinks,
                            onDownloadNotificationsChange = viewModel::setShowDownloadNotifications,
                            onDefaultHomeUrlSave = viewModel::setDefaultHomeUrl,
                            onOpenSavedPages = { viewModel.navigateToScreen(AppScreen.SAVED_PAGES) },
                            onClearHistory = viewModel::clearAllHistory,
                            onClearCookies = viewModel::clearCookiesAndSiteData,
                            onClearCache = viewModel::clearBrowserCache,
                            networkStatus = uiState.networkStatus,
                            sitePermissionsCount = sitePermissions.size,
                            onNetworkModeChange = viewModel::setNetworkMode,
                            onReaderScrollModeChange = viewModel::setReaderScrollMode,
                            onWebDarkModeChange = viewModel::setWebDarkMode,
                            onSafeBrowsingChange = viewModel::setSafeBrowsingEnabled,
                            onSearchSuggestionsChange = viewModel::setSearchSuggestionsEnabled,
                            onRestoreTabsChange = viewModel::setRestoreTabsOnStart,
                            onLiveReaderModeChange = viewModel::setLiveReaderModeEnabled,
                            onOpenWebsitePermissions = { viewModel.navigateToScreen(AppScreen.WEBSITE_PERMISSIONS) },
                            onReaderThemeModeChange = viewModel::setReaderThemeMode,
                            onAutoNextChapterChange = viewModel::setAutoNextChapter,
                            onAdBlockChange = viewModel::setAdBlockEnabled,
                            onResetDataSaverStats = viewModel::resetDataSaverStats,
                            onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
                        )
                    }
                }
            }
        }

        // Smooth Official Launch Screen (plays briefly on startup, zero fake blocking delay)
        AnimatedVisibility(
            visible = showSplash,
            exit = fadeOut(),
        ) {
            MubasheerSplashScreen(onFinished = { showSplash = false })
        }
    }

    if (uiState.showBrowserMenu) {
        val activeTab = uiState.activeTab
        BrowserMenuSheet(
            canSaveOffline = !activeTab.showHome && !activeTab.isViewingOfflineArchive && !uiState.isSavingArchive,
            isBookmarked = uiState.isCurrentUrlBookmarked,
            isDesktopMode = activeTab.isDesktopMode,
            savedPageCount = allSavedPages.size,
            onDismiss = { viewModel.toggleBrowserMenu(false) },
            onSaveOffline = viewModel::requestSaveOffline,
            onToggleBookmark = viewModel::toggleCurrentPageBookmark,
            onToggleDesktopMode = viewModel::toggleDesktopModeForActiveTab,
            onNewTab = { viewModel.openNewTab(isIncognito = false) },
            onNewPrivateTab = { viewModel.openNewTab(isIncognito = true) },
            onOpenSavedPages = { viewModel.navigateToScreen(AppScreen.SAVED_PAGES) },
            onOpenNovelMode = viewModel::openNovelModePanel,
            novelModeBadge = when (novelModeState.session.state) {
                NovelAutomationState.RUNNING -> "${novelModeState.session.savedCount}/${novelModeState.session.targetLimit}"
                NovelAutomationState.PAUSED -> "Paused"
                NovelAutomationState.FAILED, NovelAutomationState.ERROR -> "Failed"
                else -> null
            },
            onOpenMusicDiscovery = { viewModel.navigateToScreen(AppScreen.MUSIC_DISCOVERY) },
            onOpenBookmarks = { viewModel.navigateToScreen(AppScreen.BOOKMARKS) },
            onOpenHistory = { viewModel.navigateToScreen(AppScreen.HISTORY) },
            onOpenDownloads = { viewModel.navigateToScreen(AppScreen.DOWNLOADS) },
            onOpenReaderSettings = { viewModel.toggleReaderQuickSheet(true) },
            onOpenSettings = { viewModel.navigateToScreen(AppScreen.SETTINGS) },
            canRestoreClosedTab = uiState.recentlyClosedTabs.isNotEmpty(),
            onRestoreClosedTab = {
                viewModel.toggleBrowserMenu(false)
                viewModel.restoreLastClosedTab()
            },
            onFindInPage = { viewModel.toggleFindInPage(true) },
            onSaveAsPdf = viewModel::saveCurrentPageAsPdf,
            onTranslatePage = viewModel::translateCurrentPage,
            onSharePage = {
                viewModel.toggleBrowserMenu(false)
                val target = activeTab.url.ifBlank { activeTab.activeOfflinePage?.originalUrl.orEmpty() }
                if (target.isNotBlank()) {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, activeTab.title)
                        putExtra(Intent.EXTRA_TEXT, target)
                    }
                    runCatching { context.startActivity(Intent.createChooser(shareIntent, "Share page")) }
                }
            },
        )
    }

    if (uiState.isAddressBarFocused) {
        SmartAddressBarOverlay(
            initialQuery = uiState.activeTab.urlInput,
            searchEngine = readerPreferences.searchEngine,
            isIncognito = uiState.activeTab.isIncognito,
            onlineSuggestionsEnabled = readerPreferences.searchSuggestionsEnabled,
            suggestions = uiState.searchSuggestions,
            onQueryChange = viewModel::onUrlInputChanged,
            onSubmit = { q ->
                viewModel.setAddressBarFocused(false)
                viewModel.navigateToInput(q)
            },
            onSelectSuggestion = { item ->
                viewModel.setAddressBarFocused(false)
                viewModel.onSuggestionSelected(item)
            },
            onToggleOnlineSuggestions = viewModel::setSearchSuggestionsEnabled,
            onDismiss = { viewModel.setAddressBarFocused(false) },
        )
    }

    if (uiState.showChapterTocSheet) {
        val currentPage = uiState.activeTab.activeOfflinePage
        val novelKey = currentPage?.let { NovelIdentity.resolveNovelKey(it) }.orEmpty()
        val chapters = allSavedPages.filter { NovelIdentity.resolveNovelKey(it) == novelKey }
            .sortedWith(compareBy({ NovelIdentity.resolveChapterNumberDecimal(it) ?: Double.MAX_VALUE }, { it.id }))
        ChapterTocSheet(
            novelTitle = currentPage?.novelTag?.ifBlank { NovelIdentity.extractNovelName("", currentPage.title, currentPage.originalUrl) }.orEmpty(),
            chapters = chapters,
            currentPageId = currentPage?.id ?: -1L,
            lastReadPageId = lastReadByNovel[novelKey],
            onSelectChapter = { ch ->
                viewModel.showChapterTocSheet(false)
                viewModel.openSavedPageOffline(ch)
            },
            onDismiss = { viewModel.showChapterTocSheet(false) },
        )
    }

    if (uiState.showReaderNotesSheet) {
        val currentPage = uiState.activeTab.activeOfflinePage
        val notesForChapter = readerNotes.filter { it.pageId == (currentPage?.id ?: -1L) }
        ReaderNotesSheet(
            chapterTitle = currentPage?.title.orEmpty().ifBlank { "Current Chapter" },
            notes = notesForChapter,
            onAddNote = viewModel::addReaderNote,
            onDeleteNote = viewModel::deleteReaderNote,
            onDismiss = { viewModel.showReaderNotesSheet(false) },
        )
    }

    if (novelModeState.showPanel) {
        val activeTab = uiState.activeTab
        NovelModeSheet(
            state = novelModeState,
            isLiveWebPage = !activeTab.showHome && !activeTab.isViewingOfflineArchive &&
                (activeTab.url.startsWith("http://") || activeTab.url.startsWith("https://")),
            onDismiss = viewModel::dismissNovelModePanel,
            onRescan = viewModel::inspectActivePageForNovelMode,
            onPresetSelected = viewModel::selectNovelModePresetLimit,
            onCustomLimitChanged = viewModel::updateNovelModeCustomLimit,
            onStart = { runWithNotificationPermission { viewModel.startNovelMode(skipConfirmation = false) } },
            onConfirmStartAnyway = { runWithNotificationPermission { viewModel.startNovelMode(skipConfirmation = true) } },
            onPause = viewModel::pauseNovelMode,
            onResume = { runWithNotificationPermission { viewModel.resumeNovelMode() } },
            onStop = viewModel::stopNovelMode,
            onPickNextArrow = viewModel::beginPickNextArrow,
            onClearLearnedArrow = viewModel::clearLearnedArrowForActiveSite,
        )
    }

    uiState.safeBrowsingWarning?.let { warning ->
        SafeBrowsingWarningScreen(
            warning = warning,
            onReturnToSafety = viewModel::returnToSafetyFromWarning,
            onContinueAnyway = viewModel::continuePastSafeBrowsingWarning,
            onReportSuspicious = viewModel::reportSuspiciousWebsite,
        )
    }

    pendingWebPermission?.let { req ->
        val origin = req.origin?.toString().orEmpty().ifBlank { "This website" }
        val wantsCamera = req.resources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)
        val wantsMic = req.resources.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)
        val requestedLabel = buildList {
            if (wantsCamera) add("Camera")
            if (wantsMic) add("Microphone")
        }.joinToString(" and ").ifBlank { "Device media" }

        AlertDialog(
            onDismissRequest = {
                req.deny()
                pendingWebPermission = null
            },
            title = { Text("Allow $requestedLabel?") },
            text = { Text("$origin wants to use your $requestedLabel. Permission is never granted automatically.") },
            confirmButton = {
                Button(onClick = {
                    val androidPerms = buildList {
                        if (wantsCamera) {
                            viewModel.setSitePermissionDecision(origin, SitePermissionType.CAMERA, SitePermissionDecision.ALLOW)
                            add(Manifest.permission.CAMERA)
                        }
                        if (wantsMic) {
                            viewModel.setSitePermissionDecision(origin, SitePermissionType.MICROPHONE, SitePermissionDecision.ALLOW)
                            add(Manifest.permission.RECORD_AUDIO)
                        }
                    }
                    val missing = androidPerms.filter {
                        ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
                    }
                    if (missing.isEmpty()) {
                        runCatching { req.grant(req.resources) }.onFailure { req.deny() }
                        pendingWebPermission = null
                    } else {
                        webRuntimePermissionLauncher.launch(missing.toTypedArray())
                    }
                }) { Text("Allow") }
            },
            dismissButton = {
                TextButton(onClick = {
                    if (wantsCamera) {
                        viewModel.setSitePermissionDecision(origin, SitePermissionType.CAMERA, SitePermissionDecision.DENY)
                    }
                    if (wantsMic) {
                        viewModel.setSitePermissionDecision(origin, SitePermissionType.MICROPHONE, SitePermissionDecision.DENY)
                    }
                    req.deny()
                    pendingWebPermission = null
                }) {
                    Text("Block")
                }
            },
        )
    }

    uiState.pendingExternalUrl?.let { externalUrl ->
        AlertDialog(
            onDismissRequest = viewModel::dismissExternalLinkPrompt,
            title = { Text("Open external app?") },
            text = { Text("This link wants to leave Mubasheer Browser:\n$externalUrl") },
            confirmButton = {
                Button(onClick = {
                    viewModel.dismissExternalLinkPrompt()
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(externalUrl)))
                    }
                }) { Text("Open") }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissExternalLinkPrompt) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}
