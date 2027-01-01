package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import com.example.R
import com.example.novel.NovelAutomationSession
import com.example.novel.NovelAutomationState
import com.example.novel.NovelDetectionResult
import com.example.novel.NovelModeUiState
import com.example.ui.theme.OfflineEmeraldBright
import com.example.ui.theme.WarmAmber

/**
 * Compact non-overlapping status strip placed directly beneath the browser omnibox/save banner
 * whenever an AI Novel Mode session is running, paused, or awaiting confirmation.
 */
@Composable
fun NovelModeStatusStrip(
    session: NovelAutomationSession,
    onOpenPanel: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isRunning = session.state == NovelAutomationState.RUNNING
    val accent = when (session.state) {
        NovelAutomationState.RUNNING -> OfflineEmeraldBright
        NovelAutomationState.PAUSED, NovelAutomationState.NEEDS_CONFIRMATION -> WarmAmber
        NovelAutomationState.FAILED, NovelAutomationState.ERROR -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.primary
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenPanel)
            .testTag("novel_mode_status_strip"),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (isRunning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = accent,
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(accent),
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "AI Novel Mode · ${session.savedCount} / ${session.targetLimit} (${session.progressPercent}%)",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = session.currentOperation,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (isRunning) {
                    IconButton(
                        onClick = onPause,
                        modifier = Modifier.testTag("novel_strip_pause_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Pause,
                            contentDescription = stringResource(R.string.novel_mode_pause),
                            tint = WarmAmber,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                } else if (session.state == NovelAutomationState.PAUSED ||
                    session.state == NovelAutomationState.FAILED ||
                    session.state == NovelAutomationState.ERROR
                ) {
                    IconButton(
                        onClick = onResume,
                        modifier = Modifier.testTag("novel_strip_resume_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = stringResource(R.string.novel_mode_resume),
                            tint = OfflineEmeraldBright,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
            LinearProgressIndicator(
                progress = { session.progressFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
                color = accent,
                trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
            )
        }
    }
}

/**
 * Dedicated AI Novel Mode automation sheet accessed from the browser's three-dot menu.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NovelModeSheet(
    state: NovelModeUiState,
    isLiveWebPage: Boolean,
    onDismiss: () -> Unit,
    onRescan: () -> Unit,
    onPresetSelected: (Int) -> Unit,
    onCustomLimitChanged: (String) -> Unit,
    onStart: () -> Unit,
    onConfirmStartAnyway: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onPickNextArrow: () -> Unit = {},
    onClearLearnedArrow: () -> Unit = {},
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val session = state.session
    val detection = state.detection
    var showStopConfirm by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    val isRunning = session.state == NovelAutomationState.RUNNING
    val isPaused = session.state == NovelAutomationState.PAUSED ||
        session.state == NovelAutomationState.FAILED ||
        session.state == NovelAutomationState.ERROR
    val needsConfirmation = session.state == NovelAutomationState.NEEDS_CONFIRMATION ||
        (!isRunning && !isPaused && detection != null && !detection.isNovelChapter && !detection.isBlockedOrLogin)

    if (showStopConfirm) {
        AlertDialog(
            onDismissRequest = { showStopConfirm = false },
            title = { Text("Cancel novel download?") },
            text = {
                Text(
                    "Already saved chapters (${session.savedCount}) stay safely in your Offline Library, but this queue will stop.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showStopConfirm = false
                        onStop()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("novel_stop_confirm_button"),
                ) {
                    Text("Cancel Download")
                }
            },
            dismissButton = {
                TextButton(onClick = { showStopConfirm = false }) {
                    Text("Keep Going")
                }
            },
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 4.dp)
                .testTag("novel_mode_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = OfflineEmeraldBright.copy(alpha = 0.16f),
                        modifier = Modifier.size(40.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.AutoStories,
                                contentDescription = null,
                                tint = OfflineEmeraldBright,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                    Column {
                        Text(
                            text = stringResource(R.string.ai_novel_mode_title).uppercase(),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.ai_novel_mode_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("novel_mode_close_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.action_close),
                    )
                }
            }

            // Live / Persisted Progress Card
            if (session.state != NovelAutomationState.IDLE) {
                NovelSessionProgressCard(session = session)
            }

            // Detection Summary Card
            if (!isRunning) {
                NovelDetectionCard(
                    isLiveWebPage = isLiveWebPage,
                    isInspecting = state.isInspecting,
                    detection = detection,
                    learnedRuleHost = state.activeLearnedRule?.host,
                    onRescan = onRescan,
                    onPickNextArrow = onPickNextArrow,
                    onClearLearnedArrow = onClearLearnedArrow,
                )
            }

            // Chapter Limit Selector (when configuring / starting a fresh run)
            if (!isRunning && !isPaused) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Chapters to save (current chapter counts as #1)",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        NovelAutomationSession.PRESET_LIMITS.forEach { preset ->
                            FilterChip(
                                selected = state.customLimitInput == preset.toString(),
                                onClick = { onPresetSelected(preset) },
                                label = { Text(preset.toString()) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = OfflineEmeraldBright.copy(alpha = 0.2f),
                                    selectedLabelColor = OfflineEmeraldBright,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("novel_limit_preset_$preset"),
                            )
                        }
                    }
                    OutlinedTextField(
                        value = state.customLimitInput,
                        onValueChange = onCustomLimitChanged,
                        label = { Text("Custom chapter count") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("novel_limit_custom_input"),
                    )
                }
            }

            // Action Buttons
            when {
                isRunning -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = onPause,
                            colors = ButtonDefaults.buttonColors(containerColor = WarmAmber),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("novel_mode_pause_button"),
                        ) {
                            Icon(Icons.Filled.Pause, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.novel_mode_pause))
                        }
                        OutlinedButton(
                            onClick = { showStopConfirm = true },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("novel_mode_stop_button"),
                        ) {
                            Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.novel_mode_stop))
                        }
                    }
                }
                isPaused -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = onResume,
                            colors = ButtonDefaults.buttonColors(containerColor = OfflineEmeraldBright),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("novel_mode_resume_button"),
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                if (session.state == NovelAutomationState.FAILED) "Retry Failed"
                                else stringResource(R.string.novel_mode_resume),
                            )
                        }
                        OutlinedButton(
                            onClick = { showStopConfirm = true },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("novel_mode_stop_button"),
                        ) {
                            Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.novel_mode_stop))
                        }
                    }
                }
                needsConfirmation && isLiveWebPage && detection != null && !detection.isBlockedOrLogin -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onConfirmStartAnyway,
                            colors = ButtonDefaults.buttonColors(containerColor = WarmAmber),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("novel_mode_confirm_start_button"),
                        ) {
                            Icon(Icons.Filled.Warning, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.novel_mode_confirm_start))
                        }
                    }
                }
                else -> {
                    val canStart = isLiveWebPage &&
                        !state.isInspecting &&
                        (detection?.isBlockedOrLogin != true) &&
                        (state.customLimitInput.toIntOrNull() ?: 0) > 0
                    Button(
                        onClick = onStart,
                        enabled = canStart,
                        colors = ButtonDefaults.buttonColors(containerColor = OfflineEmeraldBright),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("novel_mode_start_button"),
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.novel_mode_start))
                    }
                }
            }

            // Download History (expandable)
            if (state.downloadHistory.isNotEmpty()) {
                TextButton(
                    onClick = { showHistory = !showHistory },
                    modifier = Modifier.testTag("novel_history_toggle"),
                ) {
                    Text(if (showHistory) "Hide Download History" else "Download History (${state.downloadHistory.size})")
                }
                if (showHistory) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            state.downloadHistory.take(6).forEach { entry ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = entry.novelTitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        text = "${entry.savedCount}/${entry.targetLimit} · ${entry.finalState.label}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Honest Android Background Execution Notice
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp).padding(top = 2.dp),
                    )
                    Text(
                        text = stringResource(R.string.novel_mode_bg_notice),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun NovelSessionProgressCard(session: NovelAutomationSession) {
    val accent = when (session.state) {
        NovelAutomationState.RUNNING, NovelAutomationState.COMPLETED -> OfflineEmeraldBright
        NovelAutomationState.PAUSED, NovelAutomationState.NEEDS_CONFIRMATION -> WarmAmber
        NovelAutomationState.FAILED, NovelAutomationState.ERROR -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("novel_mode_progress_card"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = session.state.label.uppercase(),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = accent,
                )
                Text(
                    text = "Progress: ${session.progressPercent}%",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            Text(
                text = "Novel: ${session.novelTitle.ifBlank { "Untitled Novel" }}",
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (session.currentChapterTitle.isNotBlank()) {
                Text(
                    text = "Chapter: ${session.currentChapterTitle}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = "Saved: ${session.savedCount} / ${session.targetLimit} chapters",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "Current operation: ${session.currentOperation}",
                style = MaterialTheme.typography.bodySmall,
                color = accent,
            )

            LinearProgressIndicator(
                progress = { session.progressFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = accent,
                trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
            )

            // Download stats grid: Completed, Remaining, Speed, ETA
            val cpm = session.chaptersPerMinute()
            val speedText = if (cpm > 0.05) String.format(Locale.US, "%.1f ch/min", cpm) else "—"
            val etaText = NovelAutomationSession.formatEta(session.estimatedRemainingSeconds())
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                NovelStatMini("Remaining", "${session.remainingCount}")
                NovelStatMini("Speed", speedText)
                NovelStatMini("ETA", etaText)
                NovelStatMini("Failed", "${session.failedChapters.size}")
            }

            if (session.pausedForNetwork) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = WarmAmber.copy(alpha = 0.16f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "Waiting for internet — will automatically resume once reconnected.",
                        style = MaterialTheme.typography.bodySmall,
                        color = WarmAmber,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }

            if (session.failedChapters.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Failed chapters (tap Retry Failed to continue):",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    session.failedChapters.takeLast(3).forEach { failed ->
                        Text(
                            text = "• ${failed.chapterTitle}: ${failed.reason}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (session.statusMessage.isNotBlank()) {
                Text(
                    text = session.statusMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun NovelStatMini(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun NovelDetectionCard(
    isLiveWebPage: Boolean,
    isInspecting: Boolean,
    detection: NovelDetectionResult?,
    learnedRuleHost: String?,
    onRescan: () -> Unit,
    onPickNextArrow: () -> Unit,
    onClearLearnedArrow: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Page Detection",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (isLiveWebPage) {
                    TextButton(
                        onClick = onRescan,
                        enabled = !isInspecting,
                        modifier = Modifier.testTag("novel_mode_rescan_button"),
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.novel_mode_rescan))
                    }
                }
            }

            when {
                !isLiveWebPage -> {
                    Text(
                        text = "Open a live novel chapter webpage first, then tap AI Novel Mode from the three-dot menu.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                isInspecting -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text(
                            text = "Inspecting webpage for chapter content & Next button…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                detection != null -> {
                    val badgeColor = when {
                        detection.isBlockedOrLogin -> MaterialTheme.colorScheme.error
                        detection.isNovelChapter -> OfflineEmeraldBright
                        else -> WarmAmber
                    }
                    val badgeIcon = when {
                        detection.isBlockedOrLogin -> Icons.Filled.ErrorOutline
                        detection.isNovelChapter -> Icons.Filled.CheckCircle
                        else -> Icons.Filled.Warning
                    }
                    val badgeText = when {
                        detection.isBlockedOrLogin -> "Blocked / Login Required"
                        detection.isNovelChapter -> "Novel chapter detected (${detection.confidenceScore}%)"
                        else -> "Uncertain page (${detection.confidenceScore}%) — confirm first"
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(badgeIcon, contentDescription = null, tint = badgeColor, modifier = Modifier.size(18.dp))
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = badgeColor,
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

                    DetectionInfoRow("Novel", detection.displayNovelTitle)
                    DetectionInfoRow("Chapter", detection.displayChapterLabel)
                    DetectionInfoRow(
                        "Previous (‹)",
                        when {
                            detection.previousControl == null -> "Not detected"
                            detection.previousControl.isDisabled -> "Disabled (first chapter)"
                            detection.previousControl.jsHandler.isNotBlank() ->
                                "Detected · ${detection.previousControl.jsHandler}()"
                            detection.previousControl.detectionMethod.isNotBlank() ->
                                detection.previousControl.detectionMethod
                            else -> detection.previousControl.text.ifBlank { "Detected" }
                        },
                    )
                    if (detection.settingsControl != null) {
                        DetectionInfoRow("Settings (gear)", "Ignored for navigation")
                    }
                    if (detection.chapterListControl != null || detection.chapterListNextUrl.isNotBlank()) {
                        val listLabel = if (detection.chapterListNextUrl.isNotBlank()) {
                            "Next link available"
                        } else {
                            "Ignored for navigation"
                        }
                        DetectionInfoRow("Chapter list", listLabel)
                    }
                    DetectionInfoRow(
                        "Next (›)",
                        when {
                            detection.nextControl != null && detection.nextControl.isDisabled ->
                                "Disabled (last chapter)"
                            detection.nextControl != null && detection.nextControl.jsHandler.isNotBlank() ->
                                "Detected · ${detection.nextControl.jsHandler}()"
                            detection.nextControl != null && detection.nextControl.detectionMethod.isNotBlank() ->
                                detection.nextControl.detectionMethod
                            detection.nextControl != null ->
                                detection.nextControl.text.ifBlank { "Detected" }
                            detection.chapterListNextUrl.isNotBlank() ->
                                "Fallback via chapter list"
                            else -> "Not detected"
                        },
                    )
                    if (detection.detectionNotes.isNotEmpty()) {
                        Text(
                            text = detection.detectionNotes.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (isLiveWebPage && !detection.isBlockedOrLogin) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedButton(
                                onClick = onPickNextArrow,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("novel_pick_next_arrow_button"),
                            ) {
                                Text(
                                    text = if (learnedRuleHost != null) "Change Next (>) icon" else "Pick Next (>) icon",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (learnedRuleHost != null) {
                                TextButton(
                                    onClick = onClearLearnedArrow,
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("novel_clear_learned_arrow_button"),
                                ) {
                                    Text("Clear")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetectionInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}
