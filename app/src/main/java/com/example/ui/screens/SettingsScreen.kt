package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Cookie
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.ui.platform.LocalContext
import com.example.R
import com.example.data.AppThemeMode
import com.example.data.NetworkPerformanceMode
import com.example.data.ReaderPreferences
import com.example.data.ReaderScrollMode
import com.example.data.ReaderThemeMode
import com.example.data.SavedPageEntity
import com.example.data.SearchEngine
import com.example.data.network.NetworkStatus
import com.example.ui.formatByteSize
import com.example.utils.AppShareHelper
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    preferences: ReaderPreferences,
    savedPages: List<SavedPageEntity>,
    onBack: () -> Unit,
    onSearchEngineChange: (SearchEngine) -> Unit,
    onThemeModeChange: (AppThemeMode) -> Unit,
    onDesktopModeChange: (Boolean) -> Unit,
    onTextZoomChange: (Int) -> Unit,
    onLineHeightChange: (Int) -> Unit,
    onSideMarginChange: (Int) -> Unit,
    onReaderDarkTintChange: (Boolean) -> Unit,
    onJavaScriptChange: (Boolean) -> Unit,
    onLoadImagesChange: (Boolean) -> Unit,
    onOfflineOnlyChange: (Boolean) -> Unit,
    onBlockThirdPartyCookiesChange: (Boolean) -> Unit,
    onAllowGeolocationChange: (Boolean) -> Unit,
    onConfirmExternalLinksChange: (Boolean) -> Unit,
    onDownloadNotificationsChange: (Boolean) -> Unit,
    onDefaultHomeUrlSave: (String) -> Unit,
    onOpenSavedPages: () -> Unit,
    onClearHistory: () -> Unit,
    onClearCookies: () -> Unit,
    onClearCache: () -> Unit,
    networkStatus: NetworkStatus = NetworkStatus(),
    sitePermissionsCount: Int = 0,
    onNetworkModeChange: (NetworkPerformanceMode) -> Unit = {},
    onReaderScrollModeChange: (ReaderScrollMode) -> Unit = {},
    onWebDarkModeChange: (Boolean) -> Unit = {},
    onSafeBrowsingChange: (Boolean) -> Unit = {},
    onSearchSuggestionsChange: (Boolean) -> Unit = {},
    onRestoreTabsChange: (Boolean) -> Unit = {},
    onLiveReaderModeChange: (Boolean) -> Unit = {},
    onOpenWebsitePermissions: () -> Unit = {},
    onReaderThemeModeChange: (ReaderThemeMode) -> Unit = {},
    onAutoNextChapterChange: (Boolean) -> Unit = {},
    onAdBlockChange: (Boolean) -> Unit = {},
    onResetDataSaverStats: () -> Unit = {},
    onShowMessage: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var homeUrlDraft by remember(preferences.defaultHomeUrl) { mutableStateOf(preferences.defaultHomeUrl) }
    val totalArchiveBytes = remember(savedPages) { savedPages.sumOf { it.fileSizeBytes } }
    val logoPreview = if (LocalInspectionMode.current) painterResource(R.drawable.mubasheer_browser_logo_1798561662504) else null

    Box(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.TopCenter) {
        Column(modifier = Modifier.fillMaxSize().widthIn(max = 760.dp)) {
            Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                    }
                    Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Search Engine & Homepage
                item {
                    SettingsCard(title = stringResource(R.string.settings_section_search)) {
                        Text(stringResource(R.string.settings_search_engine), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            SearchEngine.entries.forEach { engine ->
                                FilterChip(
                                    selected = preferences.searchEngine == engine,
                                    onClick = { onSearchEngineChange(engine) },
                                    label = { Text(engine.displayName) },
                                    modifier = Modifier.testTag("engine_chip_${engine.id}"),
                                )
                            }
                        }
                        SettingsLine()
                        SettingSwitch(
                            "Search suggestions",
                            "Smart debounced suggestions (auto-paused in Data Saver & private tabs)",
                            preferences.searchSuggestionsEnabled,
                            onSearchSuggestionsChange,
                        )
                        SettingsLine()
                        Text(stringResource(R.string.settings_default_home), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                        Text(stringResource(R.string.settings_default_home_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedTextField(
                            value = homeUrlDraft,
                            onValueChange = { homeUrlDraft = it },
                            singleLine = true,
                            placeholder = { Text("https://www.google.com") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            Button(onClick = { onDefaultHomeUrlSave(homeUrlDraft) }, modifier = Modifier.height(48.dp)) {
                                Text(stringResource(R.string.action_save))
                            }
                        }
                    }
                }

                // Speed, Network & VPN Compatibility
                item {
                    SettingsCard(title = "Speed, Network & VPN") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(Icons.Filled.Wifi, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Column {
                                Text(
                                    text = "Status: ${networkStatus.transportLabel}",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "Android VPN connections are supported automatically with zero warnings.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        SettingsLine()
                        Text("Network performance mode", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            NetworkPerformanceMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = preferences.networkMode == mode,
                                    onClick = { onNetworkModeChange(mode) },
                                    label = { Text(mode.label) },
                                    modifier = Modifier.testTag("network_mode_${mode.id}"),
                                )
                            }
                        }
                        Text(
                            text = preferences.networkMode.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // Appearance
                item {
                    SettingsCard(title = stringResource(R.string.settings_section_appearance)) {
                        Text(stringResource(R.string.settings_theme_mode), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AppThemeMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = preferences.themeMode == mode,
                                    onClick = { onThemeModeChange(mode) },
                                    label = { Text(mode.label) },
                                    modifier = Modifier.testTag("theme_chip_${mode.id}"),
                                )
                            }
                        }
                        SettingsLine()
                        SettingSwitch(
                            "Dark mode for websites",
                            "Applies algorithmic darkening on supported web pages",
                            preferences.webDarkMode,
                            onWebDarkModeChange,
                        )
                    }
                }

                // Offline Novel Reader
                item {
                    SettingsCard(title = stringResource(R.string.settings_section_reading)) {
                        Text("Reading scroll mode", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ReaderScrollMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = preferences.readerScrollMode == mode,
                                    onClick = { onReaderScrollModeChange(mode) },
                                    label = { Text(mode.label) },
                                    modifier = Modifier.testTag("scroll_mode_${mode.id}"),
                                )
                            }
                        }
                        Text(
                            text = if (preferences.readerScrollMode == ReaderScrollMode.HORIZONTAL) {
                                "Swipe left/right or tap edges to turn pages & chapters. Tap center for full-screen."
                            } else {
                                "Smooth continuous vertical scrolling. Tap page for full-screen reading."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        SettingsLine()
                        SettingSlider(stringResource(R.string.settings_text_zoom), "${preferences.textZoom}%", preferences.textZoom.toFloat(), 75f..200f) {
                            onTextZoomChange((it / 5f).roundToInt() * 5)
                        }
                        SettingSlider(stringResource(R.string.settings_line_height), "${preferences.readerLineHeightPercent}%", preferences.readerLineHeightPercent.toFloat(), 120f..220f) {
                            onLineHeightChange((it / 5f).roundToInt() * 5)
                        }
                        SettingSlider(stringResource(R.string.settings_side_margin), "${preferences.readerSideMarginDp}dp", preferences.readerSideMarginDp.toFloat(), 6f..36f) {
                            onSideMarginChange(it.roundToInt())
                        }
                        SettingSwitch(stringResource(R.string.settings_reader_dim), stringResource(R.string.settings_reader_dim_desc), preferences.readerDarkTint, onReaderDarkTintChange)
                        SettingsLine()
                        Text("Reader color theme", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ReaderThemeMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = preferences.readerThemeMode == mode,
                                    onClick = { onReaderThemeModeChange(mode) },
                                    label = { Text(mode.label) },
                                    modifier = Modifier.testTag("settings_reader_theme_${mode.id}"),
                                )
                            }
                        }
                        SettingsLine()
                        SettingSwitch(
                            "Auto next chapter",
                            "Show quick next-chapter transition automatically when finishing a saved chapter",
                            preferences.autoNextChapter,
                            onAutoNextChapterChange,
                        )
                        SettingSwitch("Live article reader mode", "Simplify cluttered live webpages for easier reading", preferences.liveReaderModeEnabled, onLiveReaderModeChange)
                    }
                }

                // Browsing & Downloads
                item {
                    SettingsCard(title = stringResource(R.string.settings_section_browser)) {
                        SettingSwitch(
                            "Restore tabs on restart",
                            "Reopen your previous normal tabs when launching Mubasheer Browser",
                            preferences.restoreTabsOnStart,
                            onRestoreTabsChange,
                        )
                        SettingsLine()
                        SettingSwitch(stringResource(R.string.settings_desktop_mode), stringResource(R.string.settings_desktop_mode_desc), preferences.desktopMode, onDesktopModeChange)
                        SettingsLine()
                        SettingSwitch(stringResource(R.string.settings_javascript), stringResource(R.string.settings_javascript_desc), preferences.javaScriptEnabled, onJavaScriptChange)
                        SettingsLine()
                        SettingSwitch(stringResource(R.string.settings_images), stringResource(R.string.settings_images_desc), preferences.loadImagesAutomatically, onLoadImagesChange)
                        SettingsLine()
                        SettingSwitch(stringResource(R.string.settings_offline_only), stringResource(R.string.settings_offline_only_desc), preferences.offlineOnlyMode, onOfflineOnlyChange)
                        SettingsLine()
                        SettingSwitch(stringResource(R.string.settings_ask_downloads), stringResource(R.string.settings_ask_downloads_desc), preferences.showDownloadNotifications, onDownloadNotificationsChange)
                    }
                }

                // Privacy & Security Dashboard
                item {
                    SettingsCard(title = stringResource(R.string.settings_section_privacy)) {
                        SettingSwitch(
                            "Mubasheer Safe Browsing",
                            "Warns before phishing or malware sites (uses built-in WebView protection + optional Google Safe Browsing v4)",
                            preferences.safeBrowsingEnabled,
                            onSafeBrowsingChange,
                        )
                        SettingsLine()
                        SettingSwitch(
                            "Ad & Tracker Blocker",
                            "Blocks known third-party ad/tracker domains on-device to speed up browsing and save data",
                            preferences.adBlockEnabled,
                            onAdBlockChange,
                        )
                        if (preferences.estimatedBlockedRequests > 0L) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "Blocked ${preferences.estimatedBlockedRequests} trackers (~${formatByteSize(preferences.estimatedBytesSaved)} est. saved)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f),
                                )
                                OutlinedButton(onClick = onResetDataSaverStats, modifier = Modifier.height(48.dp)) {
                                    Text("Reset")
                                }
                            }
                        }
                        SettingsLine()
                        SettingSwitch(stringResource(R.string.settings_block_cookies), stringResource(R.string.settings_block_cookies_desc), preferences.blockThirdPartyCookies, onBlockThirdPartyCookiesChange)
                        SettingsLine()
                        SettingSwitch(stringResource(R.string.settings_allow_location), stringResource(R.string.settings_allow_location_desc), preferences.allowGeolocation, onAllowGeolocationChange)
                        SettingsLine()
                        SettingSwitch(stringResource(R.string.settings_confirm_external), stringResource(R.string.settings_confirm_external_desc), preferences.confirmExternalLinks, onConfirmExternalLinksChange)
                        SettingsLine()
                        OutlinedButton(
                            onClick = onOpenWebsitePermissions,
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("settings_website_permissions_button"),
                        ) {
                            Icon(Icons.Filled.Security, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                if (sitePermissionsCount > 0) "Website Permissions ($sitePermissionsCount)"
                                else "Website Permissions",
                            )
                        }
                        OutlinedButton(onClick = onClearHistory, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                            Icon(Icons.Filled.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.settings_clear_history))
                        }
                        OutlinedButton(onClick = onClearCookies, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                            Icon(Icons.Filled.Cookie, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.settings_clear_cookies))
                        }
                        OutlinedButton(onClick = onClearCache, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                            Icon(Icons.Filled.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.settings_clear_cache))
                        }
                        Text(stringResource(R.string.settings_clear_cache_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                // Offline Storage
                item {
                    SettingsCard(title = stringResource(R.string.settings_section_storage)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(Icons.Filled.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(22.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(stringResource(R.string.settings_archive_path), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                                Text(stringResource(R.string.settings_archive_path_value), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(stringResource(R.string.library_storage_summary, savedPages.size, formatByteSize(totalArchiveBytes)), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                        OutlinedButton(onClick = onOpenSavedPages, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                            Text(stringResource(R.string.action_saved_pages))
                        }
                    }
                }

                // About Mubasheer Browser with official logo
                item {
                    SettingsCard(title = stringResource(R.string.settings_section_about)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            AsyncImage(
                                model = R.drawable.mubasheer_browser_logo_1798561662504,
                                contentDescription = stringResource(R.string.cd_brand_logo),
                                placeholder = logoPreview,
                                error = logoPreview,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(56.dp).clip(CircleShape),
                            )
                            Column {
                                Text(stringResource(R.string.brand_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                                Text(stringResource(R.string.settings_version), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Text(stringResource(R.string.settings_about_desc), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        SettingsLine()
                        Text("Share Mubasheer Browser", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                        val shareInfo = remember(context) { AppShareHelper.inspectAppForSharing(context) }
                        Text(
                            text = if (shareInfo.isDebugBuild) {
                                "This is a debug build — direct APK sharing is safely disabled so only release-signed builds are distributed. Share the official download link below."
                            } else {
                                "Share the official download website link or send the release-signed APK securely via Android FileProvider."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(
                            onClick = { AppShareHelper.shareOfficialLink(context) },
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("settings_share_link_button"),
                        ) {
                            Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Share Official Download Link")
                        }
                        if (!shareInfo.isDebugBuild) {
                            OutlinedButton(
                                onClick = {
                                    AppShareHelper.shareReleaseApkIfAllowed(context).onFailure {
                                        onShowMessage(it.message ?: "Could not share APK.")
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("settings_share_apk_button"),
                            ) {
                                Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Share Release APK (${String.format("%.1f MB", shareInfo.apkSizeMb)})")
                            }
                        }
                        Text(
                            text = "Tip: Some Android launchers show an app-info Share action on long-press, depending on OS version and OEM launcher.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            content()
        }
    }
}

@Composable
private fun SettingSlider(label: String, valueText: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            Text(valueText, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        Slider(value = value, onValueChange = onChange, valueRange = range)
    }
}

@Composable
private fun SettingSwitch(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun SettingsLine() {
    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
}
