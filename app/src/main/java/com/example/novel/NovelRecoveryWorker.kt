package com.example.novel

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.MainActivity
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Emits a signal when WorkManager wakes up after connectivity returns.
 */
object NovelRecoverySignalBus {
    private val _reconnectEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val reconnectEvents: SharedFlow<Unit> = _reconnectEvents.asSharedFlow()

    fun notifyConnectivityRestored() {
        _reconnectEvents.tryEmit(Unit)
    }
}

/**
 * WorkManager recovery worker scheduled when a background novel download waits for connectivity.
 * When Android (or an active VPN like Proton VPN) restores network access, it automatically
 * resumes `WAITING_NETWORK` queue jobs WITHOUT overriding manually paused jobs.
 *
 * Limitation: Android prevents any app from restarting automatically after a user Force-Stops it.
 */
class NovelRecoveryWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        // 1. Check new background queue first
        val queueStore = NovelQueueStore(applicationContext)
        val queue = queueStore.loadQueue()
        val waitingItems = queue.filter { it.status == NovelQueueStatus.WAITING_NETWORK }
        if (waitingItems.isNotEmpty()) {
            val resumed = queue.map {
                if (it.status == NovelQueueStatus.WAITING_NETWORK) {
                    it.copy(status = NovelQueueStatus.QUEUED, statusMessage = "Internet restored — resuming…")
                } else it
            }
            queueStore.saveQueue(resumed)
            NovelModeService.startOrResumeQueue(applicationContext)
            NovelRecoverySignalBus.notifyConnectivityRestored()
            return Result.success()
        }

        // 2. Fallback: legacy WebView SPA session
        val store = NovelModeStore(applicationContext)
        val session = store.loadSession()
        if (!session.isActive || session.state != NovelAutomationState.PAUSED || !session.pausedForNetwork) {
            return Result.success()
        }

        NovelRecoverySignalBus.notifyConnectivityRestored()
        NovelModeService.ensureChannel(applicationContext)

        val openIntent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPending = PendingIntent.getActivity(
            applicationContext,
            204,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(applicationContext, NovelModeService.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Internet restored · ${session.novelTitle.ifBlank { "Novel download" }}")
            .setContentText("Ready to resume (${session.savedCount} / ${session.targetLimit} saved).")
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(contentPending)
            .build()

        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        runCatching { nm?.notify(RECOVERY_NOTIFICATION_ID, notification) }
        return Result.success()
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "mubasheer_novel_network_recovery"
        private const val RECOVERY_NOTIFICATION_ID = 4202

        fun scheduleOnReconnect(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<NovelRecoveryWorker>()
                .setConstraints(constraints)
                .build()
            runCatching {
                WorkManager.getInstance(context.applicationContext)
                    .enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.REPLACE, request)
            }
        }

        fun cancel(context: Context) {
            runCatching {
                WorkManager.getInstance(context.applicationContext)
                    .cancelUniqueWork(UNIQUE_WORK_NAME)
            }
        }
    }
}
