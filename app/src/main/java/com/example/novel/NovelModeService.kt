package com.example.novel

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import java.util.Locale

enum class NovelNotificationAction {
    PAUSE,
    RESUME,
    STOP,
}

/**
 * Lightweight in-process event bus so notification buttons control both the WebView fallback
 * engine and the background HTTP queue service cleanly without holding Activity references.
 */
object NovelModeActionBus {
    private val _actions = MutableSharedFlow<NovelNotificationAction>(extraBufferCapacity = 8)
    val actions: SharedFlow<NovelNotificationAction> = _actions.asSharedFlow()

    fun emit(action: NovelNotificationAction) {
        _actions.tryEmit(action)
    }
}

/**
 * Foreground service that:
 * 1. Hosts the WebView-independent [BackgroundNovelEngine] on `Dispatchers.IO` so novel downloads
 *    continue reliably when leaving the app, turning off the screen, or browsing other tabs
 *    (while routing cleanly through Proton VPN or any active system VPN).
 * 2. Holds a timeout-capped `PowerManager.PARTIAL_WAKE_LOCK` strictly while actively downloading
 *    and releases it immediately on pause, stop, completion, timeout, or destruction.
 * 3. Still accepts passive `ACTION_UPDATE` updates from the WebView fallback engine for JS-only
 *    SPA reader websites.
 */
class NovelModeService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var queueJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var engine: BackgroundNovelEngine? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel(this)
        engine = BackgroundNovelEngine(applicationContext)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_QUEUE -> {
                startForegroundSafe(
                    buildNotification(
                        novelTitle = getString(R.string.ai_novel_mode_title),
                        operation = "Starting background download…",
                        savedCount = 0,
                        limit = 1,
                        isPaused = false,
                        indeterminate = true,
                    ),
                )
                startBackgroundQueueLoop()
                return START_STICKY
            }
            ACTION_CMD_PAUSE -> {
                engine?.requestPauseCurrent()
                NovelModeActionBus.emit(NovelNotificationAction.PAUSE)
                releaseWakeLock()
                serviceScope.launch {
                    val store = NovelQueueStore(applicationContext)
                    val items = store.loadQueue().map {
                        if (it.status == NovelQueueStatus.ACTIVE) it.copy(status = NovelQueueStatus.PAUSED, statusMessage = "Paused by user")
                        else it
                    }
                    store.saveQueue(items)
                }
                return START_NOT_STICKY
            }
            ACTION_CMD_RESUME -> {
                NovelModeActionBus.emit(NovelNotificationAction.RESUME)
                serviceScope.launch {
                    val store = NovelQueueStore(applicationContext)
                    val items = store.loadQueue()
                    val hasResumable = items.any {
                        it.status == NovelQueueStatus.PAUSED ||
                            it.status == NovelQueueStatus.WAITING_NETWORK ||
                            it.status == NovelQueueStatus.QUEUED
                    }
                    if (hasResumable) {
                        val updated = items.map {
                            if (it.status == NovelQueueStatus.PAUSED || it.status == NovelQueueStatus.WAITING_NETWORK) {
                                it.copy(status = NovelQueueStatus.QUEUED, statusMessage = "Resuming…")
                            } else it
                        }
                        store.saveQueue(updated)
                        startBackgroundQueueLoop()
                    }
                }
                return START_STICKY
            }
            ACTION_CMD_STOP -> {
                engine?.requestCancelCurrent()
                NovelModeActionBus.emit(NovelNotificationAction.STOP)
                stopSelfCleanly()
                return START_NOT_STICKY
            }
            ACTION_STOP_SERVICE -> {
                engine?.requestPauseCurrent()
                stopSelfCleanly()
                return START_NOT_STICKY
            }
            ACTION_UPDATE -> {
                val title = intent.getStringExtra(EXTRA_NOVEL_TITLE).orEmpty().ifBlank { getString(R.string.ai_novel_mode_title) }
                val operation = intent.getStringExtra(EXTRA_OPERATION).orEmpty().ifBlank { "Saving chapters…" }
                val saved = intent.getIntExtra(EXTRA_SAVED, 0)
                val limit = intent.getIntExtra(EXTRA_LIMIT, 1).coerceAtLeast(1)
                val isPaused = intent.getBooleanExtra(EXTRA_IS_PAUSED, false)
                startForegroundSafe(buildNotification(title, operation, saved, limit, isPaused))
            }
        }
        return START_NOT_STICKY
    }

    private fun startBackgroundQueueLoop() {
        if (queueJob?.isActive == true) return
        val activeEngine = engine ?: BackgroundNovelEngine(applicationContext).also { engine = it }
        acquireWakeLock()
        queueJob = serviceScope.launch {
            try {
                activeEngine.runQueue { item, isPaused ->
                    val pct = item.progressPercent
                    val speedPart = if (item.speedChaptersPerMinute >= 0.5) {
                        String.format(Locale.US, " · %.1f ch/m", item.speedChaptersPerMinute)
                    } else ""
                    val etaPart = item.estimatedRemainingSeconds?.let {
                        " · ETA ${NovelAutomationSession.formatEta(it)}"
                    }.orEmpty()
                    val detail = when (item.status) {
                        NovelQueueStatus.ACTIVE -> "${item.currentChapterLabel.ifBlank { "Downloading" }} ($pct%)$speedPart$etaPart"
                        NovelQueueStatus.PAUSED -> item.statusMessage.ifBlank { "Paused" }
                        NovelQueueStatus.WAITING_NETWORK -> "Waiting for internet (VPN supported)…"
                        NovelQueueStatus.FAILED -> item.statusMessage.ifBlank { "Download failed" }
                        NovelQueueStatus.COMPLETED -> "Done · ${item.savedCount} saved"
                        else -> item.statusMessage.ifBlank { "Queued" }
                    }
                    val notification = buildNotification(
                        novelTitle = item.novelTitle.ifBlank { getString(R.string.ai_novel_mode_title) },
                        operation = detail,
                        savedCount = item.savedCount,
                        limit = item.targetLimit.coerceAtLeast(1),
                        isPaused = isPaused || item.status != NovelQueueStatus.ACTIVE,
                    )
                    if (item.status == NovelQueueStatus.ACTIVE) {
                        acquireWakeLock()
                        startForegroundSafe(notification)
                    } else {
                        releaseWakeLock()
                        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                        runCatching { nm.notify(NOTIFICATION_ID, notification) }
                    }
                }
            } finally {
                releaseWakeLock()
                val remaining = runCatching {
                    NovelQueueStore(applicationContext).loadQueue()
                }.getOrDefault(emptyList())
                val stillActive = remaining.any { it.status == NovelQueueStatus.ACTIVE || it.status == NovelQueueStatus.QUEUED }
                val waitingNet = remaining.any { it.status == NovelQueueStatus.WAITING_NETWORK }
                if (waitingNet) {
                    NovelRecoveryWorker.scheduleOnReconnect(applicationContext)
                }
                if (!stillActive) {
                    stopForeground(STOP_FOREGROUND_DETACH)
                    stopSelf()
                }
            }
        }
    }

    private fun startForegroundSafe(notification: Notification) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }.onFailure {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            runCatching { nm.notify(NOTIFICATION_ID, notification) }
        }
    }

    private fun acquireWakeLock() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            if (wakeLock == null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MubasheerBrowser::NovelDownloader").apply {
                    setReferenceCounted(false)
                }
            }
            if (wakeLock?.isHeld == false) {
                // Safe 25-minute cap per active run to prevent battery drain if OS kills callback
                wakeLock?.acquire(25 * 60 * 1000L)
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Android 15+ dataSync timeout guard: pause cleanly & release wakelock instead of crashing
        engine?.requestPauseCurrent()
        NovelModeActionBus.emit(NovelNotificationAction.PAUSE)
        releaseWakeLock()
        stopSelfCleanly()
    }

    override fun onDestroy() {
        releaseWakeLock()
        queueJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun stopSelfCleanly() {
        releaseWakeLock()
        queueJob?.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun buildNotification(
        novelTitle: String,
        operation: String,
        savedCount: Int,
        limit: Int,
        isPaused: Boolean,
        indeterminate: Boolean = false,
    ): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPending = PendingIntent.getActivity(
            this,
            100,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val toggleAction = if (isPaused) {
            val resumeIntent = Intent(this, NovelModeService::class.java).apply { action = ACTION_CMD_RESUME }
            NotificationCompat.Action(
                R.drawable.ic_launcher_foreground,
                getString(R.string.novel_mode_resume),
                PendingIntent.getService(this, 101, resumeIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE),
            )
        } else {
            val pauseIntent = Intent(this, NovelModeService::class.java).apply { action = ACTION_CMD_PAUSE }
            NotificationCompat.Action(
                R.drawable.ic_launcher_foreground,
                getString(R.string.novel_mode_pause),
                PendingIntent.getService(this, 102, pauseIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE),
            )
        }

        val stopIntent = Intent(this, NovelModeService::class.java).apply { action = ACTION_CMD_STOP }
        val stopAction = NotificationCompat.Action(
            R.drawable.ic_launcher_foreground,
            getString(R.string.novel_mode_stop),
            PendingIntent.getService(this, 103, stopIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE),
        )

        val safeLimit = limit.coerceAtLeast(1)
        val pct = ((savedCount.toFloat() / safeLimit.toFloat()) * 100f).toInt().coerceIn(0, 100)
        val titlePrefix = if (isPaused) "Paused · " else "Downloading ($pct%) · "

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("$titlePrefix$novelTitle")
            .setContentText("$savedCount/$safeLimit · $operation")
            .setStyle(NotificationCompat.BigTextStyle().bigText("$savedCount / $safeLimit chapters saved\n$operation"))
            .setProgress(safeLimit, savedCount.coerceIn(0, safeLimit), indeterminate)
            .setOngoing(!isPaused)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(contentPending)
            .addAction(toggleAction)
            .addAction(stopAction)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "mubasheer_ai_novel_mode"
        const val NOTIFICATION_ID = 4201

        const val ACTION_START_QUEUE = "com.aistudio.mubasheer.offline.NOVEL_START_QUEUE"
        private const val ACTION_UPDATE = "com.aistudio.mubasheer.offline.NOVEL_UPDATE"
        private const val ACTION_STOP_SERVICE = "com.aistudio.mubasheer.offline.NOVEL_STOP_SERVICE"
        private const val ACTION_CMD_PAUSE = "com.aistudio.mubasheer.offline.NOVEL_CMD_PAUSE"
        private const val ACTION_CMD_RESUME = "com.aistudio.mubasheer.offline.NOVEL_CMD_RESUME"
        private const val ACTION_CMD_STOP = "com.aistudio.mubasheer.offline.NOVEL_CMD_STOP"

        private const val EXTRA_NOVEL_TITLE = "extra_novel_title"
        private const val EXTRA_OPERATION = "extra_operation"
        private const val EXTRA_SAVED = "extra_saved"
        private const val EXTRA_LIMIT = "extra_limit"
        private const val EXTRA_IS_PAUSED = "extra_is_paused"

        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                    val channel = NotificationChannel(
                        CHANNEL_ID,
                        "Novel Downloads",
                        NotificationManager.IMPORTANCE_LOW,
                    ).apply {
                        description = "Shows background chapter download progress, speed, and controls."
                        setShowBadge(false)
                    }
                    nm.createNotificationChannel(channel)
                }
            }
        }

        fun startOrResumeQueue(context: Context) {
            val intent = Intent(context, NovelModeService::class.java).apply {
                action = ACTION_START_QUEUE
            }
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun pauseQueue(context: Context) {
            val intent = Intent(context, NovelModeService::class.java).apply {
                action = ACTION_CMD_PAUSE
            }
            runCatching { context.startService(intent) }
        }

        fun updateProgress(
            context: Context,
            novelTitle: String,
            operation: String,
            savedCount: Int,
            limit: Int,
            isPaused: Boolean,
        ) {
            val intent = Intent(context, NovelModeService::class.java).apply {
                action = ACTION_UPDATE
                putExtra(EXTRA_NOVEL_TITLE, novelTitle)
                putExtra(EXTRA_OPERATION, operation)
                putExtra(EXTRA_SAVED, savedCount)
                putExtra(EXTRA_LIMIT, limit)
                putExtra(EXTRA_IS_PAUSED, isPaused)
            }
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, NovelModeService::class.java))
            }
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            runCatching { nm.cancel(NOTIFICATION_ID) }
        }
    }
}
