package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FindInPage
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.ChapterNeighbors
import com.example.data.SearchEngine
import com.example.ui.SaveNotificationBanner
import com.example.ui.SaveStatusType
import com.example.ui.theme.NovelReaderBar
import com.example.ui.theme.NovelReaderText
import com.example.ui.theme.OfflineEmeraldBright
import com.example.ui.theme.PrivateContainer
import com.example.ui.theme.PrivatePurple

/**
 * Slim single-row Opera/Chrome-style top omnibox giving maximum vertical reading space.
 */
@Composable
fun MubasheerOmniboxBar(
    urlInput: String,
    activeUrl: String,
    isIncognito: Boolean,
    isOfflineArchive: Boolean,
    isLoading: Boolean,
    loadProgress: Int,
    searchEngine: SearchEngine,
    isSavingArchive: Boolean = false,
    onUrlChange: (String) -> Unit,
    onClearUrl: () -> Unit,
    onSubmit: () -> Unit,
    onReloadOrStop: () -> Unit,
    onSaveOffline: () -> Unit = {},
    onExitOfflineToLive: () -> Unit,
    onExpandAddressBar: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val barColor = when {
        isIncognito -> PrivateContainer
        isOfflineArchive -> NovelReaderBar
        else -> MaterialTheme.colorScheme.surface
    }
    val isHttps = activeUrl.startsWith("https://", ignoreCase = true)

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = barColor,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (!isOfflineArchive) {
                    IconButton(
                        onClick = onSaveOffline,
                        enabled = !isSavingArchive,
                        modifier = Modifier.testTag("toolbar_save_offline_button"),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(OfflineEmeraldBright.copy(alpha = 0.16f))
                                .border(
                                    width = 1.dp,
                                    color = OfflineEmeraldBright.copy(alpha = 0.45f),
                                    shape = CircleShape,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (isSavingArchive) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = OfflineEmeraldBright,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.SaveAlt,
                                    contentDescription = stringResource(R.string.cd_save_offline),
                                    tint = OfflineEmeraldBright,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                        }
                    }
                } else {
                    Spacer(modifier = Modifier.width(6.dp))
                }

                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp),
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(
                        1.dp,
                        when {
                            isIncognito -> PrivatePurple.copy(alpha = 0.5f)
                            isOfflineArchive -> OfflineEmeraldBright.copy(alpha = 0.4f)
                            else -> MaterialTheme.colorScheme.outline
                        },
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = when {
                                isOfflineArchive -> Icons.Filled.CloudOff
                                isIncognito -> Icons.Filled.VisibilityOff
                                isHttps -> Icons.Filled.Lock
                                else -> Icons.Filled.Search
                            },
                            contentDescription = null,
                            tint = when {
                                isOfflineArchive -> OfflineEmeraldBright
                                isIncognito -> PrivatePurple
                                isHttps -> OfflineEmeraldBright
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            if (onExpandAddressBar != null) {
                                Text(
                                    text = urlInput.ifEmpty {
                                        stringResource(R.string.search_hint_format, searchEngine.displayName)
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (urlInput.isEmpty()) {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(onClick = onExpandAddressBar)
                                        .padding(vertical = 10.dp)
                                        .testTag("omnibox_input"),
                                )
                            } else {
                                if (urlInput.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.search_hint_format, searchEngine.displayName),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                BasicTextField(
                                    value = urlInput,
                                    onValueChange = onUrlChange,
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                                        color = MaterialTheme.colorScheme.onSurface,
                                    ),
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Uri,
                                        imeAction = ImeAction.Search,
                                    ),
                                    keyboardActions = KeyboardActions(
                                        onSearch = { onSubmit() },
                                        onGo = { onSubmit() },
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("omnibox_input"),
                                )
                            }
                        }

                        if (urlInput.isNotEmpty()) {
                            IconButton(
                                onClick = onClearUrl,
                                modifier = Modifier.testTag("omnibox_clear_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = stringResource(R.string.cd_clear_url),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        } else {
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                    }
                }

                if (isOfflineArchive) {
                    TextButton(
                        onClick = onExitOfflineToLive,
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier.testTag("live_web_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.OpenInBrowser,
                            contentDescription = null,
                            tint = OfflineEmeraldBright,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Live",
                            style = MaterialTheme.typography.labelMedium,
                            color = OfflineEmeraldBright,
                        )
                    }
                } else {
                    IconButton(
                        onClick = onReloadOrStop,
                        modifier = Modifier.testTag("omnibox_reload_button"),
                    ) {
                        Icon(
                            imageVector = if (isLoading) Icons.Filled.Close else Icons.Filled.Refresh,
                            contentDescription = stringResource(if (isLoading) R.string.cd_stop else R.string.cd_reload),
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            if (isLoading) {
                LinearProgressIndicator(
                    progress = { (loadProgress / 100f).coerceIn(0.08f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp),
                    color = if (isIncognito) PrivatePurple else MaterialTheme.colorScheme.primary,
                    trackColor = barColor,
                )
            } else {
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                )
            }
        }
    }
}

/**
 * Non-overlapping top notification banner shown directly beneath the omnibox toolbar
 * for offline page saving status updates.
 */
@Composable
fun SaveStatusTopBanner(
    banner: SaveNotificationBanner,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val containerColor = when (banner.type) {
        SaveStatusType.SAVING -> MaterialTheme.colorScheme.primaryContainer
        SaveStatusType.SUCCESS -> MaterialTheme.colorScheme.secondaryContainer
        SaveStatusType.ERROR -> MaterialTheme.colorScheme.errorContainer
    }
    val contentColor = when (banner.type) {
        SaveStatusType.SAVING -> MaterialTheme.colorScheme.onPrimaryContainer
        SaveStatusType.SUCCESS -> MaterialTheme.colorScheme.onSecondaryContainer
        SaveStatusType.ERROR -> MaterialTheme.colorScheme.onErrorContainer
    }
    val accentColor = when (banner.type) {
        SaveStatusType.SAVING -> MaterialTheme.colorScheme.primary
        SaveStatusType.SUCCESS -> OfflineEmeraldBright
        SaveStatusType.ERROR -> MaterialTheme.colorScheme.error
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("save_status_top_banner"),
        color = containerColor,
        tonalElevation = 2.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when (banner.type) {
                    SaveStatusType.SAVING -> CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = accentColor,
                    )
                    SaveStatusType.SUCCESS -> Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(20.dp),
                    )
                    SaveStatusType.ERROR -> Icon(
                        imageVector = Icons.Filled.ErrorOutline,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(20.dp),
                    )
                }

                Text(
                    text = banner.message,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = contentColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("save_status_banner_dismiss"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.action_close),
                        tint = contentColor.copy(alpha = 0.8f),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            HorizontalDivider(
                thickness = 1.dp,
                color = accentColor.copy(alpha = 0.35f),
            )
        }
    }
}

/**
 * Slim docked Previous / Next chapter navigation strip exclusively for the Offline Novel Reader.
 */
@Composable
fun OfflineChapterBar(
    neighbors: ChapterNeighbors,
    warmDarkReader: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onOpenReaderSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg = if (warmDarkReader) NovelReaderBar else MaterialTheme.colorScheme.surface
    val fg = if (warmDarkReader) NovelReaderText else MaterialTheme.colorScheme.onSurface
    val muted = fg.copy(alpha = 0.35f)

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = bg,
    ) {
        Column {
            HorizontalDivider(thickness = 0.5.dp, color = fg.copy(alpha = 0.14f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                TextButton(
                    onClick = onPrevious,
                    enabled = neighbors.previous != null,
                    modifier = Modifier.testTag("prev_chapter_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.action_prev_chapter),
                        tint = if (neighbors.previous != null) fg else muted,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Previous",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (neighbors.previous != null) fg else muted,
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (neighbors.totalInNovel > 0) {
                        Text(
                            text = "${neighbors.currentIndex + 1} / ${neighbors.totalInNovel}",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = fg.copy(alpha = 0.78f),
                            modifier = Modifier.testTag("offline_page_position"),
                        )
                    }
                    IconButton(
                        onClick = onOpenReaderSettings,
                        modifier = Modifier.testTag("reader_bar_settings_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Tune,
                            contentDescription = stringResource(R.string.action_reader_mode),
                            tint = fg,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }

                TextButton(
                    onClick = onNext,
                    enabled = neighbors.next != null,
                    modifier = Modifier.testTag("next_chapter_button"),
                ) {
                    Text(
                        text = "Next",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (neighbors.next != null) fg else muted,
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = stringResource(R.string.action_next_chapter),
                        tint = if (neighbors.next != null) fg else muted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

/**
 * Single sleek Opera Mini / Chrome bottom toolbar with live Tab count badge & Menu trigger.
 */
@Composable
fun MubasheerBottomToolbar(
    canGoBack: Boolean,
    canGoForward: Boolean,
    isHome: Boolean,
    openTabCount: Int,
    isIncognito: Boolean,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onHome: () -> Unit,
    onTabs: () -> Unit,
    onMenu: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = if (isIncognito) PrivateContainer else MaterialTheme.colorScheme.surface,
    ) {
        Column {
            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceAround,
            ) {
                IconButton(
                    onClick = onBack,
                    enabled = !isHome,
                    modifier = Modifier.testTag("nav_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = if (!isHome || canGoBack) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                        },
                        modifier = Modifier.size(22.dp),
                    )
                }

                IconButton(
                    onClick = onForward,
                    enabled = canGoForward && !isHome,
                    modifier = Modifier.testTag("nav_forward_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = stringResource(R.string.cd_forward),
                        tint = if (canGoForward && !isHome) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                        },
                        modifier = Modifier.size(22.dp),
                    )
                }

                IconButton(
                    onClick = onHome,
                    modifier = Modifier.testTag("nav_home_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Home,
                        contentDescription = stringResource(R.string.cd_home),
                        tint = if (isHome) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier.size(23.dp),
                    )
                }

                IconButton(
                    onClick = onTabs,
                    modifier = Modifier.testTag("nav_tabs_button"),
                ) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .border(
                                width = 1.8.dp,
                                color = MaterialTheme.colorScheme.onSurface,
                                shape = RoundedCornerShape(6.dp),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (openTabCount > 99) "99" else openTabCount.toString(),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.sp,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }

                IconButton(
                    onClick = onMenu,
                    modifier = Modifier.testTag("nav_menu_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Menu,
                        contentDescription = stringResource(R.string.cd_more_menu),
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserMenuSheet(
    canSaveOffline: Boolean,
    isBookmarked: Boolean,
    isDesktopMode: Boolean,
    savedPageCount: Int,
    onDismiss: () -> Unit,
    onSaveOffline: () -> Unit,
    onToggleBookmark: () -> Unit,
    onToggleDesktopMode: () -> Unit,
    onNewTab: () -> Unit,
    onNewPrivateTab: () -> Unit,
    onOpenSavedPages: () -> Unit,
    onOpenNovelMode: () -> Unit = {},
    novelModeBadge: String? = null,
    onOpenMusicDiscovery: () -> Unit = {},
    onOpenBookmarks: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenReaderSettings: () -> Unit,
    onOpenSettings: () -> Unit,
    canRestoreClosedTab: Boolean = false,
    onRestoreClosedTab: () -> Unit = {},
    onFindInPage: () -> Unit = {},
    onSaveAsPdf: () -> Unit = {},
    onTranslatePage: () -> Unit = {},
    onSharePage: () -> Unit = {},
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Quick Action Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MenuQuickTile(
                    icon = Icons.Filled.SaveAlt,
                    label = "Save Offline",
                    enabled = canSaveOffline,
                    accent = OfflineEmeraldBright,
                    onClick = onSaveOffline,
                    modifier = Modifier.weight(1f).testTag("menu_save_offline"),
                )
                MenuQuickTile(
                    icon = if (isBookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                    label = if (isBookmarked) "Saved" else "Bookmark",
                    onClick = onToggleBookmark,
                    modifier = Modifier.weight(1f).testTag("menu_bookmark"),
                )
                MenuQuickTile(
                    icon = if (isDesktopMode) Icons.Filled.PhoneAndroid else Icons.Filled.DesktopWindows,
                    label = if (isDesktopMode) "Mobile" else "Desktop",
                    onClick = onToggleDesktopMode,
                    modifier = Modifier.weight(1f).testTag("menu_desktop_mode"),
                )
                MenuQuickTile(
                    icon = Icons.Filled.Add,
                    label = "New Tab",
                    onClick = onNewTab,
                    modifier = Modifier.weight(1f).testTag("menu_new_tab"),
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

            MenuListRow(Icons.Filled.VisibilityOff, stringResource(R.string.action_new_incognito_tab), onClick = onNewPrivateTab)
            MenuListRow(
                Icons.Filled.LibraryBooks,
                stringResource(R.string.action_saved_pages),
                badgeText = if (savedPageCount > 0) savedPageCount.toString() else null,
                accent = OfflineEmeraldBright,
                onClick = onOpenSavedPages,
            )
            MenuListRow(
                Icons.Filled.AutoStories,
                stringResource(R.string.ai_novel_mode_title),
                badgeText = novelModeBadge,
                accent = OfflineEmeraldBright,
                onClick = onOpenNovelMode,
            )
            MenuListRow(
                Icons.Filled.MusicNote,
                "Music Discovery",
                onClick = onOpenMusicDiscovery,
            )
            MenuListRow(Icons.Filled.Bookmarks, stringResource(R.string.action_bookmarks), onClick = onOpenBookmarks)
            MenuListRow(Icons.Filled.History, stringResource(R.string.action_history), onClick = onOpenHistory)
            MenuListRow(Icons.Filled.Download, stringResource(R.string.action_downloads), onClick = onOpenDownloads)
            if (canRestoreClosedTab) {
                MenuListRow(Icons.Filled.Restore, "Restore closed tab", onClick = onRestoreClosedTab)
            }
            MenuListRow(Icons.Filled.FindInPage, "Find in page", onClick = onFindInPage)
            MenuListRow(Icons.Filled.PictureAsPdf, "Save page as PDF", onClick = onSaveAsPdf)
            MenuListRow(Icons.Filled.Translate, "Translate page", onClick = onTranslatePage)
            MenuListRow(Icons.Filled.Share, "Share webpage", onClick = onSharePage)
            MenuListRow(Icons.Filled.Tune, stringResource(R.string.action_reader_mode), onClick = onOpenReaderSettings)
            MenuListRow(Icons.Filled.Settings, stringResource(R.string.action_settings), onClick = onOpenSettings)

            Spacer(modifier = Modifier.height(14.dp))
        }
    }
}

@Composable
private fun MenuQuickTile(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accent: androidx.compose.ui.graphics.Color? = null,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(68.dp),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = when {
                    !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                    accent != null -> accent
                    else -> MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.size(22.dp),
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun MenuListRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    badgeText: String? = null,
    accent: androidx.compose.ui.graphics.Color? = null,
) {
    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().height(48.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent ?: MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(21.dp),
            )
            Spacer(modifier = Modifier.width(14.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (badgeText != null) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = OfflineEmeraldBright,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
        }
    }
}
