package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.novel.NovelAutomationSession
import com.example.novel.NovelQueueItem
import com.example.novel.NovelQueueStatus
import com.example.ui.formatByteSize
import com.example.ui.theme.OfflineEmeraldBright
import java.util.Locale

enum class DownloadQueueFilter(val label: String) {
    ALL("All"),
    ACTIVE("Active"),
    QUEUED("Queued"),
    PAUSED("Paused"),
    FAILED("Failed"),
    COMPLETED("Completed"),
}

/**
 * Unified Novel Background Download Manager header, filter tabs, global actions, and queue cards.
 */
@Composable
fun NovelDownloadManagerSection(
    queue: List<NovelQueueItem>,
    onEnqueueNovel: (title: String, startUrl: String, limit: Int) -> Unit,
    onPauseItem: (String) -> Unit,
    onResumeItem: (String) -> Unit,
    onRetryItem: (String) -> Unit,
    onCancelItem: (String) -> Unit,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
    onRetryFailed: () -> Unit,
    onClearCompleted: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var activeFilter by remember { mutableStateOf(DownloadQueueFilter.ALL) }
    var showAddDialog by remember { mutableStateOf(false) }

    val filteredQueue = remember(queue, activeFilter) {
        when (activeFilter) {
            DownloadQueueFilter.ALL -> queue
            DownloadQueueFilter.ACTIVE -> queue.filter { it.status == NovelQueueStatus.ACTIVE }
            DownloadQueueFilter.QUEUED -> queue.filter { it.status == NovelQueueStatus.QUEUED || it.status == NovelQueueStatus.WAITING_NETWORK }
            DownloadQueueFilter.PAUSED -> queue.filter { it.status == NovelQueueStatus.PAUSED }
            DownloadQueueFilter.FAILED -> queue.filter { it.status == NovelQueueStatus.FAILED }
            DownloadQueueFilter.COMPLETED -> queue.filter { it.status == NovelQueueStatus.COMPLETED || it.status == NovelQueueStatus.CANCELED }
        }
    }

    val totalSavedBytes = remember(queue) { queue.sumOf { it.totalBytesSaved } }
    val activeCount = remember(queue) { queue.count { it.status == NovelQueueStatus.ACTIVE } }
    val failedCount = remember(queue) { queue.count { it.status == NovelQueueStatus.FAILED } }
    val completedCount = remember(queue) { queue.count { it.status == NovelQueueStatus.COMPLETED || it.status == NovelQueueStatus.CANCELED } }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Background Novel Queue",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "${queue.size} job(s) · $activeCount active · ${formatByteSize(totalSavedBytes)} saved (VPN-ready)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Button(
                onClick = { showAddDialog = true },
                modifier = Modifier.testTag("queue_add_novel_button"),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Queue")
            }
        }

        // Global action controls
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(onClick = onPauseAll, modifier = Modifier.height(44.dp)) {
                Icon(Icons.Filled.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Pause All")
            }
            OutlinedButton(onClick = onResumeAll, modifier = Modifier.height(44.dp)) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Resume All")
            }
            if (failedCount > 0) {
                OutlinedButton(onClick = onRetryFailed, modifier = Modifier.height(44.dp)) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Retry Failed ($failedCount)")
                }
            }
            if (completedCount > 0) {
                OutlinedButton(onClick = onClearCompleted, modifier = Modifier.height(44.dp)) {
                    Icon(Icons.Filled.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Remove Done")
                }
            }
        }

        // Status tabs
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            DownloadQueueFilter.entries.forEach { tab ->
                FilterChip(
                    selected = activeFilter == tab,
                    onClick = { activeFilter = tab },
                    label = { Text(tab.label) },
                )
            }
        }

        if (filteredQueue.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = if (queue.isEmpty()) {
                        "No novel chapters queued yet. Tap Queue or start from AI Novel Mode on any chapter page — downloads continue with the screen off or while browsing other tabs."
                    } else {
                        "No downloads in ${activeFilter.label}."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(14.dp),
                )
            }
        } else {
            filteredQueue.forEach { item ->
                NovelQueueCard(
                    item = item,
                    onPause = { onPauseItem(item.id) },
                    onResume = { onResumeItem(item.id) },
                    onRetry = { onRetryItem(item.id) },
                    onCancel = { onCancelItem(item.id) },
                )
            }
        }
    }

    if (showAddDialog) {
        var titleDraft by remember { mutableStateOf("") }
        var urlDraft by remember { mutableStateOf("") }
        var limitDraft by remember { mutableStateOf("50") }

        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Queue Background Novel") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = titleDraft,
                        onValueChange = { titleDraft = it },
                        label = { Text("Novel title (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = urlDraft,
                        onValueChange = { urlDraft = it },
                        label = { Text("Starting chapter URL (https://…)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = limitDraft,
                        onValueChange = { limitDraft = it.filter(Char::isDigit).take(4) },
                        label = { Text("Chapter limit") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val limit = (limitDraft.toIntOrNull() ?: 50).coerceIn(1, 2000)
                        onEnqueueNovel(titleDraft.trim(), urlDraft.trim(), limit)
                        showAddDialog = false
                    },
                    enabled = urlDraft.trim().startsWith("http", ignoreCase = true),
                ) {
                    Text("Start")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun NovelQueueCard(
    item: NovelQueueItem,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
) {
    val accentColor = when (item.status) {
        NovelQueueStatus.COMPLETED -> OfflineEmeraldBright
        NovelQueueStatus.FAILED -> MaterialTheme.colorScheme.error
        NovelQueueStatus.ACTIVE -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.novelTitle.ifBlank { "Untitled Novel" },
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = buildString {
                            append(item.status.label)
                            append(" · ${item.savedCount}/${item.targetLimit} (${item.progressPercent}%)")
                            if (item.speedChaptersPerMinute >= 0.5 && item.status == NovelQueueStatus.ACTIVE) {
                                append(String.format(Locale.US, " · %.1f ch/m", item.speedChaptersPerMinute))
                            }
                            item.estimatedRemainingSeconds?.let {
                                if (item.status == NovelQueueStatus.ACTIVE) append(" · ETA ${NovelAutomationSession.formatEta(it)}")
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = accentColor,
                    )
                    if (item.statusMessage.isNotBlank()) {
                        Text(
                            text = item.statusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                when (item.status) {
                    NovelQueueStatus.ACTIVE -> IconButton(onClick = onPause) {
                        Icon(Icons.Filled.Pause, contentDescription = "Pause download")
                    }
                    NovelQueueStatus.PAUSED, NovelQueueStatus.WAITING_NETWORK, NovelQueueStatus.QUEUED -> IconButton(onClick = onResume) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = "Resume download")
                    }
                    NovelQueueStatus.FAILED -> IconButton(onClick = onRetry) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Retry download")
                    }
                    else -> Unit
                }
                if (item.status != NovelQueueStatus.COMPLETED && item.status != NovelQueueStatus.CANCELED) {
                    IconButton(onClick = onCancel) {
                        Icon(Icons.Filled.Cancel, contentDescription = "Cancel download", tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
            if (item.status == NovelQueueStatus.ACTIVE || item.status == NovelQueueStatus.PAUSED) {
                LinearProgressIndicator(
                    progress = { item.progressFraction },
                    modifier = Modifier.fillMaxWidth().height(4.dp),
                )
            }
        }
    }
}
