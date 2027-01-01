package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.music.AudioClipRecorder
import com.example.music.CatalogTrackResult
import com.example.music.MelodyContourResult
import com.example.music.MelodyPitchAnalyzer
import com.example.music.MetadataSearchService
import com.example.music.MusicHistoryItem
import com.example.music.MusicHistoryStore
import com.example.music.MusicRecognitionResult
import com.example.music.MusicRecognitionService
import com.example.music.RecognizedTrack
import com.example.ui.formatSavedTimestamp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URLEncoder

private enum class MusicMode(val label: String) {
    LISTEN("Listen"),
    HUM("Sing / Hum"),
    FILE("Audio File"),
    SEARCH("Catalog"),
    HISTORY("History"),
}

private sealed interface MusicDiscoveryUiPhase {
    data object Idle : MusicDiscoveryUiPhase
    data object Listening : MusicDiscoveryUiPhase
    data object Identifying : MusicDiscoveryUiPhase
    data class Matched(val track: RecognizedTrack) : MusicDiscoveryUiPhase
    data class NotFound(val message: String) : MusicDiscoveryUiPhase
    data class Error(val message: String, val showSettingsShortcut: Boolean = false) : MusicDiscoveryUiPhase
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicDiscoveryScreen(
    isOnline: Boolean,
    onBack: () -> Unit,
    onOpenUrlInBrowser: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val recorder = remember(context) { AudioClipRecorder(context) }
    val recognitionService = remember { MusicRecognitionService() }
    val metadataService = remember { MetadataSearchService() }
    val historyStore = remember(context) { MusicHistoryStore(context) }
    val historyItems by historyStore.historyFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val isConfigured = remember { recognitionService.isConfigured() }

    var activeMode by remember { mutableStateOf(MusicMode.LISTEN) }
    var phase by remember { mutableStateOf<MusicDiscoveryUiPhase>(MusicDiscoveryUiPhase.Idle) }
    var elapsedSeconds by remember { mutableIntStateOf(0) }
    var listenJob by remember { mutableStateOf<Job?>(null) }

    // Sing / Hum contour state
    var isHumming by remember { mutableStateOf(false) }
    var humResult by remember { mutableStateOf<MelodyContourResult?>(null) }
    var humError by remember { mutableStateOf<String?>(null) }

    // Audio File picker state
    var fileStatus by remember { mutableStateOf<String?>(null) }

    // Catalog Search state (global + African/Nigerian/Ibira/indie artists)
    var searchQuery by remember { mutableStateOf("") }
    var regionHint by remember { mutableStateOf("") }
    var isSearching by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var searchResults by remember { mutableStateOf<List<CatalogTrackResult>>(emptyList()) }

    fun cancelListening() {
        listenJob?.cancel()
        listenJob = null
        recorder.stopAndRelease(deleteFile = true)
        elapsedSeconds = 0
        if (phase is MusicDiscoveryUiPhase.Listening || phase is MusicDiscoveryUiPhase.Identifying) {
            phase = MusicDiscoveryUiPhase.Idle
        }
    }

    fun startListeningSession() {
        if (!isOnline) {
            phase = MusicDiscoveryUiPhase.Error("You are offline. Reconnect to identify songs.")
            return
        }
        if (!isConfigured) {
            phase = MusicDiscoveryUiPhase.Error(
                "Live audio fingerprinting requires your Cloudflare Worker (MUBASHEER_BACKEND_URL) with AUDD_API_KEY configured. You can still use Sing / Hum and Catalog Search without any API key.",
            )
            return
        }
        cancelListening()
        val startResult = recorder.startRecording()
        if (startResult.isFailure) {
            phase = MusicDiscoveryUiPhase.Error("Could not access the microphone. Check that no other app is recording.")
            return
        }
        phase = MusicDiscoveryUiPhase.Listening
        elapsedSeconds = 0
        listenJob = scope.launch {
            for (sec in 1..8) {
                delay(1_000L)
                elapsedSeconds = sec
            }
            val clip = recorder.finishAndReturnFile()
            if (clip == null) {
                phase = MusicDiscoveryUiPhase.Error("Could not capture enough audio. Hold closer to the music and retry.")
                return@launch
            }
            phase = MusicDiscoveryUiPhase.Identifying
            val result = try {
                recognitionService.recognizeAudioFile(clip)
            } finally {
                runCatching { clip.delete() }
            }
            phase = when (result) {
                is MusicRecognitionResult.Match -> {
                    scope.launch {
                        historyStore.addEntry(
                            MusicHistoryItem(
                                title = result.track.title,
                                artist = result.track.artist,
                                mode = "Fingerprint",
                                source = "AudD",
                            ),
                        )
                    }
                    MusicDiscoveryUiPhase.Matched(result.track)
                }
                MusicRecognitionResult.NoMatch -> MusicDiscoveryUiPhase.NotFound(
                    "No song matched in the global fingerprint index. For local/indie/Ibira artists, try Catalog Search or Sing / Hum.",
                )
                is MusicRecognitionResult.ProviderNotConfigured -> MusicDiscoveryUiPhase.Error(result.message)
                is MusicRecognitionResult.Error -> MusicDiscoveryUiPhase.Error(result.message)
            }
        }
    }

    fun startHumAnalysis() {
        humError = null
        humResult = null
        isHumming = true
        listenJob?.cancel()
        listenJob = scope.launch {
            val res = MelodyPitchAnalyzer.recordAndAnalyze(durationMs = 5_500L)
            isHumming = false
            res.onSuccess { contour ->
                humResult = contour
                if (contour.dominantNote.isNotBlank()) {
                    historyStore.addEntry(
                        MusicHistoryItem(
                            title = "Hum contour (${contour.dominantNote})",
                            artist = contour.contourSummary.ifBlank { contour.noteNames.take(6).joinToString(" ") },
                            mode = "Hum Contour",
                            source = "On-device",
                        ),
                    )
                }
            }.onFailure { err ->
                humError = err.message ?: "Could not analyze microphone audio."
            }
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            if (activeMode == MusicMode.HUM) startHumAnalysis() else startListeningSession()
        } else {
            val msg = "Microphone permission is needed to listen or hum. It is only used when you tap Start."
            if (activeMode == MusicMode.HUM) humError = msg
            else phase = MusicDiscoveryUiPhase.Error(msg, showSettingsShortcut = true)
        }
    }

    fun requestMicAndRun() {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            if (activeMode == MusicMode.HUM) startHumAnalysis() else startListeningSession()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val audioFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (!isOnline) {
            fileStatus = "You are offline. Reconnect to identify an audio file."
            return@rememberLauncherForActivityResult
        }
        if (!isConfigured) {
            fileStatus = "Audio file fingerprinting requires your Cloudflare Worker (AUDD_API_KEY) configured. You can use Catalog Search with no API key."
            return@rememberLauncherForActivityResult
        }
        fileStatus = "Reading selected audio clip…"
        scope.launch {
            val tempFile = withContext(Dispatchers.IO) {
                runCatching {
                    val out = File(context.cacheDir, "picked_music_${System.currentTimeMillis()}.mp3")
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        out.outputStream().use { output ->
                            // Cap upload at 4 MB for fast mobile / VPN identification
                            val buf = ByteArray(16 * 1024)
                            var total = 0L
                            while (total < 4L * 1024L * 1024L) {
                                val read = input.read(buf)
                                if (read <= 0) break
                                output.write(buf, 0, read)
                                total += read
                            }
                        }
                    } ?: error("Could not read audio file.")
                    out
                }.getOrNull()
            }
            if (tempFile == null || tempFile.length() == 0L) {
                fileStatus = "Could not open the selected audio file."
                return@launch
            }
            fileStatus = "Identifying audio clip…"
            val res = try {
                recognitionService.recognizeAudioFile(tempFile)
            } finally {
                runCatching { tempFile.delete() }
            }
            when (res) {
                is MusicRecognitionResult.Match -> {
                    fileStatus = null
                    phase = MusicDiscoveryUiPhase.Matched(res.track)
                    activeMode = MusicMode.LISTEN
                    historyStore.addEntry(
                        MusicHistoryItem(
                            title = res.track.title,
                            artist = res.track.artist,
                            mode = "Audio File",
                            source = "AudD",
                        ),
                    )
                }
                MusicRecognitionResult.NoMatch -> {
                    fileStatus = "No match found. Try Catalog Search for independent, African, or Ibira releases."
                }
                is MusicRecognitionResult.ProviderNotConfigured -> fileStatus = res.message
                is MusicRecognitionResult.Error -> fileStatus = res.message
            }
        }
    }

    fun runCatalogSearch() {
        if (!isOnline) {
            searchError = "You are offline. Reconnect to search catalogs."
            return
        }
        searchError = null
        isSearching = true
        scope.launch {
            val res = metadataService.searchCatalog(searchQuery, regionHint)
            isSearching = false
            res.onSuccess { list ->
                searchResults = list
                if (list.isEmpty()) {
                    searchError = "No catalog matches returned for \"$searchQuery\". Try YouTube / Audiomack shortcuts below."
                } else {
                    historyStore.addEntry(
                        MusicHistoryItem(
                            title = searchQuery.trim(),
                            artist = "${list.size} catalog result(s)",
                            mode = "Catalog",
                            source = "MusicBrainz / iTunes",
                        ),
                    )
                }
            }.onFailure { err ->
                searchError = err.message ?: "Search failed."
            }
        }
    }

    BackHandler {
        cancelListening()
        onBack()
    }

    DisposableEffect(Unit) {
        onDispose {
            listenJob?.cancel()
            recorder.stopAndRelease(deleteFile = true)
        }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "listen_pulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.24f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulse_scale",
    )

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("music_discovery_screen"),
        topBar = {
            TopAppBar(
                modifier = Modifier.statusBarsPadding(),
                title = { Text("Music Discovery 2.0") },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            cancelListening()
                            onBack()
                        },
                        modifier = Modifier.testTag("music_discovery_back_button"),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Mode selector chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MusicMode.entries.forEach { mode ->
                    FilterChip(
                        selected = activeMode == mode,
                        onClick = {
                            cancelListening()
                            activeMode = mode
                        },
                        label = { Text(mode.label) },
                        modifier = Modifier.testTag("music_tab_${mode.name.lowercase()}"),
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 580.dp)
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                when (activeMode) {
                    MusicMode.LISTEN -> {
                        val isListening = phase is MusicDiscoveryUiPhase.Listening
                        val isIdentifying = phase is MusicDiscoveryUiPhase.Identifying

                        Text(
                            text = "Identify Recorded Music",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Plays recorded songs into AudD via your Cloudflare Worker. Only uses the microphone when you tap Listen.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )

                        Spacer(modifier = Modifier.height(4.dp))
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(168.dp)) {
                            if (isListening || isIdentifying) {
                                Box(
                                    modifier = Modifier
                                        .size(128.dp)
                                        .scale(pulseScale)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)),
                                )
                            }
                            Surface(
                                onClick = { if (isListening) cancelListening() else if (!isIdentifying) requestMicAndRun() },
                                shape = CircleShape,
                                color = if (isListening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                shadowElevation = 6.dp,
                                modifier = Modifier
                                    .size(116.dp)
                                    .testTag("music_listen_button"),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    when {
                                        isIdentifying -> CircularProgressIndicator(
                                            color = MaterialTheme.colorScheme.onPrimary,
                                            strokeWidth = 3.dp,
                                            modifier = Modifier.size(36.dp),
                                        )
                                        isListening -> Icon(
                                            Icons.Rounded.Stop,
                                            contentDescription = "Stop listening",
                                            tint = MaterialTheme.colorScheme.onError,
                                            modifier = Modifier.size(44.dp),
                                        )
                                        else -> Icon(
                                            Icons.Rounded.Mic,
                                            contentDescription = "Listen for music",
                                            tint = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.size(44.dp),
                                        )
                                    }
                                }
                            }
                        }

                        Text(
                            text = when (phase) {
                                MusicDiscoveryUiPhase.Idle -> "Tap to listen (8-second clip)"
                                MusicDiscoveryUiPhase.Listening -> "Listening… ${elapsedSeconds}s / 8s"
                                MusicDiscoveryUiPhase.Identifying -> "Matching audio fingerprint…"
                                is MusicDiscoveryUiPhase.Matched -> "Song found!"
                                is MusicDiscoveryUiPhase.NotFound -> "No match found"
                                is MusicDiscoveryUiPhase.Error -> "Action needed"
                            },
                            style = MaterialTheme.typography.titleSmall,
                        )

                        when (val current = phase) {
                            is MusicDiscoveryUiPhase.Matched -> MatchedTrackCard(
                                track = current.track,
                                onOpenUrlInBrowser = onOpenUrlInBrowser,
                                onRetry = { requestMicAndRun() },
                            )
                            is MusicDiscoveryUiPhase.NotFound -> StatusMessageCard(
                                message = current.message,
                                isError = false,
                                onRetry = { requestMicAndRun() },
                                onOpenSettings = null,
                            )
                            is MusicDiscoveryUiPhase.Error -> StatusMessageCard(
                                message = current.message,
                                isError = true,
                                onRetry = { requestMicAndRun() },
                                onOpenSettings = if (current.showSettingsShortcut) {
                                    {
                                        runCatching {
                                            context.startActivity(
                                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                                    data = Uri.fromParts("package", context.packageName, null)
                                                },
                                            )
                                        }
                                    }
                                } else null,
                            )
                            else -> Unit
                        }
                    }

                    MusicMode.HUM -> {
                        Text(
                            text = "Sing or Hum Melody Contour",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Unlike AudD fingerprinting (which only matches master recordings), this mode analyzes your real pitch contour on-device with zero fake matches.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )

                        Button(
                            onClick = { if (!isHumming) requestMicAndRun() },
                            enabled = !isHumming,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("music_hum_start_button"),
                        ) {
                            if (isHumming) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Recording pitch contour (5.5s)…")
                            } else {
                                Icon(Icons.Rounded.GraphicEq, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Start Humming / Singing")
                            }
                        }

                        humError?.let { msg ->
                            StatusMessageCard(msg, isError = true, onRetry = { requestMicAndRun() }, onOpenSettings = null)
                        }

                        humResult?.let { contour ->
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = if (contour.dominantNote.isNotBlank()) "Pitch contour · Center ${contour.dominantNote}" else "Contour summary",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    if (contour.detectedFrequenciesHz.size >= 2) {
                                        val primary = MaterialTheme.colorScheme.primary
                                        Canvas(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(84.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(MaterialTheme.colorScheme.surface),
                                        ) {
                                            val freqs = contour.detectedFrequenciesHz
                                            val minF = (freqs.minOrNull() ?: 100.0) * 0.9
                                            val maxF = maxOf(minF + 10.0, (freqs.maxOrNull() ?: 400.0) * 1.1)
                                            val path = Path()
                                            freqs.forEachIndexed { idx, hz ->
                                                val x = (idx.toFloat() / (freqs.size - 1).coerceAtLeast(1)) * size.width
                                                val norm = ((hz - minF) / (maxF - minF)).toFloat().coerceIn(0f, 1f)
                                                val y = size.height - (norm * (size.height - 16f) + 8f)
                                                if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                                            }
                                            drawPath(
                                                path = path,
                                                color = primary,
                                                style = Stroke(width = 4f, cap = StrokeCap.Round),
                                            )
                                            drawLine(
                                                color = primary.copy(alpha = 0.25f),
                                                start = Offset(0f, size.height / 2f),
                                                end = Offset(size.width, size.height / 2f),
                                                strokeWidth = 1f,
                                            )
                                        }
                                    }
                                    if (contour.noteNames.isNotEmpty()) {
                                        Text("Notes: ${contour.noteNames.joinToString(" · ")}", style = MaterialTheme.typography.bodySmall)
                                    }
                                    if (contour.contourSummary.isNotBlank()) {
                                        Text("Intervals: ${contour.contourSummary}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                                    }
                                    Text(contour.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    OutlinedButton(
                                        onClick = { activeMode = MusicMode.SEARCH },
                                        modifier = Modifier.fillMaxWidth().height(48.dp),
                                    ) {
                                        Icon(Icons.Rounded.Search, contentDescription = null)
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Search Lyrics / Artist in Catalog")
                                    }
                                }
                            }
                        }
                    }

                    MusicMode.FILE -> {
                        Icon(
                            Icons.Rounded.AudioFile,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(56.dp),
                        )
                        Text(
                            text = "Identify Audio File",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Pick an MP3, M4A, or WAV clip using Android's zero-permission document picker (no broad storage permission requested).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        Button(
                            onClick = { audioFilePicker.launch(arrayOf("audio/*")) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("music_pick_file_button"),
                        ) {
                            Icon(Icons.Rounded.AudioFile, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Select Audio File")
                        }
                        fileStatus?.let { msg ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(msg, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(14.dp))
                            }
                        }
                    }

                    MusicMode.SEARCH -> {
                        Text(
                            text = "Free Music Catalog Search",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Searches MusicBrainz & iTunes (zero API key required) plus direct YouTube & Audiomack links for African, Nigerian, Ibira & independent artists (e.g., 2Rich, Akirus).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            label = { Text("Artist, song title, or lyrics") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("music_catalog_query_input"),
                        )
                        OutlinedTextField(
                            value = regionHint,
                            onValueChange = { regionHint = it },
                            label = { Text("Region / language hint (optional, e.g., Ibira, Nigeria)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(
                            onClick = { runCatalogSearch() },
                            enabled = searchQuery.isNotBlank() && !isSearching,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("music_catalog_search_button"),
                        ) {
                            if (isSearching) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Searching…")
                            } else {
                                Icon(Icons.Rounded.Search, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Search Free Catalogs")
                            }
                        }

                        if (searchQuery.isNotBlank()) {
                            val enc = remember(searchQuery, regionHint) {
                                URLEncoder.encode("$searchQuery $regionHint".trim(), "UTF-8")
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = { onOpenUrlInBrowser("https://www.youtube.com/results?search_query=$enc") },
                                    modifier = Modifier.weight(1f).height(48.dp),
                                ) { Text("YouTube") }
                                OutlinedButton(
                                    onClick = { onOpenUrlInBrowser("https://audiomack.com/search?q=$enc") },
                                    modifier = Modifier.weight(1f).height(48.dp),
                                ) { Text("Audiomack") }
                            }
                        }

                        searchError?.let { msg ->
                            Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }

                        searchResults.forEach { track ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(track.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        listOfNotNull(track.artist, track.album.takeIf { it.isNotBlank() }, track.releaseYear.takeIf { it.isNotBlank() }, track.source)
                                            .joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        TextButton(onClick = { onOpenUrlInBrowser(track.youtubeSearchUrl) }) { Text("YouTube") }
                                        TextButton(onClick = { onOpenUrlInBrowser(track.audiomackSearchUrl) }) { Text("Audiomack") }
                                        TextButton(onClick = { onOpenUrlInBrowser(track.spotifySearchUrl) }) { Text("Spotify") }
                                    }
                                }
                            }
                        }
                    }

                    MusicMode.HISTORY -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Discovery History", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            if (historyItems.isNotEmpty()) {
                                TextButton(onClick = { scope.launch { historyStore.clear() } }) {
                                    Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Clear")
                                }
                            }
                        }
                        if (historyItems.isEmpty()) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(top = 36.dp),
                            ) {
                                Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(44.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("No music searches or identifications yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        } else {
                            historyItems.forEach { item ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            "${item.artist} · ${item.mode} (${item.source}) · ${formatSavedTimestamp(item.timestampMillis)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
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
private fun MatchedTrackCard(
    track: RecognizedTrack,
    onOpenUrlInBrowser: (String) -> Unit,
    onRetry: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("music_match_card"),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (!track.artworkUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = track.artworkUrl,
                        contentDescription = "Album artwork for ${track.title}",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(68.dp).clip(RoundedCornerShape(12.dp)),
                    )
                } else {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.size(68.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(30.dp))
                        }
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(track.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(track.artist, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val meta = listOfNotNull(
                        track.album.takeIf { it.isNotBlank() },
                        track.releaseDate.takeIf { it.isNotBlank() },
                    ).joinToString(" · ")
                    if (meta.isNotBlank()) {
                        Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (track.youtubeUrl.isNotBlank()) {
                    Button(
                        onClick = { onOpenUrlInBrowser(track.youtubeUrl) },
                        modifier = Modifier.weight(1f).height(48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("YouTube")
                    }
                }
                if (track.spotifyUrl.isNotBlank()) {
                    OutlinedButton(onClick = { onOpenUrlInBrowser(track.spotifyUrl) }, modifier = Modifier.weight(1f).height(48.dp)) {
                        Text("Spotify")
                    }
                }
            }
            OutlinedButton(onClick = onRetry, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Listen Again")
            }
        }
    }
}

@Composable
private fun StatusMessageCard(
    message: String,
    isError: Boolean,
    onRetry: () -> Unit,
    onOpenSettings: (() -> Unit)?,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onRetry, modifier = Modifier.height(48.dp)) { Text("Retry") }
                if (onOpenSettings != null) {
                    OutlinedButton(onClick = onOpenSettings, modifier = Modifier.height(48.dp)) {
                        Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Settings")
                    }
                }
            }
        }
    }
}
