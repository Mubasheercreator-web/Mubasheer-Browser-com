package com.example.ui.components

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import android.content.Context
import android.print.PrintAttributes
import android.print.PrintManager
import com.example.data.AdTrackerBlocker
import com.example.data.CapturedPageSnapshot
import com.example.data.OfflineSnapshotStore
import com.example.data.ReaderPreferences
import com.example.data.ReaderScrollMode
import com.example.data.ReaderThemeMode
import com.example.data.network.NetworkStatus
import com.example.data.network.WebViewCachePolicy
import com.example.novel.NovelDetectionResult
import com.example.novel.NovelPageInspector
import com.example.ui.WebViewCommand
import java.io.ByteArrayInputStream
import java.io.File
import kotlin.math.abs

private const val DESKTOP_USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

private fun buildOfflineReaderCssScript(
    themeMode: ReaderThemeMode,
    lineHeightPercent: Int,
    sideMarginDp: Int,
): String {
    val lineHeight = (lineHeightPercent / 100.0).coerceIn(1.2, 2.2)
    val marginPx = sideMarginDp.coerceIn(6, 36)
    val (bgRule, textRule, headingRule, linkRule) = when (themeMode) {
        ReaderThemeMode.DARK -> arrayOf(
            "background: #1B1916 !important; color: #D6CCB9 !important;",
            "color: #D6CCB9 !important; background-color: transparent !important;",
            "color: #EFE6D5 !important;",
            "color: #7BB7FF !important;",
        )
        ReaderThemeMode.SEPIA -> arrayOf(
            "background: #F4ECD8 !important; color: #3B2F1E !important;",
            "color: #3B2F1E !important; background-color: transparent !important;",
            "color: #2A1F10 !important;",
            "color: #8C4A1C !important;",
        )
        ReaderThemeMode.LIGHT -> arrayOf(
            "background: #FAF9F6 !important; color: #1A1D21 !important;",
            "color: #1A1D21 !important; background-color: transparent !important;",
            "color: #0F1419 !important;",
            "color: #1A5FB4 !important;",
        )
    }

    return """
(function() {
  var id = 'mubasheer-reader-style';
  var existing = document.getElementById(id);
  if (existing) { existing.remove(); }
  var style = document.createElement('style');
  style.id = id;
  style.textContent =
    'html, body { ' +
      '$bgRule ' +
      'padding-left: ${marginPx}px !important; ' +
      'padding-right: ${marginPx}px !important; ' +
      'padding-top: 12px !important; ' +
      'padding-bottom: 48px !important; ' +
      'margin: 0 !important; ' +
      'max-width: 100% !important; ' +
      'box-sizing: border-box !important; ' +
      'overflow-x: hidden !important; ' +
    '} ' +
    'p, li, article, section, main, div { ' +
      '$textRule ' +
      'line-height: $lineHeight !important; ' +
      'max-width: 100% !important; ' +
      'box-sizing: border-box !important; ' +
    '} ' +
    'p { margin-bottom: 0.9em !important; } ' +
    'h1, h2, h3, h4 { $headingRule line-height: 1.35 !important; margin: 0.6em 0 0.5em !important; } ' +
    'a { $linkRule } ' +
    'img, video, iframe { max-width: 100% !important; height: auto !important; } ' +
    /* Minimize clutter from fixed/sticky website toolbars in offline reader mode */
    'header[style*="fixed"], footer[style*="fixed"], div[style*="position: fixed"], nav[style*="position: fixed"] { position: static !important; }';
  (document.head || document.documentElement).appendChild(style);
})();
"""
}

private const val REMOVE_READER_CSS = """
(function() {
  var existing = document.getElementById('mubasheer-reader-style');
  if (existing) { existing.remove(); }
})();
"""

private fun buildHorizontalPagedCssScript(
    themeMode: ReaderThemeMode,
    lineHeightPercent: Int,
    sideMarginDp: Int,
): String {
    val lineHeight = (lineHeightPercent / 100.0).coerceIn(1.2, 2.2)
    val marginPx = sideMarginDp.coerceIn(6, 36)
    val (bgRule, textRule, headingRule, linkRule) = when (themeMode) {
        ReaderThemeMode.DARK -> arrayOf(
            "background: #1B1916 !important; color: #D6CCB9 !important;",
            "color: #D6CCB9 !important; background-color: transparent !important;",
            "color: #EFE6D5 !important;",
            "color: #7BB7FF !important;",
        )
        ReaderThemeMode.SEPIA -> arrayOf(
            "background: #F4ECD8 !important; color: #3B2F1E !important;",
            "color: #3B2F1E !important; background-color: transparent !important;",
            "color: #2A1F10 !important;",
            "color: #8C4A1C !important;",
        )
        ReaderThemeMode.LIGHT -> arrayOf(
            "background: #FAF9F6 !important; color: #1A1D21 !important;",
            "color: #1A1D21 !important; background-color: transparent !important;",
            "color: #0F1419 !important;",
            "color: #1A5FB4 !important;",
        )
    }
    return """
(function() {
  var id = 'mubasheer-reader-style';
  var existing = document.getElementById(id);
  if (existing) { existing.remove(); }
  var style = document.createElement('style');
  style.id = id;
  style.textContent =
    'html, body { ' +
      '$bgRule ' +
      'padding: 16px ${marginPx}px 40px ${marginPx}px !important; ' +
      'margin: 0 !important; ' +
      'max-width: 100% !important; ' +
      'box-sizing: border-box !important; ' +
      'overflow-x: hidden !important; ' +
      'scroll-behavior: smooth !important; ' +
    '} ' +
    'p, li, article, section, main, div { ' +
      '$textRule ' +
      'line-height: $lineHeight !important; ' +
      'max-width: 100% !important; ' +
      'box-sizing: border-box !important; ' +
    '} ' +
    'p { margin-bottom: 0.9em !important; } ' +
    'h1, h2, h3, h4 { $headingRule line-height: 1.35 !important; margin: 0.6em 0 0.5em !important; } ' +
    'a { $linkRule } ' +
    'img, video, iframe { max-width: 100% !important; height: auto !important; } ' +
    'header[style*="fixed"], footer[style*="fixed"], div[style*="position: fixed"], nav[style*="position: fixed"] { position: static !important; }';
  (document.head || document.documentElement).appendChild(style);
})();
"""
}

private const val LIVE_READER_CSS_SCRIPT = """
(function() {
  var id = 'mubasheer-live-reader-style';
  var existing = document.getElementById(id);
  if (existing) { existing.remove(); }
  var style = document.createElement('style');
  style.id = id;
  style.textContent =
    'aside, nav, footer, [role="banner"], [class*="sidebar"], [class*="cookie"], [class*="popup"], [class*="modal"], [id*="ad-"], [class*="advert"] { display: none !important; } ' +
    'main, article, [role="main"], body { max-width: 720px !important; margin: 0 auto !important; padding: 12px 16px 48px !important; line-height: 1.68 !important; font-size: 18px !important; }';
  (document.head || document.documentElement).appendChild(style);
})();
"""

private const val REMOVE_LIVE_READER_CSS = """
(function() {
  var existing = document.getElementById('mubasheer-live-reader-style');
  if (existing) { existing.remove(); }
})();
"""

private const val WEB_DARK_FALLBACK_CSS = """
(function() {
  var id = 'mubasheer-web-dark-style';
  var existing = document.getElementById(id);
  if (existing) { existing.remove(); }
  var style = document.createElement('style');
  style.id = id;
  style.textContent =
    'html { filter: invert(0.92) hue-rotate(180deg) !important; background: #111 !important; } ' +
    'img, video, picture, canvas, svg { filter: invert(1) hue-rotate(180deg) !important; }';
  (document.head || document.documentElement).appendChild(style);
})();
"""

private const val REMOVE_WEB_DARK_FALLBACK_CSS = """
(function() {
  var existing = document.getElementById('mubasheer-web-dark-style');
  if (existing) { existing.remove(); }
})();
"""

@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
fun MubasheerWebView(
    preferences: ReaderPreferences,
    isViewingOfflineArchive: Boolean,
    isDesktopMode: Boolean,
    isIncognito: Boolean,
    pendingCommand: WebViewCommand?,
    onCommandConsumed: (Long) -> Unit,
    onPageStarted: (String) -> Unit,
    onProgressChanged: (Int) -> Unit,
    onTitleReceived: (String) -> Unit,
    onPageFinished: (url: String, title: String, canGoBack: Boolean, canGoForward: Boolean) -> Unit,
    onNavigationStateChanged: (canGoBack: Boolean, canGoForward: Boolean) -> Unit,
    onLoadError: (String) -> Unit,
    onArchiveSaved: (String?) -> Unit,
    onScrollProgressChanged: (Float) -> Unit,
    onDownloadRequested: (url: String, userAgent: String, contentDisposition: String, mimeType: String) -> Unit,
    onExternalLinkRequested: (String) -> Unit,
    onReaderSurfaceTapped: () -> Unit,
    keepWebViewActive: Boolean = false,
    isPickingNextArrow: Boolean = false,
    onNextArrowPicked: (selector: String, xPercent: Float, yPercent: Float) -> Unit = { _, _, _ -> },
    onPageSnapshotCaptured: (CapturedPageSnapshot?) -> Unit = {},
    onNovelPageInspected: (NovelDetectionResult) -> Unit = {},
    onNextChapterClicked: (String) -> Unit = {},
    networkStatus: NetworkStatus = NetworkStatus(),
    onPrevChapterRequested: () -> Unit = {},
    onNextChapterRequested: () -> Unit = {},
    onWebsitePermissionRequest: (PermissionRequest) -> Unit = { it.deny() },
    onShowFileChooserRequest: (ValueCallback<Array<Uri>>, WebChromeClient.FileChooserParams?) -> Boolean = { _, _ -> false },
    onFindMatchesUpdated: (activeOrdinal: Int, totalMatches: Int) -> Unit = { _, _ -> },
    onAdTrackerBlocked: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val currentPrefs by rememberUpdatedState(preferences)
    val currentNetworkStatus by rememberUpdatedState(networkStatus)
    val currentIsOffline by rememberUpdatedState(isViewingOfflineArchive)
    val currentIsDesktop by rememberUpdatedState(isDesktopMode)
    val currentIsIncognito by rememberUpdatedState(isIncognito)
    val currentKeepActive by rememberUpdatedState(keepWebViewActive)
    val currentIsPickingArrow by rememberUpdatedState(isPickingNextArrow)
    val currentOnNextArrowPicked by rememberUpdatedState(onNextArrowPicked)
    val currentOnPageStarted by rememberUpdatedState(onPageStarted)
    val currentOnProgressChanged by rememberUpdatedState(onProgressChanged)
    val currentOnTitleReceived by rememberUpdatedState(onTitleReceived)
    val currentOnPageFinished by rememberUpdatedState(onPageFinished)
    val currentOnNavChanged by rememberUpdatedState(onNavigationStateChanged)
    val currentOnLoadError by rememberUpdatedState(onLoadError)
    val currentOnArchiveSaved by rememberUpdatedState(onArchiveSaved)
    val currentOnScrollChanged by rememberUpdatedState(onScrollProgressChanged)
    val currentOnDownload by rememberUpdatedState(onDownloadRequested)
    val currentOnExternal by rememberUpdatedState(onExternalLinkRequested)
    val currentOnTapReader by rememberUpdatedState(onReaderSurfaceTapped)
    val currentOnPrevChapter by rememberUpdatedState(onPrevChapterRequested)
    val currentOnNextChapter by rememberUpdatedState(onNextChapterRequested)
    val currentOnWebPermRequest by rememberUpdatedState(onWebsitePermissionRequest)
    val currentOnFileChooser by rememberUpdatedState(onShowFileChooserRequest)
    val currentOnSnapshotCaptured by rememberUpdatedState(onPageSnapshotCaptured)
    val currentOnNovelInspected by rememberUpdatedState(onNovelPageInspected)
    val currentOnNextClicked by rememberUpdatedState(onNextChapterClicked)
    val currentOnFindMatches by rememberUpdatedState(onFindMatchesUpdated)
    val currentOnAdBlocked by rememberUpdatedState(onAdTrackerBlocked)
    var currentPageHost by remember { mutableStateOf("") }

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var lastHandledToken by remember { mutableLongStateOf(0L) }
    var pendingRestoreProgress by remember { mutableFloatStateOf(0f) }
    var dispatchingSyntheticTap by remember { mutableStateOf(false) }
    // Updated synchronously on LoadUrl/LoadOfflineFile/SwitchTab so Compose frame lag never blocks
    // live HTTP/HTTPS requests (which otherwise triggers site service workers to serve /index.html!).
    var allowRemoteNetwork by remember { mutableStateOf(!isViewingOfflineArchive) }
    val tabStateBundles = remember { mutableMapOf<String, Bundle>() }
    var defaultUserAgent by remember { mutableStateOf("") }

    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner, webViewRef) {
        val observer = LifecycleEventObserver { _, event ->
            val wv = webViewRef ?: return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_RESUME -> wv.onResume()
                Lifecycle.Event.ON_PAUSE -> if (!currentKeepActive) wv.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.apply {
                stopLoading()
                destroy()
            }
            webViewRef = null
            tabStateBundles.clear()
        }
    }

    LaunchedEffect(
        preferences.textZoom,
        preferences.javaScriptEnabled,
        preferences.loadImagesAutomatically,
        preferences.offlineOnlyMode,
        preferences.readerDarkTint,
        preferences.readerThemeMode,
        preferences.readerLineHeightPercent,
        preferences.readerSideMarginDp,
        preferences.readerScrollMode,
        preferences.webDarkMode,
        preferences.liveReaderModeEnabled,
        preferences.safeBrowsingEnabled,
        preferences.adBlockEnabled,
        preferences.networkMode,
        preferences.blockThirdPartyCookies,
        networkStatus.isOnline,
        networkStatus.isSlowConnection,
        networkStatus.isMetered,
        isDesktopMode,
        isIncognito,
        isViewingOfflineArchive,
        webViewRef,
    ) {
        val wv = webViewRef ?: return@LaunchedEffect
        applyWebSettings(
            webView = wv,
            prefs = preferences,
            networkStatus = networkStatus,
            desktopMode = isDesktopMode,
            defaultUserAgent = defaultUserAgent,
            isIncognito = isIncognito,
        )
        if (preferences.javaScriptEnabled) {
            if (isViewingOfflineArchive) {
                val script = if (preferences.readerScrollMode == ReaderScrollMode.HORIZONTAL) {
                    buildHorizontalPagedCssScript(
                        themeMode = preferences.readerThemeMode,
                        lineHeightPercent = preferences.readerLineHeightPercent,
                        sideMarginDp = preferences.readerSideMarginDp,
                    )
                } else {
                    buildOfflineReaderCssScript(
                        themeMode = preferences.readerThemeMode,
                        lineHeightPercent = preferences.readerLineHeightPercent,
                        sideMarginDp = preferences.readerSideMarginDp,
                    )
                }
                wv.evaluateJavascript(script, null)
                wv.evaluateJavascript(REMOVE_LIVE_READER_CSS, null)
                wv.evaluateJavascript(REMOVE_WEB_DARK_FALLBACK_CSS, null)
            } else {
                wv.evaluateJavascript(REMOVE_READER_CSS, null)
                wv.evaluateJavascript(
                    if (preferences.liveReaderModeEnabled) LIVE_READER_CSS_SCRIPT else REMOVE_LIVE_READER_CSS,
                    null,
                )
                val supportsAlgoDark = WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)
                if (preferences.webDarkMode && !supportsAlgoDark) {
                    wv.evaluateJavascript(WEB_DARK_FALLBACK_CSS, null)
                } else {
                    wv.evaluateJavascript(REMOVE_WEB_DARK_FALLBACK_CSS, null)
                }
            }
        }
    }

    LaunchedEffect(pendingCommand, webViewRef) {
        val command = pendingCommand ?: return@LaunchedEffect
        val wv = webViewRef ?: return@LaunchedEffect
        if (command.token <= lastHandledToken) return@LaunchedEffect
        lastHandledToken = command.token

        when (command) {
            is WebViewCommand.SwitchTab -> {
                if (command.oldTabId != null) {
                    val savedBundle = Bundle()
                    wv.saveState(savedBundle)
                    tabStateBundles[command.oldTabId] = savedBundle
                }
                applyWebSettings(wv, currentPrefs, currentNetworkStatus, command.desktopMode, defaultUserAgent, currentIsIncognito)
                val existingBundle = tabStateBundles[command.newTabId]
                if (existingBundle != null) {
                    wv.restoreState(existingBundle)
                    val restoredLocal = wv.url?.startsWith("file://") == true
                    allowRemoteNetwork = !restoredLocal
                    wv.settings.allowFileAccess = restoredLocal
                    currentOnNavChanged(wv.canGoBack(), wv.canGoForward())
                } else if (!command.targetUrl.isNullOrBlank()) {
                    val isLocal = command.targetUrl.startsWith("file://")
                    allowRemoteNetwork = !isLocal
                    wv.settings.allowFileAccess = isLocal
                    wv.loadUrl(command.targetUrl)
                } else {
                    allowRemoteNetwork = true
                    wv.loadUrl("about:blank")
                    wv.clearHistory()
                    currentOnNavChanged(false, false)
                }
            }

            is WebViewCommand.LoadUrl -> {
                pendingRestoreProgress = 0f
                allowRemoteNetwork = true
                applyWebSettings(wv, currentPrefs, currentNetworkStatus, command.desktopMode, defaultUserAgent, command.isIncognito)
                wv.settings.allowFileAccess = false
                wv.loadUrl(command.url)
            }

            is WebViewCommand.LoadOfflineFile -> {
                pendingRestoreProgress = command.initialScrollProgress
                allowRemoteNetwork = false
                wv.stopLoading()
                if (command.initialScrollProgress <= 0.02f) {
                    wv.scrollTo(0, 0)
                }
                applyWebSettings(wv, currentPrefs, currentNetworkStatus, false, defaultUserAgent, false)
                wv.settings.allowFileAccess = true
                wv.loadUrl(Uri.fromFile(File(command.absolutePath)).toString())
            }

            is WebViewCommand.GoBack -> {
                if (wv.canGoBack()) wv.goBack()
                currentOnNavChanged(wv.canGoBack(), wv.canGoForward())
            }

            is WebViewCommand.GoForward -> {
                if (wv.canGoForward()) wv.goForward()
                currentOnNavChanged(wv.canGoBack(), wv.canGoForward())
            }

            is WebViewCommand.Reload -> wv.reload()
            is WebViewCommand.StopLoading -> wv.stopLoading()

            is WebViewCommand.SaveOfflineArchive -> {
                wv.saveWebArchive(command.destinationPath, false) { savedPath ->
                    wv.post { currentOnArchiveSaved(savedPath) }
                }
            }

            is WebViewCommand.CapturePageSnapshot -> {
                val fallbackUrl = wv.url.orEmpty()
                val fallbackTitle = wv.title.orEmpty()
                if (!wv.settings.javaScriptEnabled) {
                    currentOnSnapshotCaptured(null)
                } else {
                    wv.evaluateJavascript(OfflineSnapshotStore.CAPTURE_SNAPSHOT_JS) { raw ->
                        val parsed = OfflineSnapshotStore.parseCapturedSnapshot(
                            rawJsResult = raw,
                            fallbackUrl = fallbackUrl,
                            fallbackTitle = fallbackTitle,
                            overrideNovelTitle = command.overrideNovelTitle,
                            overrideChapterTitle = command.overrideChapterTitle,
                        )
                        wv.post { currentOnSnapshotCaptured(parsed) }
                    }
                }
            }

            is WebViewCommand.InspectNovelPage -> {
                if (!wv.settings.javaScriptEnabled) {
                    currentOnNovelInspected(
                        NovelDetectionResult(
                            pageUrl = wv.url.orEmpty(),
                            pageTitle = wv.title.orEmpty(),
                            detectionNotes = listOf("JavaScript is disabled. Enable it in Settings to use AI Novel Mode."),
                        ),
                    )
                } else {
                    wv.evaluateJavascript(NovelPageInspector.INSPECT_PAGE_JS) { raw ->
                        val parsed = NovelPageInspector.parseInspectionResult(raw)
                        wv.post { currentOnNovelInspected(parsed) }
                    }
                }
            }

            is WebViewCommand.ClickNextChapter -> {
                val ctrl = command.control
                val script = NovelPageInspector.buildClickNextScript(ctrl)
                wv.evaluateJavascript(script) { raw ->
                    val status = NovelPageInspector.unwrapEvaluateJavascriptResult(raw)
                    wv.post {
                        if ((status == "NEED_NATIVE_TAP" || status == "NOT_FOUND") && ctrl.hasTapCoordinates) {
                            val tapX = (ctrl.tapXPercent ?: 0.9f) * wv.width.coerceAtLeast(1)
                            val tapY = (ctrl.tapYPercent ?: 0.92f) * wv.height.coerceAtLeast(1)
                            dispatchingSyntheticTap = true
                            val downTime = SystemClock.uptimeMillis()
                            val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, tapX, tapY, 0)
                            val up = MotionEvent.obtain(downTime, downTime + 45L, MotionEvent.ACTION_UP, tapX, tapY, 0)
                            runCatching {
                                wv.dispatchTouchEvent(down)
                                wv.dispatchTouchEvent(up)
                            }
                            down.recycle()
                            up.recycle()
                            dispatchingSyntheticTap = false
                            currentOnNextClicked("CLICKED")
                        } else {
                            currentOnNextClicked(status)
                        }
                    }
                }
            }

            is WebViewCommand.ClearCache -> wv.clearCache(true)

            is WebViewCommand.ClearCookiesAndSiteData -> {
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
                WebStorage.getInstance().deleteAllData()
                wv.clearCache(true)
            }

            is WebViewCommand.FindInPage -> {
                when {
                    command.forward != null -> wv.findNext(command.forward)
                    command.query.isBlank() -> {
                        wv.clearMatches()
                        currentOnFindMatches(0, 0)
                    }
                    else -> wv.findAllAsync(command.query)
                }
            }

            is WebViewCommand.ClearFindMatches -> {
                wv.clearMatches()
                currentOnFindMatches(0, 0)
            }

            is WebViewCommand.PrintSaveAsPdf -> {
                val printManager = wv.context.getSystemService(Context.PRINT_SERVICE) as? PrintManager
                val safeName = command.jobName.ifBlank { "Mubasheer_Page" }.take(60)
                if (printManager != null) {
                    val adapter = wv.createPrintDocumentAdapter(safeName)
                    runCatching {
                        printManager.print(safeName, adapter, PrintAttributes.Builder().build())
                    }
                }
            }
        }
        onCommandConsumed(command.token)
    }

    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                defaultUserAgent = settings.userAgentString.orEmpty()
                setBackgroundColor(0xFF101318.toInt())
                applyWebSettings(this, currentPrefs, currentNetworkStatus, currentIsDesktop, defaultUserAgent, currentIsIncognito)

                // Safe native gesture detector honoring Vertical vs Horizontal offline reading modes strictly
                val tapDetector = GestureDetector(
                    context,
                    object : GestureDetector.SimpleOnGestureListener() {
                        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                            if (!currentIsOffline) return false
                            val wv = webViewRef ?: return false
                            val w = wv.width.coerceAtLeast(1).toFloat()
                            val xRatio = e.x / w
                            if (currentPrefs.readerScrollMode == ReaderScrollMode.HORIZONTAL) {
                                when {
                                    xRatio < 0.28f -> {
                                        val pageStep = (wv.height * 0.85f).toInt()
                                        if (wv.scrollY <= 4) {
                                            currentOnPrevChapter()
                                        } else {
                                            wv.smoothScrollToY((wv.scrollY - pageStep).coerceAtLeast(0))
                                        }
                                        return true
                                    }
                                    xRatio > 0.72f -> {
                                        val maxScroll = ((wv.contentHeight * wv.scale) - wv.height).toInt().coerceAtLeast(0)
                                        val pageStep = (wv.height * 0.85f).toInt()
                                        if (wv.scrollY >= maxScroll - 8) {
                                            currentOnNextChapter()
                                        } else {
                                            wv.smoothScrollToY((wv.scrollY + pageStep).coerceAtMost(maxScroll))
                                        }
                                        return true
                                    }
                                    else -> {
                                        currentOnTapReader()
                                        return true
                                    }
                                }
                            } else {
                                // Vertical mode: tap toggles immersive reading cleanly
                                currentOnTapReader()
                                return false
                            }
                        }

                        override fun onFling(
                            e1: MotionEvent?,
                            e2: MotionEvent,
                            velocityX: Float,
                            velocityY: Float,
                        ): Boolean {
                            if (!currentIsOffline || currentPrefs.readerScrollMode != ReaderScrollMode.HORIZONTAL) {
                                return false
                            }
                            if (e1 == null) return false
                            val dx = e2.x - e1.x
                            val dy = e2.y - e1.y
                            // Require strong horizontal dominance so normal scrolling never misfires
                            if (abs(dx) > abs(dy) * 1.6f && abs(dx) > 120f && abs(velocityX) > 350f) {
                                if (dx < 0) currentOnNextChapter() else currentOnPrevChapter()
                                return true
                            }
                            return false
                        }
                    },
                )
                setOnTouchListener { view, event ->
                    if (currentIsPickingArrow && !dispatchingSyntheticTap) {
                        if (event.action == MotionEvent.ACTION_UP) {
                            val w = view.width.coerceAtLeast(1).toFloat()
                            val h = view.height.coerceAtLeast(1).toFloat()
                            val xPct = (event.x / w).coerceIn(0.01f, 0.99f)
                            val yPct = (event.y / h).coerceIn(0.01f, 0.99f)
                            val wv = view as WebView
                            if (wv.settings.javaScriptEnabled) {
                                wv.evaluateJavascript(NovelPageInspector.buildSelectorAtPointScript(xPct, yPct)) { raw ->
                                    val sel = NovelPageInspector.unwrapEvaluateJavascriptResult(raw)
                                    wv.post { currentOnNextArrowPicked(sel, xPct, yPct) }
                                }
                            } else {
                                currentOnNextArrowPicked("", xPct, yPct)
                            }
                        }
                        return@setOnTouchListener true // Capture calibration tap without leaving current chapter
                    }
                    if (currentIsOffline) {
                        tapDetector.onTouchEvent(event)
                    }
                    false // Always allow smooth native WebView scrolling & link taps
                }

                setOnScrollChangeListener { view, _, scrollY, _, _ ->
                    val wv = view as WebView
                    if (wv.progress < 100) return@setOnScrollChangeListener
                    val maxScroll = (wv.contentHeight * wv.scale - wv.height).coerceAtLeast(1f)
                    currentOnScrollChanged((scrollY / maxScroll).coerceIn(0f, 1f))
                }

                setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
                    currentOnDownload(url, userAgent, contentDisposition, mimeType)
                }

                setFindListener { activeMatchOrdinal, numberOfMatches, _ ->
                    currentOnFindMatches(activeMatchOrdinal, numberOfMatches)
                }

                webChromeClient = object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                        currentOnProgressChanged(newProgress)
                    }

                    override fun onReceivedTitle(view: WebView?, title: String?) {
                        if (!title.isNullOrBlank()) currentOnTitleReceived(title)
                    }

                    override fun onGeolocationPermissionsShowPrompt(
                        origin: String?,
                        callback: GeolocationPermissions.Callback?,
                    ) {
                        callback?.invoke(origin, currentPrefs.allowGeolocation, false)
                    }

                    override fun onPermissionRequest(request: PermissionRequest?) {
                        if (request == null) return
                        // Never auto-grant camera or microphone — escalate to explicit in-app dialog!
                        currentOnWebPermRequest(request)
                    }

                    override fun onShowFileChooser(
                        webView: WebView?,
                        filePathCallback: ValueCallback<Array<Uri>>?,
                        fileChooserParams: FileChooserParams?,
                    ): Boolean {
                        if (filePathCallback == null) return false
                        return currentOnFileChooser(filePathCallback, fileChooserParams)
                    }
                }

                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): Boolean {
                        val uri = request?.url ?: return true
                        val scheme = uri.scheme?.lowercase().orEmpty()
                        if (scheme == "file") {
                            val allowedPrefix = File(context.filesDir, "saved-pages").canonicalPath
                            val requestedPath = uri.path?.let { runCatching { File(it).canonicalPath }.getOrNull() }
                            return requestedPath == null || !requestedPath.startsWith(allowedPrefix)
                        }
                        if (scheme != "https" && scheme != "http" && scheme != "about") {
                            if (request.isForMainFrame) {
                                currentOnExternal(uri.toString())
                            }
                            return true
                        }
                        if (currentPrefs.offlineOnlyMode && scheme != "about") {
                            return true
                        }
                        // Never rewrite, strip, or block valid HTTP/HTTPS destinations or redirects
                        if (request.isForMainFrame) {
                            allowRemoteNetwork = true
                        }
                        return false
                    }

                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): WebResourceResponse? {
                        val reqUrl = request?.url?.toString().orEmpty()
                        val scheme = request?.url?.scheme?.lowercase().orEmpty()
                        // Strictly block remote network requests in offline-only mode OR while reading
                        // a saved offline archive (.html or legacy .mht). Checking `allowRemoteNetwork`
                        // prevents blocking requests during the transition back to live web browsing.
                        if ((currentPrefs.offlineOnlyMode || (!allowRemoteNetwork && currentIsOffline)) &&
                            (scheme == "http" || scheme == "https")
                        ) {
                            return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                        }
                        // Optional lightweight third-party ad & tracker blocking
                        if (currentPrefs.adBlockEnabled &&
                            request?.isForMainFrame != true &&
                            (scheme == "http" || scheme == "https") &&
                            AdTrackerBlocker.shouldBlock(reqUrl, currentPageHost)
                        ) {
                            view?.post { currentOnAdBlocked() }
                            return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                        }
                        return super.shouldInterceptRequest(view, request)
                    }

                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                        if (!url.isNullOrBlank() && url != "about:blank") {
                            if (url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)) {
                                allowRemoteNetwork = true
                                currentPageHost = Uri.parse(url).host.orEmpty()
                            }
                            currentOnPageStarted(url)
                        }
                        if (view != null) currentOnNavChanged(view.canGoBack(), view.canGoForward())
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        if (view == null || url == null || url == "about:blank") return
                        val isLocalFile = url.startsWith("file://")
                        if (currentPrefs.javaScriptEnabled) {
                            if (isLocalFile) {
                                view.evaluateJavascript(
                                    buildOfflineReaderCssScript(
                                        themeMode = currentPrefs.readerThemeMode,
                                        lineHeightPercent = currentPrefs.readerLineHeightPercent,
                                        sideMarginDp = currentPrefs.readerSideMarginDp,
                                    ),
                                    null,
                                )
                            }
                        }
                        if (isLocalFile) {
                            val targetRatio = pendingRestoreProgress
                            pendingRestoreProgress = 0f
                            view.postDelayed({
                                val maxScroll = (view.contentHeight * view.scale - view.height).coerceAtLeast(0f)
                                val scrollY = if (targetRatio > 0.02f) (maxScroll * targetRatio).toInt() else 0
                                view.scrollTo(0, scrollY)
                            }, 280L)
                        }
                        currentOnPageFinished(url, view.title.orEmpty(), view.canGoBack(), view.canGoForward())
                    }

                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: WebResourceError?,
                    ) {
                        if (request?.isForMainFrame != true) return
                        val desc = error?.description?.toString().orEmpty()
                        val code = error?.errorCode ?: 0
                        // Ignore aborted/cancelled navigations (common during rapid redirects and SPA transitions)
                        if (code == WebViewClient.ERROR_UNKNOWN && desc.contains("ERR_ABORTED", ignoreCase = true)) return
                        if (desc.contains("ERR_ABORTED", ignoreCase = true) || desc.contains("ERR_CACHE_MISS", ignoreCase = true)) return
                        currentOnLoadError(desc)
                    }
                }
                webViewRef = this
            }
        },
        update = { webView ->
            webViewRef = webView
        },
    )
}

private fun WebView.smoothScrollToY(targetY: Int) {
    post { scrollTo(0, targetY.coerceAtLeast(0)) }
}

private fun applyWebSettings(
    webView: WebView,
    prefs: ReaderPreferences,
    networkStatus: NetworkStatus,
    desktopMode: Boolean,
    defaultUserAgent: String,
    isIncognito: Boolean,
) {
    CookieManager.getInstance().apply {
        setAcceptCookie(!isIncognito)
        setAcceptThirdPartyCookies(webView, !isIncognito && !prefs.blockThirdPartyCookies)
    }
    webView.settings.apply {
        javaScriptEnabled = prefs.javaScriptEnabled
        domStorageEnabled = !isIncognito
        loadsImagesAutomatically = networkStatus.shouldLoadImages(prefs.networkMode, prefs.loadImagesAutomatically)
        builtInZoomControls = true
        displayZoomControls = false
        useWideViewPort = true
        loadWithOverviewMode = true
        textZoom = prefs.textZoom.coerceIn(75, 200)
        allowContentAccess = false
        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            safeBrowsingEnabled = prefs.safeBrowsingEnabled
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(this, prefs.webDarkMode)
        }
        if (desktopMode) {
            userAgentString = DESKTOP_USER_AGENT
        } else if (defaultUserAgent.isNotBlank()) {
            userAgentString = defaultUserAgent
        }
        val policy = networkStatus.preferredWebViewCachePolicy(prefs.networkMode)
        cacheMode = when {
            prefs.offlineOnlyMode -> WebSettings.LOAD_CACHE_ONLY
            isIncognito -> WebSettings.LOAD_NO_CACHE
            policy == WebViewCachePolicy.CACHE_ELSE_NETWORK -> WebSettings.LOAD_CACHE_ELSE_NETWORK
            else -> WebSettings.LOAD_DEFAULT
        }
    }
}
