package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Deselect
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.LibrarySortMode
import com.example.data.SavedPageEntity
import com.example.ui.LibraryFilter
import com.example.ui.components.SavedPageCard
import com.example.ui.formatByteSize

@Composable
fun LibraryScreen(
    allPages: List<SavedPageEntity>,
    filteredPages: List<SavedPageEntity>,
    searchQuery: String,
    activeFilter: LibraryFilter,
    sortMode: LibrarySortMode,
    onBack: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onFilterSelected: (LibraryFilter) -> Unit,
    onSortModeSelected: (LibrarySortMode) -> Unit,
    onOpenOffline: (SavedPageEntity) -> Unit,
    onOpenLive: (SavedPageEntity) -> Unit,
    onToggleBookmark: (SavedPageEntity) -> Unit,
    onRenameConfirmed: (SavedPageEntity, String, String) -> Unit,
    onDeleteConfirmed: (SavedPageEntity) -> Unit,
    onDeleteSelectedConfirmed: (List<SavedPageEntity>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var pagePendingRename by remember { mutableStateOf<SavedPageEntity?>(null) }
    var pagePendingDelete by remember { mutableStateOf<SavedPageEntity?>(null) }
    var selectedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var showBulkDeleteConfirm by remember { mutableStateOf(false) }
    var sortMenuExpanded by remember { mutableStateOf(false) }

    val selectionMode = selectedIds.isNotEmpty()
    val totalBytes = remember(allPages) { allPages.sumOf { it.fileSizeBytes } }
    val allVisibleIds = remember(filteredPages) { filteredPages.map { it.id }.toSet() }
    val allVisibleSelected = filteredPages.isNotEmpty() && allVisibleIds.all { it in selectedIds }

    // Prune any IDs that were deleted outside selection mode
    LaunchedEffect(allPages) {
        val existingIds = allPages.map { it.id }.toSet()
        val pruned = selectedIds.intersect(existingIds)
        if (pruned.size != selectedIds.size) {
            selectedIds = pruned
        }
    }

    BackHandler(enabled = selectionMode) {
        selectedIds = emptySet()
    }

    val toggleSelection: (Long) -> Unit = { id ->
        selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(modifier = Modifier.fillMaxSize().widthIn(max = 760.dp)) {
            Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (selectionMode) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("library_selection_bar"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(
                                onClick = { selectedIds = emptySet() },
                                modifier = Modifier.testTag("selection_cancel_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = stringResource(R.string.action_cancel),
                                )
                            }
                            Text(
                                text = "${selectedIds.size} selected",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = {
                                    selectedIds = if (allVisibleSelected) {
                                        emptySet()
                                    } else {
                                        selectedIds + allVisibleIds
                                    }
                                },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("selection_select_all_button"),
                            ) {
                                Icon(
                                    imageVector = if (allVisibleSelected) {
                                        Icons.Filled.Deselect
                                    } else {
                                        Icons.Filled.SelectAll
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (allVisibleSelected) "Clear All" else "Select All")
                            }
                            IconButton(
                                onClick = { showBulkDeleteConfirm = true },
                                modifier = Modifier.testTag("selection_delete_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Delete,
                                    contentDescription = stringResource(R.string.action_delete),
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = onBack) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.library_title),
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = stringResource(R.string.library_storage_summary, allPages.size, formatByteSize(totalBytes)),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp)
                            .height(46.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Filled.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                if (searchQuery.isEmpty()) {
                                    Text(stringResource(R.string.library_search_hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                BasicTextField(
                                    value = searchQuery,
                                    onValueChange = onSearchQueryChange,
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                    modifier = Modifier.fillMaxWidth().testTag("library_search_input"),
                                )
                            }
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { onSearchQueryChange("") }) {
                                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.cd_search_clear), modifier = Modifier.size(16.dp))
                                }
                            } else {
                                Spacer(modifier = Modifier.width(12.dp))
                            }
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 8.dp),
                    ) {
                        Box {
                            FilterChip(
                                selected = true,
                                onClick = { sortMenuExpanded = true },
                                label = { Text("Sort: ${sortMode.label}") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Sort,
                                        contentDescription = "Sort by",
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    selectedLabelColor = MaterialTheme.colorScheme.onSurface,
                                    selectedLeadingIconColor = MaterialTheme.colorScheme.primary,
                                ),
                                modifier = Modifier.testTag("library_sort_button"),
                            )
                            DropdownMenu(
                                expanded = sortMenuExpanded,
                                onDismissRequest = { sortMenuExpanded = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text(LibrarySortMode.RECENT.label) },
                                    trailingIcon = if (sortMode == LibrarySortMode.RECENT) {
                                        { Icon(Icons.Filled.Check, contentDescription = "Selected") }
                                    } else {
                                        null
                                    },
                                    onClick = {
                                        sortMenuExpanded = false
                                        onSortModeSelected(LibrarySortMode.RECENT)
                                    },
                                    modifier = Modifier.testTag("sort_option_recent"),
                                )
                                DropdownMenuItem(
                                    text = { Text(LibrarySortMode.NUMBERING_ASC.label) },
                                    trailingIcon = if (sortMode == LibrarySortMode.NUMBERING_ASC) {
                                        { Icon(Icons.Filled.Check, contentDescription = "Selected") }
                                    } else {
                                        null
                                    },
                                    onClick = {
                                        sortMenuExpanded = false
                                        onSortModeSelected(LibrarySortMode.NUMBERING_ASC)
                                    },
                                    modifier = Modifier.testTag("sort_option_numbering_asc"),
                                )
                                DropdownMenuItem(
                                    text = { Text(LibrarySortMode.NUMBERING_DESC.label) },
                                    trailingIcon = if (sortMode == LibrarySortMode.NUMBERING_DESC) {
                                        { Icon(Icons.Filled.Check, contentDescription = "Selected") }
                                    } else {
                                        null
                                    },
                                    onClick = {
                                        sortMenuExpanded = false
                                        onSortModeSelected(LibrarySortMode.NUMBERING_DESC)
                                    },
                                    modifier = Modifier.testTag("sort_option_numbering_desc"),
                                )
                                DropdownMenuItem(
                                    text = { Text(LibrarySortMode.LETTERING.label) },
                                    trailingIcon = if (sortMode == LibrarySortMode.LETTERING) {
                                        { Icon(Icons.Filled.Check, contentDescription = "Selected") }
                                    } else {
                                        null
                                    },
                                    onClick = {
                                        sortMenuExpanded = false
                                        onSortModeSelected(LibrarySortMode.LETTERING)
                                    },
                                    modifier = Modifier.testTag("sort_option_lettering"),
                                )
                            }
                        }

                        FilterChip(
                            selected = activeFilter == LibraryFilter.ALL,
                            onClick = { onFilterSelected(LibraryFilter.ALL) },
                            label = { Text(stringResource(R.string.library_filter_all)) },
                            leadingIcon = { Icon(Icons.Filled.LibraryBooks, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ),
                        )
                        FilterChip(
                            selected = activeFilter == LibraryFilter.BOOKMARKS,
                            onClick = { onFilterSelected(LibraryFilter.BOOKMARKS) },
                            label = { Text(stringResource(R.string.library_filter_bookmarks)) },
                            leadingIcon = { Icon(Icons.Filled.Bookmark, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            ),
                        )
                        FilterChip(
                            selected = activeFilter == LibraryFilter.RECENT,
                            onClick = { onFilterSelected(LibraryFilter.RECENT) },
                            label = { Text(stringResource(R.string.library_filter_recent)) },
                            leadingIcon = { Icon(Icons.Filled.History, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            ),
                        )
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))

            if (filteredPages.isEmpty()) {
                val previewPainter = if (LocalInspectionMode.current) painterResource(R.drawable.img_empty_library_1798538036552) else null
                Column(
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    AsyncImage(
                        model = R.drawable.img_empty_library_1798538036552,
                        contentDescription = stringResource(R.string.cd_empty_library_art),
                        placeholder = previewPainter,
                        error = previewPainter,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.widthIn(max = 240.dp).fillMaxWidth().aspectRatio(4f / 3f).clip(RoundedCornerShape(16.dp)),
                    )
                    Spacer(modifier = Modifier.height(18.dp))
                    Text(
                        text = if (allPages.isNotEmpty()) "No matching pages" else stringResource(R.string.library_empty_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.library_empty_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(filteredPages, key = { it.id }) { page ->
                        SavedPageCard(
                            page = page,
                            isSelectionMode = selectionMode,
                            isSelected = page.id in selectedIds,
                            onLongClick = {
                                if (!selectionMode) {
                                    selectedIds = setOf(page.id)
                                } else {
                                    toggleSelection(page.id)
                                }
                            },
                            onOpenOffline = {
                                if (selectionMode) {
                                    toggleSelection(page.id)
                                } else {
                                    onOpenOffline(page)
                                }
                            },
                            onOpenLive = { onOpenLive(page) },
                            onToggleBookmark = { onToggleBookmark(page) },
                            onRenameClick = { pagePendingRename = page },
                            onShareClick = {
                                if (page.originalUrl.isNotBlank()) {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_SUBJECT, page.title)
                                        putExtra(Intent.EXTRA_TEXT, "${page.title}\n${page.originalUrl}")
                                    }
                                    context.startActivity(Intent.createChooser(shareIntent, page.title))
                                }
                            },
                            onDeleteClick = { pagePendingDelete = page },
                        )
                    }
                }
            }
        }
    }

    pagePendingRename?.let { page ->
        var title by remember(page.id) { mutableStateOf(page.title) }
        var tag by remember(page.id) { mutableStateOf(page.novelTag) }
        AlertDialog(
            onDismissRequest = { pagePendingRename = null },
            title = { Text(stringResource(R.string.library_rename_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text(stringResource(R.string.library_rename_label)) }, singleLine = true)
                    OutlinedTextField(value = tag, onValueChange = { tag = it }, label = { Text(stringResource(R.string.library_novel_tag_label)) }, singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = { onRenameConfirmed(page, title, tag); pagePendingRename = null }, enabled = title.isNotBlank()) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { pagePendingRename = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }

    pagePendingDelete?.let { page ->
        AlertDialog(
            onDismissRequest = { pagePendingDelete = null },
            title = { Text(stringResource(R.string.library_delete_confirm_title)) },
            text = { Text(stringResource(R.string.library_delete_confirm_body, page.title)) },
            confirmButton = {
                Button(
                    onClick = { onDeleteConfirmed(page); pagePendingDelete = null },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { pagePendingDelete = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }

    if (showBulkDeleteConfirm && selectedIds.isNotEmpty()) {
        val pagesToDelete = remember(allPages, selectedIds) {
            allPages.filter { it.id in selectedIds }
        }
        val count = pagesToDelete.size
        val label = if (count == 1) "1 saved page" else "$count saved pages"
        AlertDialog(
            onDismissRequest = { showBulkDeleteConfirm = false },
            title = { Text("Delete $label?") },
            text = {
                Text("This permanently removes $label and their local offline archive files from your device.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteSelectedConfirmed(pagesToDelete)
                        selectedIds = emptySet()
                        showBulkDeleteConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("bulk_delete_confirm_button"),
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showBulkDeleteConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

