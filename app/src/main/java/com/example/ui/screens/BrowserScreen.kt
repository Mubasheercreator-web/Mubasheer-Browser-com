package com.example.ui.screens

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.example.R
import com.example.data.CapturedPageSnapshot
import com.example.data.ChapterNeighbors
import com.example.data.HistoryEntity
import com.example.data.ReaderPreferences
import com.example.data.SavedPageEntity
import com.example.data.ShortcutEntity
import com.example.novel.NovelAutomationSession
import com.example.novel.NovelAutomationState
import com.example.novel.NovelDetectionResult
import com.example.ui.BrowserUiState
import com.example.ui.components.MubasheerBottomToolbar
import com.example.ui.components.MubasheerOmniboxBar
import com.example.ui.components.MubasheerWebView
import com.example.ui.components.NovelModeStatusStrip
import com.example.ui.components.OfflineChapterBar
import com.example.ui.components.SaveStatusTopBanner
import android.net.Uri
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import com.example.data.ReaderScrollMode
import com.example.data.ReaderThemeMode
import com.example.data.SearchSuggestionItem
import com.example.data.SuggestionSource
import com.example.ui.components.FindInPageBar
import com.example.ui.theme.NovelReaderBg
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.TrendingUp
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(
    uiState: BrowserUiState,
    preferences: ReaderPreferences,
    chapterNeighbors: ChapterNeighbors,
    shortcuts: List<ShortcutEntity>,
    frequentSites: List<HistoryEntity>,
    recentHistory: List<HistoryEntity>,
    recentSavedPages: List<SavedPageEntity>,
    isActiveScreen: Boolean,
    onUrlInputChange: (String) -> Unit,
    onClearUrl: () -> Unit,
    onSubmitUrlOrSearch: () -> Unit,
    onHomeSearchSubmit: (String) -> Unit,
    onWikipediaSearch: (String) -> Unit,
    onOpenUrl: (String) -> Unit,
    onAddShortcut: (String, String) -> Unit,
    onRemoveShortcut: (Long) -> Unit,
    onOpenSavedOffline: (SavedPageEntity) -> Unit,
    onOpenSavedPagesScreen: () -> Unit,
    onOpenHistoryScreen: () -> Unit,
    onOpenTabsScreen: () -> Unit,
    onOpenMenuSheet: () -> Unit,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onReloadOrStop: () -> Unit,
    onSaveOffline: () -> Unit,
    onDismissSaveBanner: () -> Unit,
    onHome: () -> Unit,
    onExitOfflineToLive: () -> Unit,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onToggleImmersiveReader: () -> Unit,
    onToggleQuickSheet: (Boolean) -> Unit,
    onTextZoomChange: (Int) -> Unit,
    onLineHeightChange: (Int) -> Unit,
    onSideMarginChange: (Int) -> Unit,
    onReaderDarkTintChange: (Boolean) -> Unit,
    onOfflineOnlyChange: (Boolean) -> Unit,
    onCommandConsumed: (Long) -> Unit,
    onPageStarted: (String) -> Unit,
    onProgressChanged: (Int) -> Unit,
    onTitleReceived: (String) -> Unit,
    onPageFinished: (String, String, Boolean, Boolean) -> Unit,
    onNavStateChanged: (Boolean, Boolean) -> Unit,
    onLoadError: (String) -> Unit,
    onArchiveSaved: (String?) -> Unit,
    onScrollProgressChanged: (Float) -> Unit,
    onDownloadRequested: (String, String, String, String) -> Unit,
    onExternalLinkRequested: (String) -> Unit,
    novelSession: NovelAutomationSession = NovelAutomationSession(),
    onOpenNovelModePanel: () -> Unit = {},
    onPauseNovelMode: () -> Unit = {},
    onResumeNovelMode: () -> Unit = {},
    onNovelPageInspected: (NovelDetectionResult) -> Unit = {},
    onNextChapterClicked: (String) -> Unit = {},
    onPageSnapshotCaptured: (CapturedPageSnapshot?) -> Unit = {},
    isPickingNextArrow: Boolean = false,
    onCancelPickNextArrow: () -> Unit = {},
    onNextArrowPicked: (selector: String, xPercent: Float, yPercent: Float) -> Unit = { _, _, _ -> },
    onSuggestionSelected: (SearchSuggestionItem) -> Unit = {},
    onReaderScrollModeChange: (ReaderScrollMode) -> Unit = {},
    onWebDarkModeChange: (Boolean) -> Unit = {},
    onLiveReaderModeChange: (Boolean) -> Unit = {},
    onExitImmersiveReader: () -> Unit = {},
    onWebsitePermissionRequest: (PermissionRequest) -> Unit = { it.deny() },
    onShowFileChooserRequest: (ValueCallback<Array<Uri>>, WebChromeClient.FileChooserParams?) -> Boolean = { _, _ -> false },
    onExpandAddressBar: (() -> Unit)? = null,
    onFindQueryChange: (String) -> Unit = {},
    onFindPrevMatch: () -> Unit = {},
    onFindNextMatch: () -> Unit = {},
    onCloseFindInPage: () -> Unit = {},
    onFindMatchesUpdated: (activeOrdinal: Int, totalMatches: Int) -> Unit = { _, _ -> },
    onAdTrackerBlocked: () -> Unit = {},
    onReaderThemeModeChange: (ReaderThemeMode) -> Unit = {},
    onAutoNextChapterChange: (Boolean) -> Unit = {},
    onOpenChapterToc: () -> Unit = {},
    onOpenReaderNotes: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val tab = uiState.activeTab
    val hideSystemBars = isActiveScreen && uiState.isImmersiveReader
    val view = LocalView.current

    // Proper Android Immersive Mode (hides status bar & navigation bar when reading offline chapters)
    LaunchedEffect(hideSystemBars) {
        val window = (view.context as? Activity)?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, view)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (hideSystemBars) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, view).show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    BackHandler(enabled = isActiveScreen && (!tab.showHome || uiState.isImmersiveReader)) {
        onBack()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(
                if (tab.isViewingOfflineArchive && preferences.readerDarkTint) NovelReaderBg
                else MaterialTheme.colorScheme.background,
            ),
    ) {
        // Sleek single-row omnibox (hidden on homepage where main search bar shines & in immersive reader)
        AnimatedVisibility(
            visible = !tab.showHome && !uiState.isImmersiveReader,
            enter = expandVertically(),
            exit = shrinkVertically(),
        ) {
            MubasheerOmniboxBar(
                urlInput = tab.urlInput,
                activeUrl = tab.url,
                isIncognito = tab.isIncognito,
                isOfflineArchive = tab.isViewingOfflineArchive,
                isLoading = tab.isLoading,
                loadProgress = tab.loadProgress,
                searchEngine = preferences.searchEngine,
                isSavingArchive = uiState.isSavingArchive,
                onUrlChange = onUrlInputChange,
                onClearUrl = onClearUrl,
                onSubmit = onSubmitUrlOrSearch,
                onReloadOrStop = onReloadOrStop,
                onSaveOffline = onSaveOffline,
                onExitOfflineToLive = onExitOfflineToLive,
                onExpandAddressBar = onExpandAddressBar,
            )
        }

        // Docked Find-in-Page bar
        AnimatedVisibility(
            visible = uiState.showFindInPage && !tab.showHome,
            enter = expandVertically(),
            exit = shrinkVertically(),
        ) {
            FindInPageBar(
                query = uiState.findInPageQuery,
                activeIndex = uiState.findMatchIndex,
                totalMatches = uiState.findMatchTotal,
                onQueryChange = onFindQueryChange,
                onPrevMatch = onFindPrevMatch,
                onNextMatch = onFindNextMatch,
                onClose = onCloseFindInPage,
            )
        }

        // Smart debounced search suggestions dropdown (never blocks when empty or Data Saver)
        AnimatedVisibility(
            visible = !tab.showHome && !uiState.isImmersiveReader &&
                uiState.showSearchSuggestions && uiState.searchSuggestions.isNotEmpty(),
            enter = expandVertically(),
            exit = shrinkVertically(),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 4.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("search_suggestions_dropdown"),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    uiState.searchSuggestions.take(6).forEach { suggestion ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .clickable { onSuggestionSelected(suggestion) }
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = when (suggestion.source) {
                                    SuggestionSource.HISTORY -> Icons.Filled.History
                                    SuggestionSource.BOOKMARK -> Icons.Filled.Bookmark
                                    SuggestionSource.FREQUENT -> Icons.Filled.TrendingUp
                                    SuggestionSource.URL -> Icons.Filled.Public
                                    SuggestionSource.ONLINE -> Icons.Filled.Search
                                },
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = suggestion.text,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (suggestion.subtitle.isNotBlank()) {
                                    Text(
                                        text = suggestion.subtitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                    }
                }
            }
        }

        // Non-overlapping top notification banner for offline saving status
        AnimatedVisibility(
            visible = uiState.saveBanner != null,
            enter = expandVertically(),
            exit = shrinkVertically(),
        ) {
            uiState.saveBanner?.let { banner ->
                SaveStatusTopBanner(
                    banner = banner,
                    onDismiss = onDismissSaveBanner,
                )
            }
        }

        // Compact non-overlapping status strip when AI Novel Mode is active or paused
        AnimatedVisibility(
            visible = novelSession.state == NovelAutomationState.RUNNING ||
                novelSession.state == NovelAutomationState.PAUSED ||
                novelSession.state == NovelAutomationState.FAILED ||
                novelSession.state == NovelAutomationState.ERROR,
            enter = expandVertically(),
            exit = shrinkVertically(),
        ) {
            NovelModeStatusStrip(
                session = novelSession,
                onOpenPanel = onOpenNovelModePanel,
                onPause = onPauseNovelMode,
                onResume = onResumeNovelMode,
            )
        }

        // Top instruction banner when user is tapping the site's Next (>) icon to calibrate AI Novel Mode
        AnimatedVisibility(
            visible = isPickingNextArrow,
            enter = expandVertically(),
            exit = shrinkVertically(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Tap the Next (>) icon on the novel page — AI Novel Mode will remember it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(
                    onClick = onCancelPickNextArrow,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.height(48.dp),
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        }

        // Main browsing & reading canvas (maximum screen height!)
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            MubasheerWebView(
                preferences = preferences,
                isViewingOfflineArchive = tab.isViewingOfflineArchive,
                isDesktopMode = tab.isDesktopMode,
                isIncognito = tab.isIncognito,
                pendingCommand = uiState.pendingCommand,
                onCommandConsumed = onCommandConsumed,
                onPageStarted = onPageStarted,
                onProgressChanged = onProgressChanged,
                onTitleReceived = onTitleReceived,
                onPageFinished = onPageFinished,
                onNavigationStateChanged = onNavStateChanged,
                onLoadError = onLoadError,
                onArchiveSaved = onArchiveSaved,
                onScrollProgressChanged = onScrollProgressChanged,
                onDownloadRequested = onDownloadRequested,
                onExternalLinkRequested = onExternalLinkRequested,
                onReaderSurfaceTapped = onToggleImmersiveReader,
                keepWebViewActive = novelSession.state == NovelAutomationState.RUNNING,
                isPickingNextArrow = isPickingNextArrow,
                onNextArrowPicked = onNextArrowPicked,
                onNovelPageInspected = onNovelPageInspected,
                onNextChapterClicked = onNextChapterClicked,
                onPageSnapshotCaptured = onPageSnapshotCaptured,
                networkStatus = uiState.networkStatus,
                onPrevChapterRequested = onPrevChapter,
                onNextChapterRequested = onNextChapter,
                onWebsitePermissionRequest = onWebsitePermissionRequest,
                onShowFileChooserRequest = onShowFileChooserRequest,
                onFindMatchesUpdated = onFindMatchesUpdated,
                onAdTrackerBlocked = onAdTrackerBlocked,
                modifier = Modifier.fillMaxSize(),
            )

            // Subtle floating pill to exit full-screen immersive reading easily
            if (uiState.isImmersiveReader && !tab.showHome) {
                Surface(
                    onClick = onExitImmersiveReader,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f),
                    shadowElevation = 4.dp,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(14.dp)
                        .testTag("exit_immersive_button"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.FullscreenExit,
                            contentDescription = "Exit full screen",
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Exit",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            if (tab.showHome) {
                BrowserHomeScreen(
                    searchEngine = preferences.searchEngine,
                    isIncognito = tab.isIncognito,
                    shortcuts = shortcuts,
                    frequentSites = frequentSites,
                    recentHistory = recentHistory,
                    recentSavedPages = recentSavedPages,
                    onSearchSubmit = onHomeSearchSubmit,
                    onWikipediaSearch = onWikipediaSearch,
                    onOpenUrl = onOpenUrl,
                    onAddShortcut = onAddShortcut,
                    onRemoveShortcut = onRemoveShortcut,
                    onOpenSavedOffline = onOpenSavedOffline,
                    onOpenSavedPagesTab = onOpenSavedPagesScreen,
                    onOpenHistoryTab = onOpenHistoryScreen,
                )
            } else if (tab.lastErrorMessage != null && !tab.isViewingOfflineArchive) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(Icons.Filled.CloudOff, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(56.dp))
                    Spacer(modifier = Modifier.height(14.dp))
                    Text("Page could not load", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(tab.lastErrorMessage, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(modifier = Modifier.height(20.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = onReloadOrStop, shape = RoundedCornerShape(12.dp), modifier = Modifier.height(48.dp)) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.action_reload))
                        }
                        Button(
                            onClick = onOpenSavedPagesScreen,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary),
                            modifier = Modifier.height(48.dp),
                        ) {
                            Icon(Icons.Filled.LibraryBooks, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.action_saved_pages))
                        }
                    }
                }
            }
        }

        // Slim Offline Novel Reader Chapter Navigation (only when reading an offline chapter & NOT immersive)
        AnimatedVisibility(
            visible = tab.isViewingOfflineArchive && !tab.showHome && !uiState.isImmersiveReader,
            enter = expandVertically(),
            exit = shrinkVertically(),
        ) {
            OfflineChapterBar(
                neighbors = chapterNeighbors,
                warmDarkReader = preferences.readerDarkTint,
                onPrevious = onPrevChapter,
                onNext = onNextChapter,
                onOpenReaderSettings = { onToggleQuickSheet(true) },
            )
        }

        // Single sleek bottom browser bar (hidden in immersive reader mode!)
        AnimatedVisibility(
            visible = !uiState.isImmersiveReader,
            enter = expandVertically(),
            exit = shrinkVertically(),
        ) {
            MubasheerBottomToolbar(
                canGoBack = tab.canGoBack,
                canGoForward = tab.canGoForward,
                isHome = tab.showHome,
                openTabCount = uiState.tabs.size,
                isIncognito = tab.isIncognito,
                onBack = onBack,
                onForward = onForward,
                onHome = onHome,
                onTabs = onOpenTabsScreen,
                onMenu = onOpenMenuSheet,
            )
        }
    }

    if (uiState.showReaderQuickSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { onToggleQuickSheet(false) },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(stringResource(R.string.action_reader_mode), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)
                Text(stringResource(R.string.settings_immersive_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                ReaderSliderRow(stringResource(R.string.settings_text_zoom), "${preferences.textZoom}%", preferences.textZoom.toFloat(), 75f..200f) {
                    onTextZoomChange((it / 5f).roundToInt() * 5)
                }
                ReaderSliderRow(stringResource(R.string.settings_line_height), "${preferences.readerLineHeightPercent}%", preferences.readerLineHeightPercent.toFloat(), 120f..220f) {
                    onLineHeightChange((it / 5f).roundToInt() * 5)
                }
                ReaderSliderRow(stringResource(R.string.settings_side_margin), "${preferences.readerSideMarginDp}dp", preferences.readerSideMarginDp.toFloat(), 6f..36f) {
                    onSideMarginChange(it.roundToInt())
                }

                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReaderScrollMode.entries.forEach { mode ->
                        FilterChip(
                            selected = preferences.readerScrollMode == mode,
                            onClick = { onReaderScrollModeChange(mode) },
                            label = { Text(mode.label) },
                            modifier = Modifier.testTag("quick_scroll_mode_${mode.id}"),
                        )
                    }
                }

                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReaderThemeMode.entries.forEach { theme ->
                        FilterChip(
                            selected = preferences.readerThemeMode == theme,
                            onClick = { onReaderThemeModeChange(theme) },
                            label = { Text(theme.label) },
                            modifier = Modifier.testTag("quick_reader_theme_${theme.id}"),
                        )
                    }
                }

                if (tab.isViewingOfflineArchive) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = onOpenChapterToc,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("quick_open_toc_button"),
                        ) {
                            Icon(Icons.Filled.MenuBook, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Chapters TOC")
                        }
                        OutlinedButton(
                            onClick = onOpenReaderNotes,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("quick_open_notes_button"),
                        ) {
                            Icon(Icons.Filled.EditNote, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Notes")
                        }
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(stringResource(R.string.settings_reader_dim), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                        Text(stringResource(R.string.settings_reader_dim_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = preferences.readerDarkTint, onCheckedChange = onReaderDarkTintChange)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text("Auto-advance next chapter", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                        Text("Prompt or open next offline chapter at the end", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = preferences.autoNextChapter, onCheckedChange = onAutoNextChapterChange)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text("Dark mode for websites", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                        Text("Darkens supported live web pages", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = preferences.webDarkMode, onCheckedChange = onWebDarkModeChange)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text("Live article reader mode", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                        Text("Hides sidebars and banners on articles", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = preferences.liveReaderModeEnabled, onCheckedChange = onLiveReaderModeChange)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(stringResource(R.string.settings_offline_only), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                        Text(stringResource(R.string.settings_offline_only_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = preferences.offlineOnlyMode, onCheckedChange = onOfflineOnlyChange)
                }
                Spacer(modifier = Modifier.height(14.dp))
            }
        }
    }
}

@Composable
private fun ReaderSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            Text(valueText, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        Slider(value = value, onValueChange = onChange, valueRange = range)
    }
}
