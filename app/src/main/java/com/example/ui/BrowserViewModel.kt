package com.example.ui

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.data.AppThemeMode
import com.example.data.BookmarkEntity
import com.example.data.BrowserDataRepository
import com.example.data.CapturedPageSnapshot
import com.example.data.ChapterNavigator
import com.example.data.ChapterNeighbors
import com.example.data.DownloadEntity
import com.example.data.HistoryEntity
import com.example.data.LibrarySortMode
import com.example.data.MubasheerDatabase
import com.example.data.NetworkPerformanceMode
import com.example.data.NovelIdentity
import com.example.data.OfflineSnapshotStore
import com.example.data.ReaderPreferences
import com.example.data.ReaderPreferencesRepository
import com.example.data.ReaderScrollMode
import com.example.data.SavedPageEntity
import com.example.data.SavedPageRepository
import com.example.data.SearchEngine
import com.example.data.SearchSuggestionItem
import com.example.data.SearchSuggestionsService
import com.example.data.ShortcutEntity
import com.example.data.SitePermissionDecision
import com.example.data.SitePermissionEntry
import com.example.data.SitePermissionType
import com.example.data.SitePermissionsStore
import com.example.data.TabSessionStore
import com.example.data.AdTrackerBlocker
import com.example.data.ReaderAnnotationsStore
import com.example.data.ReaderNote
import com.example.data.ReaderThemeMode
import com.example.data.network.NetworkMonitor
import com.example.data.network.NetworkStatus
import com.example.novel.NovelQueueItem
import com.example.novel.NovelQueueStatus
import com.example.novel.NovelQueueStore
import com.example.novel.ArchiveSaveOutcome
import com.example.novel.LearnedArrowRule
import com.example.novel.NextControlOutcome
import com.example.novel.NovelAutomationEngine
import com.example.novel.NovelAutomationHost
import com.example.novel.NovelAutomationSession
import com.example.novel.NovelAutomationState
import com.example.novel.NovelDetectionResult
import com.example.novel.NovelModeActionBus
import com.example.novel.NovelModeService
import com.example.novel.NovelModeStore
import com.example.novel.NovelModeUiState
import com.example.novel.NovelNavControl
import com.example.novel.NovelNotificationAction
import com.example.novel.NovelPageInspector
import com.example.novel.NovelRecoverySignalBus
import com.example.novel.NovelRecoveryWorker
import com.example.novel.NovelTimingConfig
import com.example.novel.PageLoadOutcome
import com.example.security.SafeBrowsingResult
import com.example.security.SafeBrowsingService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

class BrowserViewModel(application: Application) : AndroidViewModel(application) {
    private val database = MubasheerDatabase.getInstance(application)
    private val savedPageRepository = SavedPageRepository(application, database.savedPageDao())
    private val browserDataRepository = BrowserDataRepository(
        context = application,
        historyDao = database.historyDao(),
        bookmarkDao = database.bookmarkDao(),
        shortcutDao = database.shortcutDao(),
        downloadDao = database.downloadDao(),
    )
    private val prefsRepository = ReaderPreferencesRepository(application)
    private val snapshotStore = OfflineSnapshotStore(application, savedPageRepository)
    private val novelModeStore = NovelModeStore(application)
    private val novelQueueStore = NovelQueueStore(application)
    private val readerAnnotationsStore = ReaderAnnotationsStore(application)
    private val tabSessionStore = TabSessionStore(application)
    private val sitePermissionsStore = SitePermissionsStore(application)
    private val searchSuggestionsService = SearchSuggestionsService()
    private val safeBrowsingService = SafeBrowsingService()
    private val commandCounter = AtomicLong(1L)

    val novelQueue: StateFlow<List<NovelQueueItem>> = novelQueueStore.queueFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val readerNotes: StateFlow<List<ReaderNote>> = readerAnnotationsStore.notesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val lastReadByNovel: StateFlow<Map<String, Long>> = readerAnnotationsStore.lastReadByNovelFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val sitePermissions: StateFlow<List<SitePermissionEntry>> = sitePermissionsStore.entries
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _uiState = MutableStateFlow(
        BrowserUiState(isOnline = checkInitialConnectivity(application)),
    )
    val uiState: StateFlow<BrowserUiState> = _uiState.asStateFlow()

    private val _novelModeUiState = MutableStateFlow(NovelModeUiState())
    val novelModeUiState: StateFlow<NovelModeUiState> = _novelModeUiState.asStateFlow()

    private val _toastMessages = MutableSharedFlow<String>(extraBufferCapacity = 12)
    val toastMessages: SharedFlow<String> = _toastMessages.asSharedFlow()

    val readerPreferences: StateFlow<ReaderPreferences> = prefsRepository.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ReaderPreferences())

    val allSavedPages: StateFlow<List<SavedPageEntity>> = savedPageRepository.allSavedPages
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val filteredSavedPages: StateFlow<List<SavedPageEntity>> = combine(
        allSavedPages,
        _uiState,
        readerPreferences,
    ) { pages, state, prefs ->
        val query = state.librarySearchQuery.trim().lowercase()
        val filteredByTab = when (state.libraryFilter) {
            LibraryFilter.ALL -> pages
            LibraryFilter.BOOKMARKS -> pages.filter { it.isBookmarked }
            LibraryFilter.RECENT -> pages.sortedByDescending { it.lastReadAtMillis }
        }
        val searched = if (query.isEmpty()) filteredByTab else {
            filteredByTab.filter { p ->
                p.title.lowercase().contains(query) ||
                    p.originalUrl.lowercase().contains(query) ||
                    p.novelTag.lowercase().contains(query) ||
                    p.archiveFileName.lowercase().contains(query)
            }
        }
        NovelIdentity.sortSavedPages(searched, prefs.librarySortMode)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val historyEntries: StateFlow<List<HistoryEntity>> = browserDataRepository.history
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val filteredHistory: StateFlow<List<HistoryEntity>> = combine(
        historyEntries,
        _uiState,
    ) { entries, state ->
        val query = state.historySearchQuery.trim().lowercase()
        if (query.isEmpty()) entries else {
            entries.filter {
                it.title.lowercase().contains(query) || it.url.lowercase().contains(query)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val frequentSites: StateFlow<List<HistoryEntity>> = browserDataRepository.frequentSites
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val bookmarks: StateFlow<List<BookmarkEntity>> = browserDataRepository.bookmarks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val filteredBookmarks: StateFlow<List<BookmarkEntity>> = combine(
        bookmarks,
        _uiState,
    ) { list, state ->
        val query = state.bookmarkSearchQuery.trim().lowercase()
        if (query.isEmpty()) list else {
            list.filter {
                it.title.lowercase().contains(query) ||
                    it.url.lowercase().contains(query) ||
                    it.folder.lowercase().contains(query)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val shortcuts: StateFlow<List<ShortcutEntity>> = browserDataRepository.shortcuts
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val downloads: StateFlow<List<DownloadEntity>> = browserDataRepository.downloads
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val chapterNeighbors: StateFlow<ChapterNeighbors> = combine(
        _uiState,
        allSavedPages,
    ) { state, pages ->
        val activeOffline = state.activeTab.activeOfflinePage
        if (state.activeTab.isViewingOfflineArchive && activeOffline != null) {
            ChapterNavigator.findNeighbors(activeOffline, pages)
        } else {
            ChapterNeighbors()
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ChapterNeighbors())

    private var pendingSaveFile: File? = null
    private var pendingSaveTitle: String = ""
    private var pendingSaveUrl: String = ""
    private var saveBannerDismissJob: Job? = null
    private var lastScrollSaveTimestamp: Long = 0L
    private var hasShownImmersiveHint = false

    private var pendingInspectDeferred: CompletableDeferred<NovelDetectionResult>? = null
    private var pendingClickNextDeferred: CompletableDeferred<String>? = null
    private var pendingSnapshotDeferred: CompletableDeferred<CapturedPageSnapshot?>? = null
    private var pendingArchiveSaveDeferred: CompletableDeferred<String?>? = null
    private var pendingPageLoadDeferred: CompletableDeferred<PageLoadOutcome>? = null
    private var pendingExpectedPreviousUrl: String = ""
    private var saveQueueJob: Job? = null
    private var suggestionsJob: Job? = null

    private val novelAutomationHost = object : NovelAutomationHost {
        override fun isNetworkAvailable(): Boolean = _uiState.value.isOnline

        override suspend fun inspectCurrentPage(): NovelDetectionResult {
            val tab = _uiState.value.activeTab
            if (tab.showHome || tab.isViewingOfflineArchive) {
                return NovelDetectionResult(
                    pageUrl = tab.url,
                    pageTitle = tab.title,
                    detectionNotes = listOf("Open a live novel chapter webpage first."),
                )
            }
            val deferred = CompletableDeferred<NovelDetectionResult>()
            pendingInspectDeferred = deferred
            enqueueCommand(WebViewCommand.InspectNovelPage(nextToken()))
            val rawResult = withTimeoutOrNull(10_000L) { deferred.await() }
                ?: NovelDetectionResult(
                    pageUrl = tab.url,
                    pageTitle = tab.title,
                    detectionNotes = listOf("Timed out inspecting the current webpage."),
                ).also {
                    if (pendingInspectDeferred === deferred) pendingInspectDeferred = null
                }
            return applyLearnedArrowRule(rawResult, tab.url)
        }

        override suspend fun saveAndVerifyChapter(
            novelTitle: String,
            chapterTitle: String,
            url: String,
        ): ArchiveSaveOutcome {
            // 1. Capture clean, self-contained HTML snapshot first (zero network dependency offline!)
            val snapshotDeferred = CompletableDeferred<CapturedPageSnapshot?>()
            pendingSnapshotDeferred = snapshotDeferred
            _uiState.update {
                it.copy(
                    isSavingArchive = true,
                    pendingCommands = it.pendingCommands + WebViewCommand.CapturePageSnapshot(
                        overrideNovelTitle = novelTitle,
                        overrideChapterTitle = chapterTitle,
                        token = nextToken(),
                    ),
                )
            }
            val snapshot = withTimeoutOrNull(10_000L) { snapshotDeferred.await() }
            if (pendingSnapshotDeferred === snapshotDeferred) pendingSnapshotDeferred = null

            if (snapshot != null && snapshot.isReadable) {
                snapshotStore.enqueueJob(snapshot)
                val committed = snapshotStore.commitSnapshot(snapshot)
                _uiState.update { it.copy(isSavingArchive = false) }
                return committed.fold(
                    onSuccess = { record ->
                        val exists = savedPageRepository.archiveExists(record.archiveFileName)
                        ArchiveSaveOutcome.Success(
                            archiveFileName = record.archiveFileName,
                            fileSizeBytes = record.fileSizeBytes,
                            verifiedInArchive = exists,
                        )
                    },
                    onFailure = { err ->
                        ArchiveSaveOutcome.Failure(err.message ?: "Failed to save chapter snapshot.")
                    },
                )
            }

            // 2. Fallback to WebView `.mht` only if JS snapshot extraction returned empty
            val destination = savedPageRepository.createNextArchiveFile("mht")
            val deferred = CompletableDeferred<String?>()
            pendingArchiveSaveDeferred = deferred
            pendingSaveFile = destination
            pendingSaveTitle = chapterTitle
            pendingSaveUrl = url
            _uiState.update {
                it.copy(
                    isSavingArchive = true,
                    pendingCommands = it.pendingCommands + WebViewCommand.SaveOfflineArchive(
                        destinationPath = destination.absolutePath,
                        token = nextToken(),
                    ),
                )
            }
            val savedPath = withTimeoutOrNull(18_000L) { deferred.await() }
            if (pendingArchiveSaveDeferred === deferred) pendingArchiveSaveDeferred = null
            pendingSaveFile = null
            pendingSaveTitle = ""
            pendingSaveUrl = ""
            _uiState.update { it.copy(isSavingArchive = false) }

            val target = when {
                !savedPath.isNullOrBlank() -> File(savedPath)
                destination.exists() && destination.length() > 0L -> destination
                else -> null
            }
            if (target == null || !target.exists() || target.length() <= 0L) {
                return ArchiveSaveOutcome.Failure("Offline file was empty or not written.")
            }

            val record = savedPageRepository.recordSavedArchive(
                file = target,
                pageTitle = chapterTitle,
                originalUrl = url,
                novelTag = novelTitle,
            )
            val existsOnDisk = savedPageRepository.archiveExists(record.archiveFileName)
            val storedRow = savedPageRepository.getAllOrderedBySavedSequence()
                .any { it.id == record.id || it.archiveFileName == record.archiveFileName }

            return ArchiveSaveOutcome.Success(
                archiveFileName = record.archiveFileName,
                fileSizeBytes = target.length(),
                verifiedInArchive = existsOnDisk && storedRow,
            )
        }

        override suspend fun existsInArchive(
            novelTitle: String,
            chapterTitle: String,
            chapterNumber: Int?,
            url: String,
            contentHash: String,
        ): Boolean {
            return savedPageRepository.existsValidChapter(
                novelTitle = novelTitle,
                chapterTitle = chapterTitle,
                chapterNumber = chapterNumber,
                originalUrl = url,
                contentHash = contentHash,
            )
        }

        override suspend fun clickNextControl(control: NovelNavControl): NextControlOutcome {
            val deferred = CompletableDeferred<String>()
            pendingClickNextDeferred = deferred
            enqueueCommand(
                WebViewCommand.ClickNextChapter(
                    control = control,
                    token = nextToken(),
                ),
            )
            val result = withTimeoutOrNull(8_000L) { deferred.await() }
            if (pendingClickNextDeferred === deferred) pendingClickNextDeferred = null
            return when {
                result == "CLICKED" || result == "NAVIGATED" -> NextControlOutcome.Navigated
                result == "NOT_FOUND" -> NextControlOutcome.Unavailable("Next Chapter button was no longer found on the page.")
                result.isNullOrBlank() -> NextControlOutcome.Unavailable("Timed out activating Next Chapter.")
                result.startsWith("ERROR:") -> NextControlOutcome.Unavailable(result.removePrefix("ERROR:"))
                else -> NextControlOutcome.Unavailable("Unable to trigger Next Chapter control.")
            }
        }

        override suspend fun waitForPageLoad(previousUrl: String, timeoutMs: Long): PageLoadOutcome {
            val deferred = CompletableDeferred<PageLoadOutcome>()
            pendingExpectedPreviousUrl = previousUrl
            pendingPageLoadDeferred = deferred
            // Bounded wait that tolerates slower mobile pages while still letting SPA readers poll cleanly
            val bounded = timeoutMs.coerceAtMost(12_000L)
            val outcome = withTimeoutOrNull(bounded) { deferred.await() }
            if (pendingPageLoadDeferred === deferred) {
                pendingPageLoadDeferred = null
                pendingExpectedPreviousUrl = ""
            }
            return outcome ?: PageLoadOutcome.Failed("Checking page content after navigation")
        }

        override suspend fun persistSession(session: NovelAutomationSession) {
            novelModeStore.saveSession(session)
        }

        override fun onForegroundStatusChanged(session: NovelAutomationSession) {
            val app = getApplication<Application>()
            NovelModeService.updateProgress(
                context = app,
                novelTitle = session.novelTitle.ifBlank { "Novel" },
                operation = session.currentOperation,
                savedCount = session.savedCount,
                limit = session.targetLimit,
                isPaused = session.state != NovelAutomationState.RUNNING,
            )
        }

        override fun onForegroundStopped() {
            NovelModeService.stop(getApplication())
            NovelRecoveryWorker.cancel(getApplication())
        }

        override fun onPausedForNetwork() {
            NovelRecoveryWorker.scheduleOnReconnect(getApplication())
        }

        override fun onSessionFinished(session: NovelAutomationSession) {
            viewModelScope.launch { novelModeStore.recordHistoryEntry(session) }
            NovelRecoveryWorker.cancel(getApplication())
        }
    }

    private fun computeNovelTiming(): NovelTimingConfig {
        val status = _uiState.value.networkStatus
        return when (readerPreferences.value.networkMode) {
            NetworkPerformanceMode.FAST_BROWSING -> NovelTimingConfig(
                pageSettleDelayMs = 250L,
                politenessDelayMs = 150L,
                retryDelayMs = 700L,
                loadTimeoutMs = 18_000L,
            )
            NetworkPerformanceMode.BALANCED -> NovelTimingConfig(
                pageSettleDelayMs = 500L,
                politenessDelayMs = 350L,
                retryDelayMs = 1_000L,
                loadTimeoutMs = 20_000L,
            )
            NetworkPerformanceMode.DATA_SAVER -> NovelTimingConfig(
                pageSettleDelayMs = 650L,
                politenessDelayMs = 450L,
                retryDelayMs = 1_200L,
                loadTimeoutMs = 24_000L,
            )
            NetworkPerformanceMode.AUTOMATIC -> if (status.isSlowConnection) {
                NovelTimingConfig(
                    pageSettleDelayMs = 800L,
                    politenessDelayMs = 550L,
                    retryDelayMs = 1_400L,
                    loadTimeoutMs = 25_000L,
                )
            } else {
                NovelTimingConfig(
                    pageSettleDelayMs = 400L,
                    politenessDelayMs = 250L,
                    retryDelayMs = 900L,
                    loadTimeoutMs = 20_000L,
                )
            }
        }
    }

    private val novelAutomationEngine = NovelAutomationEngine(
        host = novelAutomationHost,
        scope = viewModelScope,
        timingProvider = ::computeNovelTiming,
    )

    private val networkMonitor = NetworkMonitor(
        context = application,
        onReconnected = {
            viewModelScope.launch {
                drainSaveQueue()
                val autoResumed = novelAutomationEngine.onNetworkRestored()
                if (autoResumed) {
                    emitMessage("Internet restored — resuming novel download.")
                }
            }
        },
        onConnectionLost = {
            if (novelAutomationEngine.session.value.state == NovelAutomationState.RUNNING) {
                novelAutomationEngine.pause(
                    reason = "Internet connection lost. Will automatically resume when reconnected.",
                    forNetwork = true,
                )
            }
        },
    )

    init {
        networkMonitor.start()
        viewModelScope.launch {
            networkMonitor.status.collect { status ->
                _uiState.update { it.copy(isOnline = status.isOnline, networkStatus = status) }
            }
        }
        viewModelScope.launch {
            NovelRecoverySignalBus.reconnectEvents.collect {
                if (_uiState.value.isOnline) {
                    novelAutomationEngine.onNetworkRestored()
                }
            }
        }
        viewModelScope.launch {
            novelModeStore.historyFlow.collect { history ->
                _novelModeUiState.update { it.copy(downloadHistory = history) }
            }
        }
        viewModelScope.launch {
            browserDataRepository.ensureDefaultShortcuts()
        }
        viewModelScope.launch {
            val importedCount = savedPageRepository.importLegacyArchives()
            savedPageRepository.backfillLegacyIdentities()
            if (importedCount > 0) {
                emitMessage(getString(R.string.toast_legacy_imported, importedCount))
            }
            // Recover any unfinished durable save queue jobs from before interruption/restart
            drainSaveQueue()
        }
        viewModelScope.launch {
            val initialPrefs = prefsRepository.preferences.first()
            if (initialPrefs.restoreTabsOnStart) {
                val restored = tabSessionStore.loadSession()
                if (restored != null && restored.tabs.isNotEmpty()) {
                    _uiState.update {
                        it.copy(
                            tabs = restored.tabs.map { tab ->
                                if (initialPrefs.desktopMode) tab.copy(isDesktopMode = true) else tab
                            },
                            activeTabId = restored.activeTabId,
                        )
                    }
                    val active = restored.tabs.firstOrNull { it.id == restored.activeTabId }
                    if (active != null && !active.showHome && active.url.startsWith("http") && !initialPrefs.offlineOnlyMode) {
                        enqueueCommand(
                            WebViewCommand.LoadUrl(
                                url = active.url,
                                isIncognito = false,
                                desktopMode = active.isDesktopMode || initialPrefs.desktopMode,
                                token = nextToken(),
                            ),
                        )
                    }
                }
            }
            if (initialPrefs.desktopMode) {
                updateActiveTab { it.copy(isDesktopMode = true) }
            }
            if (initialPrefs.defaultHomeUrl.isNotBlank() && !initialPrefs.offlineOnlyMode &&
                _uiState.value.activeTab.showHome
            ) {
                navigateToInput(initialPrefs.defaultHomeUrl)
            }
        }
        viewModelScope.launch {
            while (true) {
                browserDataRepository.refreshActiveDownloads()
                delay(2_500L)
            }
        }
        viewModelScope.launch {
            val persisted = novelModeStore.loadSession()
            if (persisted.state != NovelAutomationState.IDLE) {
                novelAutomationEngine.restorePersistedSession(persisted)
                _novelModeUiState.update {
                    it.copy(
                        selectedLimit = persisted.targetLimit,
                        customLimitInput = persisted.targetLimit.toString(),
                        canResumePersistedSession = persisted.isActive && persisted.savedCount < persisted.targetLimit,
                    )
                }
            }
        }
        viewModelScope.launch {
            novelAutomationEngine.session.collect { session ->
                _novelModeUiState.update {
                    it.copy(
                        session = session,
                        canResumePersistedSession = session.isActive &&
                            (session.state == NovelAutomationState.PAUSED ||
                                session.state == NovelAutomationState.FAILED ||
                                session.state == NovelAutomationState.ERROR) &&
                            session.savedCount < session.targetLimit,
                    )
                }
            }
        }
        viewModelScope.launch {
            NovelModeActionBus.actions.collect { action ->
                when (action) {
                    NovelNotificationAction.PAUSE -> pauseNovelMode()
                    NovelNotificationAction.RESUME -> resumeNovelMode()
                    NovelNotificationAction.STOP -> stopNovelMode()
                }
            }
        }
    }

    override fun onCleared() {
        networkMonitor.stop()
        suggestionsJob?.cancel()
        super.onCleared()
    }

    fun navigateToScreen(screen: AppScreen) {
        _uiState.update {
            it.copy(
                currentScreen = screen,
                showBrowserMenu = false,
                isImmersiveReader = if (screen == AppScreen.BROWSER) it.isImmersiveReader else false,
            )
        }
        if (screen == AppScreen.DOWNLOADS) {
            viewModelScope.launch { browserDataRepository.refreshActiveDownloads() }
        }
    }

    fun toggleBrowserMenu(show: Boolean) {
        _uiState.update { it.copy(showBrowserMenu = show) }
    }

    fun toggleReaderQuickSheet(show: Boolean) {
        _uiState.update { it.copy(showReaderQuickSheet = show, showBrowserMenu = false) }
    }

    fun toggleImmersiveReader() {
        val tab = _uiState.value.activeTab
        if (tab.showHome) return
        val next = !_uiState.value.isImmersiveReader
        _uiState.update { it.copy(isImmersiveReader = next) }
        if (next && !hasShownImmersiveHint) {
            hasShownImmersiveHint = true
            emitMessage(getString(R.string.toast_immersive_hint))
        }
    }

    fun exitImmersiveReader() {
        _uiState.update { it.copy(isImmersiveReader = false) }
    }

    // --- Tab Management ---
    fun openNewTab(isIncognito: Boolean = false, initialUrl: String? = null) {
        val oldTabId = _uiState.value.activeTabId
        val newId = "tab_${UUID.randomUUID().toString().take(8)}"
        val newTab = BrowserTab(
            id = newId,
            title = if (isIncognito) "Private tab" else "New tab",
            isIncognito = isIncognito,
            isDesktopMode = readerPreferences.value.desktopMode,
        )
        _uiState.update { state ->
            state.copy(
                tabs = state.tabs + newTab,
                activeTabId = newId,
                currentScreen = AppScreen.BROWSER,
                isImmersiveReader = false,
                showBrowserMenu = false,
                pendingCommands = state.pendingCommands + WebViewCommand.SwitchTab(
                    oldTabId = oldTabId,
                    newTabId = newId,
                    targetUrl = null,
                    desktopMode = newTab.isDesktopMode,
                    token = nextToken(),
                ),
            )
        }
        if (!initialUrl.isNullOrBlank()) {
            navigateToInput(initialUrl)
        }
        persistOpenTabs()
        refreshCurrentBookmarkFlag()
    }

    fun switchToTab(tabId: String) {
        val state = _uiState.value
        val targetTab = state.tabs.firstOrNull { it.id == tabId } ?: return
        if (tabId == state.activeTabId) {
            _uiState.update { it.copy(currentScreen = AppScreen.BROWSER) }
            return
        }
        _uiState.update {
            it.copy(
                activeTabId = tabId,
                currentScreen = AppScreen.BROWSER,
                isImmersiveReader = false,
                showBrowserMenu = false,
                pendingCommands = it.pendingCommands + WebViewCommand.SwitchTab(
                    oldTabId = state.activeTabId,
                    newTabId = tabId,
                    targetUrl = if (targetTab.showHome) null else targetTab.url,
                    desktopMode = targetTab.isDesktopMode,
                    token = nextToken(),
                ),
            )
        }
        persistOpenTabs()
        refreshCurrentBookmarkFlag()
    }

    fun closeTab(tabId: String) {
        val state = _uiState.value
        val closedTab = state.tabs.firstOrNull { it.id == tabId }
        val updatedRecentlyClosed = if (closedTab != null && !closedTab.isIncognito && (!closedTab.showHome || closedTab.url.isNotBlank())) {
            (listOf(closedTab) + state.recentlyClosedTabs).take(8)
        } else {
            state.recentlyClosedTabs
        }
        val remaining = state.tabs.filterNot { it.id == tabId }
        if (remaining.isEmpty()) {
            val replacement = BrowserTab(
                id = "tab_${UUID.randomUUID().toString().take(8)}",
                isDesktopMode = readerPreferences.value.desktopMode,
            )
            _uiState.update {
                it.copy(
                    tabs = listOf(replacement),
                    activeTabId = replacement.id,
                    recentlyClosedTabs = updatedRecentlyClosed,
                    isImmersiveReader = false,
                    pendingCommands = it.pendingCommands + WebViewCommand.SwitchTab(
                        oldTabId = null,
                        newTabId = replacement.id,
                        targetUrl = null,
                        desktopMode = replacement.isDesktopMode,
                        token = nextToken(),
                    ),
                )
            }
            persistOpenTabs()
            refreshCurrentBookmarkFlag()
            return
        }

        val nextActiveId = if (state.activeTabId == tabId) remaining.last().id else state.activeTabId
        val nextActiveTab = remaining.first { it.id == nextActiveId }
        _uiState.update {
            it.copy(
                tabs = remaining,
                activeTabId = nextActiveId,
                recentlyClosedTabs = updatedRecentlyClosed,
                isImmersiveReader = false,
                pendingCommands = if (state.activeTabId == tabId) {
                    it.pendingCommands + WebViewCommand.SwitchTab(
                        oldTabId = null,
                        newTabId = nextActiveId,
                        targetUrl = if (nextActiveTab.showHome) null else nextActiveTab.url,
                        desktopMode = nextActiveTab.isDesktopMode,
                        token = nextToken(),
                    )
                } else {
                    it.pendingCommands
                },
            )
        }
        persistOpenTabs()
        refreshCurrentBookmarkFlag()
    }

    fun restoreLastClosedTab() {
        val state = _uiState.value
        val toRestore = state.recentlyClosedTabs.firstOrNull() ?: return
        val restored = toRestore.copy(id = "tab_${UUID.randomUUID().toString().take(8)}")
        _uiState.update {
            it.copy(
                tabs = it.tabs + restored,
                activeTabId = restored.id,
                recentlyClosedTabs = it.recentlyClosedTabs.drop(1),
                currentScreen = AppScreen.BROWSER,
                pendingCommands = it.pendingCommands + WebViewCommand.SwitchTab(
                    oldTabId = it.activeTabId,
                    newTabId = restored.id,
                    targetUrl = if (restored.showHome) null else restored.url,
                    desktopMode = restored.isDesktopMode,
                    token = nextToken(),
                ),
            )
        }
        persistOpenTabs()
        refreshCurrentBookmarkFlag()
        emitMessage("Restored tab: ${restored.title.ifBlank { restored.url }}")
    }

    fun closeAllTabs() {
        val fresh = BrowserTab(
            id = "tab_${UUID.randomUUID().toString().take(8)}",
            isDesktopMode = readerPreferences.value.desktopMode,
        )
        _uiState.update {
            it.copy(
                tabs = listOf(fresh),
                activeTabId = fresh.id,
                currentScreen = AppScreen.BROWSER,
                isImmersiveReader = false,
                pendingCommands = it.pendingCommands + WebViewCommand.SwitchTab(
                    oldTabId = null,
                    newTabId = fresh.id,
                    targetUrl = null,
                    desktopMode = fresh.isDesktopMode,
                    token = nextToken(),
                ),
            )
        }
        persistOpenTabs()
        refreshCurrentBookmarkFlag()
    }

    // --- Navigation, Search Suggestions & Safe Browsing ---
    fun setAddressBarFocused(focused: Boolean) {
        _uiState.update { it.copy(isAddressBarFocused = focused) }
        if (focused) {
            onUrlInputChanged(_uiState.value.activeTab.urlInput)
        } else {
            suggestionsJob?.cancel()
            _uiState.update { it.copy(showSearchSuggestions = false) }
        }
    }

    fun onUrlInputChanged(value: String) {
        updateActiveTab { it.copy(urlInput = value) }
        suggestionsJob?.cancel()
        val trimmed = value.trim()
        val prefs = readerPreferences.value
        val showOverlay = _uiState.value.isAddressBarFocused
        if (!prefs.searchSuggestionsEnabled && trimmed.length < 2 && !showOverlay) {
            _uiState.update { it.copy(searchSuggestions = emptyList(), showSearchSuggestions = false) }
            return
        }
        suggestionsJob = viewModelScope.launch {
            if (trimmed.length >= 2) delay(180L)
            val allowOnline = prefs.searchSuggestionsEnabled &&
                trimmed.length >= 2 &&
                _uiState.value.networkStatus.shouldFetchOnlineSuggestions(prefs.networkMode) &&
                !_uiState.value.activeTab.isIncognito
            val items = searchSuggestionsService.getSuggestions(
                query = trimmed,
                engine = prefs.searchEngine,
                historyEntries = historyEntries.value,
                allowOnlineFetch = allowOnline,
                bookmarks = bookmarks.value,
            )
            _uiState.update {
                it.copy(searchSuggestions = items, showSearchSuggestions = items.isNotEmpty())
            }
        }
    }

    fun dismissSearchSuggestions() {
        _uiState.update { it.copy(showSearchSuggestions = false) }
    }

    fun clearUrlInput() {
        suggestionsJob?.cancel()
        updateActiveTab { it.copy(urlInput = "") }
        _uiState.update { it.copy(searchSuggestions = emptyList(), showSearchSuggestions = false) }
    }

    fun navigateToInput(rawInput: String? = null) {
        suggestionsJob?.cancel()
        _uiState.update { it.copy(searchSuggestions = emptyList(), showSearchSuggestions = false) }
        val tab = _uiState.value.activeTab
        val candidate = (rawInput ?: tab.urlInput).trim()
        if (candidate.isEmpty()) {
            emitMessage(getString(R.string.toast_invalid_url))
            return
        }
        if (readerPreferences.value.offlineOnlyMode) {
            emitMessage(getString(R.string.offline_mode_banner))
            navigateToScreen(AppScreen.SAVED_PAGES)
            return
        }
        val targetUrl = resolveUrlOrSearch(candidate, readerPreferences.value.searchEngine)
        loadLiveUrlInActiveTab(targetUrl)
    }

    fun onSuggestionSelected(item: SearchSuggestionItem) {
        dismissSearchSuggestions()
        navigateToInput(item.targetUrl ?: item.text)
    }

    fun searchWikipedia(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            navigateToInput("https://en.m.wikipedia.org")
            return
        }
        loadLiveUrlInActiveTab(SearchEngine.buildWikipediaSearchUrl(trimmed))
    }

    fun returnToSafetyFromWarning() {
        _uiState.update { it.copy(safeBrowsingWarning = null) }
    }

    fun continuePastSafeBrowsingWarning() {
        val warning = _uiState.value.safeBrowsingWarning ?: return
        safeBrowsingService.allowHostTemporarily(warning.url)
        _uiState.update { it.copy(safeBrowsingWarning = null) }
        commitLoadLiveUrl(warning.url)
    }

    fun reportSuspiciousWebsite(url: String) {
        _uiState.update { it.copy(safeBrowsingWarning = null) }
        commitLoadLiveUrl(SafeBrowsingService.buildPhishingReportUrl(url))
    }

    private fun loadLiveUrlInActiveTab(url: String) {
        val prefs = readerPreferences.value
        val currentTab = _uiState.value.activeTab
        if (prefs.safeBrowsingEnabled) {
            viewModelScope.launch {
                val result = safeBrowsingService.checkUrl(
                    rawUrl = url,
                    enabled = true,
                    isIncognito = currentTab.isIncognito,
                    isOnline = _uiState.value.isOnline,
                )
                if (result is SafeBrowsingResult.Threat) {
                    _uiState.update { it.copy(safeBrowsingWarning = result.toWarningState()) }
                    return@launch
                }
                commitLoadLiveUrl(url)
            }
        } else {
            commitLoadLiveUrl(url)
        }
    }

    private fun commitLoadLiveUrl(url: String) {
        val currentTab = _uiState.value.activeTab
        _uiState.update { state ->
            state.copy(
                currentScreen = AppScreen.BROWSER,
                isImmersiveReader = false,
                showBrowserMenu = false,
                showSearchSuggestions = false,
                safeBrowsingWarning = null,
                tabs = state.tabs.map { tab ->
                    if (tab.id == state.activeTabId) {
                        tab.copy(
                            url = url,
                            urlInput = url,
                            showHome = false,
                            isViewingOfflineArchive = false,
                            activeOfflinePage = null,
                            lastErrorMessage = null,
                            isLoading = true,
                            loadProgress = 10,
                        )
                    } else tab
                },
                pendingCommands = state.pendingCommands + WebViewCommand.LoadUrl(
                    url = url,
                    isIncognito = currentTab.isIncognito,
                    desktopMode = currentTab.isDesktopMode,
                    token = nextToken(),
                ),
            )
        }
        persistOpenTabs()
        if (!_uiState.value.isOnline) {
            emitMessage(getString(R.string.toast_no_internet))
        }
        refreshCurrentBookmarkFlag()
    }

    fun openHomePage() {
        _uiState.update { it.copy(currentScreen = AppScreen.BROWSER, isImmersiveReader = false, showBrowserMenu = false) }
        updateActiveTab {
            it.copy(
                showHome = true,
                urlInput = "",
                isLoading = false,
                loadProgress = 0,
                isViewingOfflineArchive = false,
                activeOfflinePage = null,
                lastErrorMessage = null,
            )
        }
        refreshCurrentBookmarkFlag()
    }

    fun toggleDesktopModeForActiveTab() {
        val tab = _uiState.value.activeTab
        val next = !tab.isDesktopMode
        updateActiveTab { it.copy(isDesktopMode = next) }
        _uiState.update { it.copy(showBrowserMenu = false) }
        if (!tab.showHome && !tab.isViewingOfflineArchive && tab.url.startsWith("http")) {
            enqueueCommand(
                WebViewCommand.LoadUrl(
                    url = tab.url,
                    isIncognito = tab.isIncognito,
                    desktopMode = next,
                    token = nextToken(),
                ),
            )
        }
    }

    fun goBack() {
        val state = _uiState.value
        val tab = state.activeTab
        if (state.isImmersiveReader) {
            exitImmersiveReader()
            return
        }
        if (tab.showHome) return
        if (tab.canGoBack && !tab.isViewingOfflineArchive) {
            enqueueCommand(WebViewCommand.GoBack(nextToken()))
        } else {
            openHomePage()
        }
    }

    fun goForward() {
        if (_uiState.value.activeTab.canGoForward) {
            enqueueCommand(WebViewCommand.GoForward(nextToken()))
        }
    }

    fun reloadOrStop() {
        val tab = _uiState.value.activeTab
        if (tab.showHome) return
        if (tab.isLoading) {
            updateActiveTab { it.copy(isLoading = false) }
            enqueueCommand(WebViewCommand.StopLoading(nextToken()))
        } else {
            updateActiveTab { it.copy(lastErrorMessage = null, isLoading = true) }
            enqueueCommand(WebViewCommand.Reload(nextToken()))
        }
    }

    // --- Offline Saving & Novel Reader ---
    fun openSavedPageOffline(page: SavedPageEntity, startFromBeginning: Boolean = false) {
        val archiveFile = savedPageRepository.getArchiveFile(page.archiveFileName)
        if (!archiveFile.exists() || archiveFile.length() == 0L) {
            showSaveBanner(
                type = SaveStatusType.ERROR,
                message = getString(R.string.library_missing_file),
                autoDismissMs = 3_200L,
            )
            return
        }
        // Prevent trailing scroll events from the previous chapter overwriting this page's position
        lastScrollSaveTimestamp = System.currentTimeMillis() + 500L
        viewModelScope.launch {
            savedPageRepository.markOpened(page.id)
            readerAnnotationsStore.recordLastReadChapter(NovelIdentity.resolveNovelKey(page), page.id)
        }
        val initialScroll = if (startFromBeginning) 0f else page.scrollProgress
        val displayedPage = if (startFromBeginning) page.copy(scrollProgress = 0f) else page
        _uiState.update { state ->
            state.copy(
                currentScreen = AppScreen.BROWSER,
                showBrowserMenu = false,
                tabs = state.tabs.map { tab ->
                    if (tab.id == state.activeTabId) {
                        tab.copy(
                            showHome = false,
                            isViewingOfflineArchive = true,
                            activeOfflinePage = displayedPage,
                            urlInput = displayedPage.originalUrl.ifEmpty { displayedPage.title },
                            url = "file://${archiveFile.absolutePath}",
                            title = displayedPage.title,
                            lastErrorMessage = null,
                            isLoading = true,
                            loadProgress = 15,
                        )
                    } else tab
                },
                pendingCommands = state.pendingCommands + WebViewCommand.LoadOfflineFile(
                    absolutePath = archiveFile.absolutePath,
                    initialScrollProgress = initialScroll,
                    token = nextToken(),
                ),
            )
        }
        refreshCurrentBookmarkFlag()
    }

    fun openPreviousOfflineChapter() {
        val currentPage = _uiState.value.activeTab.activeOfflinePage ?: return
        viewModelScope.launch {
            val orderedPages = savedPageRepository.getAllOrderedBySavedSequence()
            var candidate = ChapterNavigator.findNeighbors(currentPage, orderedPages).previous
            while (candidate != null && !savedPageRepository.archiveExists(candidate.archiveFileName)) {
                candidate = ChapterNavigator.findNeighbors(candidate, orderedPages).previous
            }
            if (candidate == null) {
                emitMessage(getString(R.string.toast_no_prev_chapter))
            } else {
                openSavedPageOffline(candidate, startFromBeginning = true)
            }
        }
    }

    fun openNextOfflineChapter() {
        val currentPage = _uiState.value.activeTab.activeOfflinePage ?: return
        viewModelScope.launch {
            val orderedPages = savedPageRepository.getAllOrderedBySavedSequence()
            var candidate = ChapterNavigator.findNeighbors(currentPage, orderedPages).next
            while (candidate != null && !savedPageRepository.archiveExists(candidate.archiveFileName)) {
                candidate = ChapterNavigator.findNeighbors(candidate, orderedPages).next
            }
            if (candidate == null) {
                emitMessage(getString(R.string.toast_no_next_chapter))
            } else {
                openSavedPageOffline(candidate, startFromBeginning = true)
            }
        }
    }

    fun openSavedPageLive(page: SavedPageEntity) {
        if (page.originalUrl.isBlank()) {
            openSavedPageOffline(page)
            return
        }
        loadLiveUrlInActiveTab(page.originalUrl)
    }

    fun exitOfflineArchiveToLive() {
        val liveUrl = _uiState.value.activeTab.activeOfflinePage?.originalUrl.orEmpty()
        if (liveUrl.isNotBlank()) {
            loadLiveUrlInActiveTab(liveUrl)
        } else {
            openHomePage()
        }
    }

    fun dismissSaveBanner() {
        saveBannerDismissJob?.cancel()
        saveBannerDismissJob = null
        _uiState.update { it.copy(saveBanner = null) }
    }

    private fun showSaveBanner(
        type: SaveStatusType,
        message: String,
        autoDismissMs: Long? = null,
    ) {
        saveBannerDismissJob?.cancel()
        val token = nextToken()
        _uiState.update {
            it.copy(
                saveBanner = SaveNotificationBanner(
                    type = type,
                    message = message,
                    token = token,
                ),
            )
        }
        if (autoDismissMs != null) {
            saveBannerDismissJob = viewModelScope.launch {
                delay(autoDismissMs)
                _uiState.update { state ->
                    if (state.saveBanner?.token == token) state.copy(saveBanner = null) else state
                }
            }
        }
    }

    fun requestSaveOffline() {
        val tab = _uiState.value.activeTab
        if (tab.showHome || tab.isViewingOfflineArchive || tab.url.isBlank() ||
            (!tab.url.startsWith("http://") && !tab.url.startsWith("https://"))
        ) {
            showSaveBanner(
                type = SaveStatusType.ERROR,
                message = getString(R.string.toast_save_failed),
                autoDismissMs = 3_500L,
            )
            return
        }
        if (_novelModeUiState.value.session.state == NovelAutomationState.RUNNING) {
            showSaveBanner(
                type = SaveStatusType.SAVING,
                message = "AI Novel Mode is already saving chapters.",
                autoDismissMs = 2_200L,
            )
            return
        }

        // Capture a clean self-contained HTML snapshot immediately so rapid navigation to the
        // next chapter can NEVER abort or lose this chapter's save!
        val capturedTitle = tab.title
        val capturedUrl = tab.url
        showSaveBanner(
            type = SaveStatusType.SAVING,
            message = getString(R.string.toast_save_in_progress),
            autoDismissMs = null,
        )
        _uiState.update { it.copy(isSavingArchive = true, showBrowserMenu = false) }

        viewModelScope.launch {
            val deferred = CompletableDeferred<CapturedPageSnapshot?>()
            pendingSnapshotDeferred = deferred
            enqueueCommand(
                WebViewCommand.CapturePageSnapshot(
                    overrideNovelTitle = "",
                    overrideChapterTitle = "",
                    token = nextToken(),
                ),
            )
            val snapshot = withTimeoutOrNull(10_000L) { deferred.await() }
            if (pendingSnapshotDeferred === deferred) pendingSnapshotDeferred = null

            if (snapshot != null && snapshot.isReadable) {
                // Durable disk enqueue BEFORE committing — safe even if the user leaves the page right now!
                snapshotStore.enqueueJob(snapshot)
                _uiState.update { it.copy(isSavingArchive = false) }
                drainSaveQueue()
            } else {
                // Fallback to legacy WebView .mht archive if JS is disabled or page is non-standard
                val destination = savedPageRepository.createNextArchiveFile("mht")
                pendingSaveFile = destination
                pendingSaveTitle = capturedTitle
                pendingSaveUrl = capturedUrl
                enqueueCommand(
                    WebViewCommand.SaveOfflineArchive(
                        destinationPath = destination.absolutePath,
                        token = nextToken(),
                    ),
                )
            }
        }
    }

    fun onPageSnapshotCaptured(snapshot: CapturedPageSnapshot?) {
        val waiter = pendingSnapshotDeferred
        if (waiter != null) {
            pendingSnapshotDeferred = null
            waiter.complete(snapshot)
        }
    }

    private fun drainSaveQueue() {
        if (saveQueueJob?.isActive == true) return
        saveQueueJob = viewModelScope.launch {
            while (true) {
                val pending = snapshotStore.loadPendingJobs()
                _uiState.update { it.copy(pendingSaveQueueCount = pending.size) }
                val nextJob = pending.firstOrNull() ?: break

                val result = snapshotStore.commitSnapshot(nextJob)
                result.onSuccess { record ->
                    val remaining = snapshotStore.loadPendingJobs().size
                    _uiState.update { it.copy(pendingSaveQueueCount = remaining) }
                    if (remaining == 0) {
                        showSaveBanner(
                            type = SaveStatusType.SUCCESS,
                            message = getString(R.string.toast_chapter_saved),
                            autoDismissMs = 2_600L,
                        )
                    } else {
                        showSaveBanner(
                            type = SaveStatusType.SAVING,
                            message = "Saving page… ($remaining remaining)",
                            autoDismissMs = null,
                        )
                    }
                    // Keep activeOfflinePage untouched; Room Flow refreshes Saved Offline Pages automatically
                    record.id
                }.onFailure { err ->
                    snapshotStore.removeJob(nextJob.jobId)
                    showSaveBanner(
                        type = SaveStatusType.ERROR,
                        message = "Save failed: ${err.message ?: "Unable to store chapter."}",
                        autoDismissMs = 4_000L,
                    )
                }
            }
            _uiState.update { it.copy(pendingSaveQueueCount = 0) }
        }
    }

    fun onWebArchiveSaved(savedPath: String?) {
        val automatedDeferred = pendingArchiveSaveDeferred
        if (automatedDeferred != null) {
            pendingArchiveSaveDeferred = null
            automatedDeferred.complete(savedPath)
            return
        }
        val expectedFile = pendingSaveFile
        val capturedTitle = pendingSaveTitle
        val capturedUrl = pendingSaveUrl
        pendingSaveFile = null
        pendingSaveTitle = ""
        pendingSaveUrl = ""

        _uiState.update { it.copy(isSavingArchive = false) }
        val target = when {
            !savedPath.isNullOrBlank() -> File(savedPath)
            expectedFile != null -> expectedFile
            else -> null
        }
        if (target == null || !target.exists() || target.length() <= 0L) {
            showSaveBanner(
                type = SaveStatusType.ERROR,
                message = getString(R.string.toast_save_failed),
                autoDismissMs = 3_500L,
            )
            return
        }
        viewModelScope.launch {
            savedPageRepository.recordSavedArchive(
                file = target,
                pageTitle = capturedTitle,
                originalUrl = capturedUrl,
            )
            showSaveBanner(
                type = SaveStatusType.SUCCESS,
                message = getString(R.string.toast_chapter_saved),
                autoDismissMs = 2_600L,
            )
        }
    }

    // --- WebView Callbacks ---
    fun onCommandConsumed(token: Long) {
        _uiState.update { state ->
            state.copy(pendingCommands = state.pendingCommands.filterNot { it.token == token })
        }
    }

    fun onWebPageStarted(url: String) {
        updateActiveTab { tab ->
            val isFile = url.startsWith("file://")
            val isLive = url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)
            tab.copy(
                isLoading = true,
                url = url,
                isViewingOfflineArchive = if (isLive) false else tab.isViewingOfflineArchive,
                activeOfflinePage = if (isLive) null else tab.activeOfflinePage,
                urlInput = if (isFile) tab.activeOfflinePage?.originalUrl?.ifEmpty { tab.activeOfflinePage.title } ?: tab.urlInput else url,
                lastErrorMessage = null,
            )
        }
        refreshCurrentBookmarkFlag()
    }

    fun onWebProgressChanged(progress: Int) {
        updateActiveTab {
            it.copy(loadProgress = progress.coerceIn(0, 100), isLoading = progress in 1..99)
        }
    }

    fun onWebTitleReceived(title: String) {
        if (title.isBlank()) return
        updateActiveTab { tab ->
            if (tab.isViewingOfflineArchive) tab else tab.copy(title = title)
        }
    }

    fun onWebPageFinished(url: String, title: String, canGoBack: Boolean, canGoForward: Boolean) {
        val currentTab = _uiState.value.activeTab
        val isFile = url.startsWith("file://")
        val isLive = url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)
        updateActiveTab { tab ->
            tab.copy(
                isLoading = false,
                loadProgress = 100,
                url = url,
                isViewingOfflineArchive = if (isLive) false else tab.isViewingOfflineArchive,
                activeOfflinePage = if (isLive) null else tab.activeOfflinePage,
                title = if (isFile) tab.title else title.ifBlank { tab.title },
                urlInput = if (isFile) tab.activeOfflinePage?.originalUrl?.ifEmpty { tab.activeOfflinePage.title } ?: tab.urlInput else url,
                canGoBack = canGoBack,
                canGoForward = canGoForward,
            )
        }
        if (!currentTab.isIncognito && !isFile) {
            viewModelScope.launch {
                browserDataRepository.recordVisit(url, title)
            }
        }
        val loadWaiter = pendingPageLoadDeferred
        if (loadWaiter != null && !isFile && url != "about:blank") {
            val urlChanged = pendingExpectedPreviousUrl.isBlank() ||
                NovelPageInspector.normalizeChapterUrl(url) != NovelPageInspector.normalizeChapterUrl(pendingExpectedPreviousUrl)
            if (urlChanged || _uiState.value.activeTab.loadProgress >= 100) {
                pendingPageLoadDeferred = null
                pendingExpectedPreviousUrl = ""
                loadWaiter.complete(PageLoadOutcome.Loaded(url))
            }
        }
        refreshCurrentBookmarkFlag()
    }

    fun onNavigationStateChanged(canGoBack: Boolean, canGoForward: Boolean) {
        updateActiveTab { it.copy(canGoBack = canGoBack, canGoForward = canGoForward) }
    }

    fun onWebLoadError(description: String) {
        val message = description.ifBlank { getString(R.string.toast_no_internet) }
        updateActiveTab {
            it.copy(
                isLoading = false,
                lastErrorMessage = message,
            )
        }
        val loadWaiter = pendingPageLoadDeferred
        if (loadWaiter != null) {
            pendingPageLoadDeferred = null
            loadWaiter.complete(PageLoadOutcome.Failed(message))
        }
    }

    // --- AI Novel Mode Controls ---
    fun onNovelPageInspected(result: NovelDetectionResult) {
        val waiter = pendingInspectDeferred
        if (waiter != null) {
            pendingInspectDeferred = null
            waiter.complete(result)
        } else {
            _novelModeUiState.update { it.copy(detection = result, isInspecting = false) }
        }
    }

    fun onNextChapterClicked(status: String) {
        val waiter = pendingClickNextDeferred
        if (waiter != null) {
            pendingClickNextDeferred = null
            waiter.complete(status)
        }
    }

    fun openNovelModePanel() {
        _uiState.update { it.copy(showBrowserMenu = false, isImmersiveReader = false) }
        _novelModeUiState.update { it.copy(showPanel = true) }
        val activeTab = _uiState.value.activeTab
        if (!activeTab.showHome && !activeTab.isViewingOfflineArchive &&
            _novelModeUiState.value.session.state != NovelAutomationState.RUNNING
        ) {
            inspectActivePageForNovelMode()
        }
    }

    fun dismissNovelModePanel() {
        _novelModeUiState.update { it.copy(showPanel = false) }
    }

    fun inspectActivePageForNovelMode() {
        val tab = _uiState.value.activeTab
        if (tab.showHome || tab.isViewingOfflineArchive) {
            _novelModeUiState.update {
                it.copy(
                    isInspecting = false,
                    detection = NovelDetectionResult(
                        pageUrl = tab.url,
                        pageTitle = tab.title,
                        detectionNotes = listOf("Open a live novel chapter webpage first."),
                    ),
                )
            }
            return
        }
        _novelModeUiState.update { it.copy(isInspecting = true) }
        viewModelScope.launch {
            val result = novelAutomationHost.inspectCurrentPage()
            _novelModeUiState.update { it.copy(detection = result, isInspecting = false) }
        }
    }

    fun selectNovelModePresetLimit(limit: Int) {
        val safe = limit.coerceAtLeast(1)
        _novelModeUiState.update {
            it.copy(selectedLimit = safe, customLimitInput = safe.toString())
        }
    }

    fun updateNovelModeCustomLimit(input: String) {
        val digitsOnly = input.filter { it.isDigit() }.take(5)
        val parsed = digitsOnly.toIntOrNull()?.takeIf { it > 0 }
        _novelModeUiState.update {
            it.copy(
                customLimitInput = digitsOnly,
                selectedLimit = parsed ?: it.selectedLimit,
            )
        }
    }

    fun startNovelMode(skipConfirmation: Boolean = false) {
        val limit = _novelModeUiState.value.customLimitInput.toIntOrNull()?.takeIf { it > 0 }
            ?: _novelModeUiState.value.selectedLimit.coerceAtLeast(1)
        val tab = _uiState.value.activeTab
        if (tab.showHome || tab.isViewingOfflineArchive) {
            emitMessage("Open a live novel chapter webpage first.")
            return
        }
        if (!_uiState.value.isOnline) {
            emitMessage(getString(R.string.toast_no_internet))
            return
        }
        val existing = _novelModeUiState.value.detection
        val canReuseExisting = existing != null &&
            NovelPageInspector.normalizeChapterUrl(existing.pageUrl) == NovelPageInspector.normalizeChapterUrl(tab.url) &&
            existing.nextControl != null &&
            existing.wordCount >= 100

        // Prefer WebView-independent BackgroundNovelEngine whenever the page has a distinct http(s) next URL
        // so downloading keeps running with screen off, app minimized, or while browsing other tabs!
        if (canReuseExisting && com.example.novel.BackgroundNovelEngine.shouldPreferBackgroundEngine(
                currentPageUrl = existing.pageUrl.ifBlank { tab.url },
                nextHref = existing.nextControl.href,
            )
        ) {
            enqueueBackgroundNovel(
                title = existing.displayNovelTitle,
                startUrl = existing.pageUrl.ifBlank { tab.url },
                limit = limit,
            )
            _novelModeUiState.update { it.copy(showPanel = false) }
            emitMessage("Downloading in background! You can browse other tabs or leave the app.")
            return
        }

        if (canReuseExisting) {
            novelAutomationEngine.startFresh(existing, limit, skipConfirmation)
            emitMessage("JS/SPA reader detected — keep this tab open while saving chapters.")
        } else {
            _novelModeUiState.update { it.copy(isInspecting = true) }
            viewModelScope.launch {
                val fresh = novelAutomationHost.inspectCurrentPage()
                _novelModeUiState.update { it.copy(detection = fresh, isInspecting = false) }
                if (com.example.novel.BackgroundNovelEngine.shouldPreferBackgroundEngine(
                        currentPageUrl = fresh.pageUrl.ifBlank { tab.url },
                        nextHref = fresh.nextControl?.href,
                    )
                ) {
                    enqueueBackgroundNovel(
                        title = fresh.displayNovelTitle,
                        startUrl = fresh.pageUrl.ifBlank { tab.url },
                        limit = limit,
                    )
                    _novelModeUiState.update { it.copy(showPanel = false) }
                    emitMessage("Downloading in background! Safe to switch tabs, leave the app, or lock screen.")
                } else {
                    novelAutomationEngine.startFresh(fresh, limit, skipConfirmation)
                }
            }
        }
    }

    // --- Background Multi-Novel Download Queue ---
    fun enqueueBackgroundNovel(title: String, startUrl: String, limit: Int) {
        val cleanUrl = startUrl.trim()
        if (!cleanUrl.startsWith("http://", ignoreCase = true) && !cleanUrl.startsWith("https://", ignoreCase = true)) {
            emitMessage("Please enter a valid http(s) chapter URL.")
            return
        }
        val item = NovelQueueItem(
            novelTitle = title.ifBlank { extractDisplayHost(cleanUrl) },
            startUrl = cleanUrl,
            currentUrl = cleanUrl,
            targetLimit = limit.coerceIn(1, 2000),
            status = NovelQueueStatus.QUEUED,
            statusMessage = "Queued for background download",
        )
        viewModelScope.launch {
            novelQueueStore.enqueueOrUpdate(item)
            NovelModeService.startOrResumeQueue(getApplication())
            emitMessage("Queued ${item.novelTitle} (${item.targetLimit} ch).")
        }
    }

    fun pauseQueueItem(id: String) = viewModelScope.launch {
        val items = novelQueueStore.loadQueue()
        val wasActive = items.firstOrNull { it.id == id }?.status == NovelQueueStatus.ACTIVE
        novelQueueStore.updateItem(id) { it.copy(status = NovelQueueStatus.PAUSED, statusMessage = "Paused by user") }
        if (wasActive) NovelModeService.pauseQueue(getApplication())
    }

    fun resumeQueueItem(id: String) = viewModelScope.launch {
        novelQueueStore.updateItem(id) { it.copy(status = NovelQueueStatus.QUEUED, statusMessage = "Resuming…") }
        NovelModeService.startOrResumeQueue(getApplication())
    }

    fun retryQueueItem(id: String) = viewModelScope.launch {
        novelQueueStore.updateItem(id) { it.copy(status = NovelQueueStatus.QUEUED, statusMessage = "Retrying…") }
        NovelModeService.startOrResumeQueue(getApplication())
    }

    fun cancelQueueItem(id: String) = viewModelScope.launch {
        val items = novelQueueStore.loadQueue()
        val wasActive = items.firstOrNull { it.id == id }?.status == NovelQueueStatus.ACTIVE
        novelQueueStore.updateItem(id) { it.copy(status = NovelQueueStatus.CANCELED, statusMessage = "Canceled by user") }
        if (wasActive) NovelModeService.pauseQueue(getApplication())
    }

    fun pauseAllQueueItems() = viewModelScope.launch {
        val items = novelQueueStore.loadQueue().map {
            if (it.status == NovelQueueStatus.ACTIVE || it.status == NovelQueueStatus.QUEUED || it.status == NovelQueueStatus.WAITING_NETWORK) {
                it.copy(status = NovelQueueStatus.PAUSED, statusMessage = "Paused by user")
            } else it
        }
        novelQueueStore.saveQueue(items)
        NovelModeService.pauseQueue(getApplication())
    }

    fun resumeAllQueueItems() = viewModelScope.launch {
        val items = novelQueueStore.loadQueue().map {
            if (it.status == NovelQueueStatus.PAUSED || it.status == NovelQueueStatus.WAITING_NETWORK) {
                it.copy(status = NovelQueueStatus.QUEUED, statusMessage = "Queued to resume")
            } else it
        }
        novelQueueStore.saveQueue(items)
        NovelModeService.startOrResumeQueue(getApplication())
    }

    fun retryFailedQueueItems() = viewModelScope.launch {
        val items = novelQueueStore.loadQueue().map {
            if (it.status == NovelQueueStatus.FAILED) {
                it.copy(status = NovelQueueStatus.QUEUED, statusMessage = "Retrying…")
            } else it
        }
        novelQueueStore.saveQueue(items)
        NovelModeService.startOrResumeQueue(getApplication())
    }

    fun clearCompletedQueueItems() = viewModelScope.launch {
        novelQueueStore.clearCompletedAndCanceled()
    }

    fun pauseNovelMode() {
        novelAutomationEngine.pause("Paused by user.")
    }

    fun resumeNovelMode() {
        if (!_uiState.value.isOnline) {
            emitMessage(getString(R.string.toast_no_internet))
            return
        }
        novelAutomationEngine.resume()
    }

    fun stopNovelMode() {
        novelAutomationEngine.stop()
    }

    private suspend fun applyLearnedArrowRule(
        base: NovelDetectionResult,
        fallbackUrl: String,
    ): NovelDetectionResult {
        val targetUrl = base.pageUrl.ifBlank { fallbackUrl }
        val learned = novelModeStore.getLearnedRuleForUrl(targetUrl)
        _novelModeUiState.update { it.copy(activeLearnedRule = learned) }
        if (learned == null) return base
        // Honor user-calibrated icon whenever auto-detection missed it or had lower certainty
        val shouldOverride = base.nextControl == null || base.nextControl.score < 88 || base.nextControl.isDisabled
        if (!shouldOverride) return base
        val learnedControl = learned.toNextControl()
        val boostedScore = (base.confidenceScore + if (base.nextControl == null) 20 else 0).coerceIn(0, 100)
        val filteredNotes = base.detectionNotes.filterNot {
            it.contains("not detected", ignoreCase = true) || it.contains("No clear Next", ignoreCase = true)
        } + "Using saved Next (>) icon for ${learned.host}"
        return base.copy(
            nextControl = learnedControl,
            isLikelyLastChapter = false,
            confidenceScore = boostedScore,
            isNovelChapter = base.isNovelChapter || (boostedScore >= 60 && base.wordCount >= 140),
            detectionNotes = filteredNotes,
        )
    }

    fun beginPickNextArrow() {
        val tab = _uiState.value.activeTab
        if (tab.showHome || tab.isViewingOfflineArchive) {
            emitMessage("Open a live novel chapter webpage first.")
            return
        }
        _novelModeUiState.update { it.copy(showPanel = false, isPickingNextArrow = true) }
    }

    fun cancelPickNextArrow() {
        _novelModeUiState.update { it.copy(isPickingNextArrow = false, showPanel = true) }
    }

    fun onNextArrowPicked(selector: String, xPercent: Float, yPercent: Float) {
        val tab = _uiState.value.activeTab
        val host = NovelModeStore.extractHostKey(tab.url)
        _novelModeUiState.update { it.copy(isPickingNextArrow = false, isInspecting = true, showPanel = true) }
        viewModelScope.launch {
            if (host.isNotBlank()) {
                val rule = LearnedArrowRule(
                    host = host,
                    nextSelector = selector,
                    tapXPercent = xPercent,
                    tapYPercent = yPercent,
                    updatedAtMillis = System.currentTimeMillis(),
                )
                novelModeStore.saveLearnedRule(rule)
                emitMessage("Saved Next (>) icon for $host.")
            }
            val refreshed = novelAutomationHost.inspectCurrentPage()
            _novelModeUiState.update { it.copy(detection = refreshed, isInspecting = false) }
        }
    }

    fun clearLearnedArrowForActiveSite() {
        val url = _uiState.value.activeTab.url
        _novelModeUiState.update { it.copy(isInspecting = true) }
        viewModelScope.launch {
            novelModeStore.removeLearnedRuleForUrl(url)
            val refreshed = novelAutomationHost.inspectCurrentPage()
            _novelModeUiState.update { it.copy(detection = refreshed, isInspecting = false) }
            emitMessage("Cleared saved icon position.")
        }
    }

    fun onScrollProgressChanged(progress: Float) {
        val offlinePage = _uiState.value.activeTab.activeOfflinePage ?: return
        val now = System.currentTimeMillis()
        if (now - lastScrollSaveTimestamp < 1_000L) return
        lastScrollSaveTimestamp = now
        viewModelScope.launch {
            savedPageRepository.updateReadingProgress(offlinePage.id, progress)
        }
    }

    fun onDownloadRequested(
        url: String,
        userAgent: String,
        contentDisposition: String,
        mimeType: String,
    ) {
        viewModelScope.launch {
            val result = browserDataRepository.enqueueDownload(
                url = url,
                userAgent = userAgent,
                contentDisposition = contentDisposition,
                mimeType = mimeType,
                showNotification = readerPreferences.value.showDownloadNotifications,
            )
            result.onSuccess { fileName ->
                emitMessage(getString(R.string.downloads_started, fileName))
            }.onFailure {
                emitMessage(getString(R.string.downloads_failed))
            }
        }
    }

    fun onExternalLinkRequested(url: String) {
        if (readerPreferences.value.confirmExternalLinks) {
            _uiState.update { it.copy(pendingExternalUrl = url) }
        } else {
            emitMessage(getString(R.string.toast_external_link_blocked))
        }
    }

    fun dismissExternalLinkPrompt() {
        _uiState.update { it.copy(pendingExternalUrl = null) }
    }

    // --- Library, Bookmarks, History, Shortcuts, Downloads ---
    fun setLibrarySearchQuery(query: String) = _uiState.update { it.copy(librarySearchQuery = query) }
    fun setLibraryFilter(filter: LibraryFilter) = _uiState.update { it.copy(libraryFilter = filter) }
    fun setLibrarySortMode(mode: LibrarySortMode) {
        viewModelScope.launch { prefsRepository.setLibrarySortMode(mode) }
    }
    fun setHistorySearchQuery(query: String) = _uiState.update { it.copy(historySearchQuery = query) }
    fun setBookmarkSearchQuery(query: String) = _uiState.update { it.copy(bookmarkSearchQuery = query) }

    fun toggleSavedPageBookmark(page: SavedPageEntity) {
        val next = !page.isBookmarked
        viewModelScope.launch {
            savedPageRepository.setBookmarked(page.id, next)
            emitMessage(getString(if (next) R.string.toast_bookmarked else R.string.toast_unbookmarked))
        }
    }

    fun renameSavedPage(page: SavedPageEntity, newTitle: String, newNovelTag: String) {
        if (newTitle.isBlank()) return
        viewModelScope.launch {
            savedPageRepository.updateMetadata(page.id, newTitle, newNovelTag)
            emitMessage(getString(R.string.toast_updated))
        }
    }

    fun deleteSavedPage(page: SavedPageEntity) {
        viewModelScope.launch {
            savedPageRepository.delete(page)
            if (_uiState.value.activeTab.activeOfflinePage?.id == page.id) {
                openHomePage()
            }
            emitMessage(getString(R.string.toast_deleted))
        }
    }

    fun deleteSavedPages(pages: List<SavedPageEntity>) {
        if (pages.isEmpty()) return
        viewModelScope.launch {
            savedPageRepository.deleteMultiple(pages)
            val activeId = _uiState.value.activeTab.activeOfflinePage?.id
            if (activeId != null && pages.any { it.id == activeId }) {
                openHomePage()
            }
            emitMessage("Deleted ${pages.size} saved page(s)")
        }
    }

    fun toggleCurrentPageBookmark() {
        val tab = _uiState.value.activeTab
        val targetUrl = if (tab.isViewingOfflineArchive) tab.activeOfflinePage?.originalUrl.orEmpty() else tab.url
        if (targetUrl.isBlank() || (!targetUrl.startsWith("http://") && !targetUrl.startsWith("https://"))) {
            return
        }
        viewModelScope.launch {
            val nowBookmarked = browserDataRepository.toggleBookmark(targetUrl, tab.title)
            _uiState.update { it.copy(isCurrentUrlBookmarked = nowBookmarked, showBrowserMenu = false) }
            emitMessage(getString(if (nowBookmarked) R.string.toast_bookmarked else R.string.toast_unbookmarked))
        }
    }

    fun updateBookmark(bookmark: BookmarkEntity, newTitle: String, newFolder: String) {
        if (newTitle.isBlank()) return
        viewModelScope.launch {
            browserDataRepository.updateBookmark(bookmark.id, newTitle, newFolder)
            emitMessage(getString(R.string.toast_updated))
        }
    }

    fun deleteBookmark(id: Long) {
        viewModelScope.launch {
            browserDataRepository.deleteBookmark(id)
            refreshCurrentBookmarkFlag()
            emitMessage(getString(R.string.toast_deleted))
        }
    }

    fun deleteHistoryItem(id: Long) {
        viewModelScope.launch { browserDataRepository.deleteHistoryItem(id) }
    }

    fun clearAllHistory() {
        viewModelScope.launch {
            browserDataRepository.clearHistory()
            emitMessage(getString(R.string.toast_history_cleared))
        }
    }

    fun addShortcut(title: String, rawUrl: String) {
        val url = rawUrl.trim()
        if (url.isEmpty()) return
        val normalized = if (url.startsWith("http://") || url.startsWith("https://")) url else "https://$url"
        viewModelScope.launch {
            browserDataRepository.addShortcut(title, normalized)
            emitMessage(getString(R.string.toast_updated))
        }
    }

    fun deleteShortcut(id: Long) {
        viewModelScope.launch {
            browserDataRepository.deleteShortcut(id)
            emitMessage(getString(R.string.toast_deleted))
        }
    }

    fun deleteDownload(item: DownloadEntity) {
        viewModelScope.launch {
            browserDataRepository.deleteDownload(item)
            emitMessage(getString(R.string.toast_deleted))
        }
    }

    // --- Settings ---
    fun setSearchEngine(engine: SearchEngine) = viewModelScope.launch { prefsRepository.setSearchEngine(engine) }
    fun setThemeMode(mode: AppThemeMode) = viewModelScope.launch { prefsRepository.setThemeMode(mode) }
    fun setDesktopModeDefault(enabled: Boolean) {
        viewModelScope.launch { prefsRepository.setDesktopMode(enabled) }
        updateActiveTab { it.copy(isDesktopMode = enabled) }
    }
    fun setTextZoom(zoom: Int) = viewModelScope.launch { prefsRepository.setTextZoom(zoom) }
    fun setReaderLineHeight(percent: Int) = viewModelScope.launch { prefsRepository.setReaderLineHeightPercent(percent) }
    fun setReaderSideMargin(dp: Int) = viewModelScope.launch { prefsRepository.setReaderSideMarginDp(dp) }
    fun setReaderDarkTint(enabled: Boolean) = viewModelScope.launch { prefsRepository.setReaderDarkTint(enabled) }
    fun setJavaScriptEnabled(enabled: Boolean) = viewModelScope.launch { prefsRepository.setJavaScriptEnabled(enabled) }
    fun setLoadImagesAutomatically(enabled: Boolean) = viewModelScope.launch { prefsRepository.setLoadImagesAutomatically(enabled) }
    fun setOfflineOnlyMode(enabled: Boolean) = viewModelScope.launch { prefsRepository.setOfflineOnlyMode(enabled) }
    fun setBlockThirdPartyCookies(enabled: Boolean) = viewModelScope.launch { prefsRepository.setBlockThirdPartyCookies(enabled) }
    fun setAllowGeolocation(enabled: Boolean) = viewModelScope.launch { prefsRepository.setAllowGeolocation(enabled) }
    fun setConfirmExternalLinks(enabled: Boolean) = viewModelScope.launch { prefsRepository.setConfirmExternalLinks(enabled) }
    fun setShowDownloadNotifications(enabled: Boolean) = viewModelScope.launch { prefsRepository.setShowDownloadNotifications(enabled) }
    fun setNetworkMode(mode: NetworkPerformanceMode) = viewModelScope.launch { prefsRepository.setNetworkMode(mode) }
    fun setReaderScrollMode(mode: ReaderScrollMode) = viewModelScope.launch { prefsRepository.setReaderScrollMode(mode) }
    fun setWebDarkMode(enabled: Boolean) = viewModelScope.launch { prefsRepository.setWebDarkMode(enabled) }
    fun setSafeBrowsingEnabled(enabled: Boolean) = viewModelScope.launch { prefsRepository.setSafeBrowsingEnabled(enabled) }
    fun setSearchSuggestionsEnabled(enabled: Boolean) = viewModelScope.launch { prefsRepository.setSearchSuggestionsEnabled(enabled) }
    fun setReaderThemeMode(mode: ReaderThemeMode) = viewModelScope.launch { prefsRepository.setReaderThemeMode(mode) }
    fun setAutoNextChapter(enabled: Boolean) = viewModelScope.launch { prefsRepository.setAutoNextChapter(enabled) }
    fun setAdBlockEnabled(enabled: Boolean) = viewModelScope.launch { prefsRepository.setAdBlockEnabled(enabled) }
    fun resetDataSaverStats() = viewModelScope.launch { prefsRepository.resetDataSaverStats() }

    fun onAdTrackerBlocked() {
        viewModelScope.launch {
            prefsRepository.recordBlockedRequests(1L, AdTrackerBlocker.ESTIMATED_BYTES_PER_BLOCK)
        }
    }

    // --- Smart Browser Tools (Find in Page, Save PDF, Translate, TOC, Notes) ---
    fun toggleFindInPage(show: Boolean) {
        _uiState.update {
            it.copy(
                showFindInPage = show,
                findInPageQuery = if (show) it.findInPageQuery else "",
                findMatchIndex = 0,
                findMatchTotal = 0,
                showBrowserMenu = false,
                pendingCommands = if (!show) it.pendingCommands + WebViewCommand.ClearFindMatches(nextToken()) else it.pendingCommands,
            )
        }
    }

    fun onFindQueryChange(query: String) {
        _uiState.update {
            it.copy(
                findInPageQuery = query,
                pendingCommands = it.pendingCommands + WebViewCommand.FindInPage(query = query, forward = null, token = nextToken()),
            )
        }
    }

    fun findNextMatch(forward: Boolean) {
        _uiState.update {
            it.copy(
                pendingCommands = it.pendingCommands + WebViewCommand.FindInPage(
                    query = it.findInPageQuery,
                    forward = forward,
                    token = nextToken(),
                ),
            )
        }
    }

    fun onFindMatchesUpdated(activeOrdinal: Int, totalMatches: Int) {
        _uiState.update { it.copy(findMatchIndex = activeOrdinal.coerceAtLeast(0), findMatchTotal = totalMatches.coerceAtLeast(0)) }
    }

    fun saveCurrentPageAsPdf() {
        val tab = _uiState.value.activeTab
        if (tab.showHome) {
            emitMessage("Open a webpage or chapter first to save as PDF.")
            return
        }
        val name = tab.title.replace(Regex("[^a-zA-Z0-9_-]+"), "_").trim('_').ifBlank { "Mubasheer_Page" }
        _uiState.update {
            it.copy(
                showBrowserMenu = false,
                pendingCommands = it.pendingCommands + WebViewCommand.PrintSaveAsPdf(jobName = name, token = nextToken()),
            )
        }
    }

    fun translateCurrentPage() {
        val tab = _uiState.value.activeTab
        val url = tab.url
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) {
            emitMessage("Open a live webpage to translate.")
            return
        }
        val encoded = runCatching { java.net.URLEncoder.encode(url, "UTF-8") }.getOrNull() ?: return
        _uiState.update { it.copy(showBrowserMenu = false) }
        loadLiveUrlInActiveTab("https://translate.google.com/translate?sl=auto&tl=en&u=$encoded")
    }

    fun showChapterTocSheet(show: Boolean) {
        _uiState.update { it.copy(showChapterTocSheet = show, showReaderQuickSheet = false) }
    }

    fun showReaderNotesSheet(show: Boolean) {
        _uiState.update { it.copy(showReaderNotesSheet = show, showReaderQuickSheet = false) }
    }

    fun addReaderNote(quote: String, noteText: String) {
        val page = _uiState.value.activeTab.activeOfflinePage ?: return
        viewModelScope.launch {
            readerAnnotationsStore.addNote(
                ReaderNote(
                    pageId = page.id,
                    novelKey = NovelIdentity.resolveNovelKey(page),
                    chapterTitle = page.title,
                    quoteText = quote,
                    noteText = noteText,
                ),
            )
            emitMessage("Note saved.")
        }
    }

    fun deleteReaderNote(id: String) {
        viewModelScope.launch { readerAnnotationsStore.deleteNote(id) }
    }
    fun setRestoreTabsOnStart(enabled: Boolean) = viewModelScope.launch {
        prefsRepository.setRestoreTabsOnStart(enabled)
        if (!enabled) tabSessionStore.clear()
    }
    fun setLiveReaderModeEnabled(enabled: Boolean) = viewModelScope.launch { prefsRepository.setLiveReaderModeEnabled(enabled) }

    fun setSitePermissionDecision(origin: String, type: SitePermissionType, decision: SitePermissionDecision) {
        viewModelScope.launch { sitePermissionsStore.setDecision(origin, type, decision) }
    }

    fun revokeSitePermission(origin: String, type: SitePermissionType) {
        viewModelScope.launch { sitePermissionsStore.revoke(origin, type) }
    }

    fun clearAllSitePermissions() {
        viewModelScope.launch {
            sitePermissionsStore.clearAll()
            emitMessage("Cleared saved website permissions.")
        }
    }

    fun setDefaultHomeUrl(raw: String) {
        val trimmed = raw.trim()
        val value = if (trimmed.isEmpty()) "" else resolveUrlOrSearch(trimmed, readerPreferences.value.searchEngine)
        viewModelScope.launch {
            prefsRepository.setDefaultHomeUrl(value)
            emitMessage(getString(R.string.toast_updated))
        }
    }

    fun clearBrowserCache() {
        enqueueCommand(WebViewCommand.ClearCache(nextToken()))
        emitMessage(getString(R.string.toast_storage_cleared))
    }

    fun clearCookiesAndSiteData() {
        enqueueCommand(WebViewCommand.ClearCookiesAndSiteData(nextToken()))
        emitMessage(getString(R.string.toast_cookies_cleared))
    }

    private fun persistOpenTabs() {
        if (!readerPreferences.value.restoreTabsOnStart) return
        val state = _uiState.value
        viewModelScope.launch {
            tabSessionStore.saveSession(state.tabs, state.activeTabId)
        }
    }

    private fun refreshCurrentBookmarkFlag() {
        val tab = _uiState.value.activeTab
        val url = if (tab.isViewingOfflineArchive) tab.activeOfflinePage?.originalUrl.orEmpty() else tab.url
        viewModelScope.launch {
            val marked = url.startsWith("http") && browserDataRepository.isBookmarked(url)
            _uiState.update { it.copy(isCurrentUrlBookmarked = marked) }
        }
    }

    private fun updateActiveTab(transform: (BrowserTab) -> BrowserTab) {
        _uiState.update { state ->
            state.copy(
                tabs = state.tabs.map { tab ->
                    if (tab.id == state.activeTabId) transform(tab) else tab
                },
            )
        }
    }

    private fun enqueueCommand(command: WebViewCommand) {
        _uiState.update { it.copy(pendingCommands = it.pendingCommands + command) }
    }

    private fun nextToken(): Long = commandCounter.incrementAndGet()
    private fun emitMessage(message: String) { _toastMessages.tryEmit(message) }
    private fun getString(resId: Int, vararg args: Any): String =
        getApplication<Application>().getString(resId, *args)

    private fun checkInitialConnectivity(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val activeNetwork = cm.activeNetwork
        if (activeNetwork != null) {
            val status = com.example.data.network.NetworkStatusEvaluator.fromCapabilities(cm.getNetworkCapabilities(activeNetwork))
            if (status.isOnline) return true
        }
        val all = runCatching { cm.allNetworks }.getOrDefault(emptyArray())
        return all.any { net ->
            com.example.data.network.NetworkStatusEvaluator.fromCapabilities(cm.getNetworkCapabilities(net)).isOnline
        }
    }

    companion object {
        internal fun resolveUrlOrSearch(input: String, engine: SearchEngine): String {
            val trimmed = input.trim()
            if (trimmed.startsWith("https://", ignoreCase = true)) return trimmed
            if (trimmed.startsWith("http://", ignoreCase = true)) {
                return "https://" + trimmed.replaceFirst(Regex("^http://", RegexOption.IGNORE_CASE), "")
            }
            val looksLikeUrl = !trimmed.contains(' ') &&
                (trimmed.contains('.') || trimmed.startsWith("localhost", ignoreCase = true))
            return if (looksLikeUrl) {
                "https://$trimmed"
            } else {
                engine.buildSearchUrl(trimmed)
            }
        }
    }
}
