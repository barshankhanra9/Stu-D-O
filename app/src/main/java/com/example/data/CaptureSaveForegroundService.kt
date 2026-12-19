package com.example.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Lightweight short-lived foreground service (`foregroundServiceType="shortService"`) held only
 * while the user backgrounds/minimizes the Activity with in-flight photo or video saves queued in
 * [AppCaptureSaveCoordinator]. Automatically tears down the moment the save queue empties.
 */
class CaptureSaveForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var monitorJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureNotificationChannel()
        val notification = buildNotification(AppCaptureSaveCoordinator.currentPendingSaveCount())
        startForegroundCompat(notification)

        if (intent?.action == ACTION_STOP || !AppCaptureSaveCoordinator.hasPendingSaves()) {
            stopForegroundAndSelf(startId)
            return START_NOT_STICKY
        }

        monitorQueueUntilEmpty(startId)
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopForegroundAndSelf(startId)
    }

    override fun onDestroy() {
        monitorJob?.cancel()
        monitorJob = null
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun monitorQueueUntilEmpty(startId: Int) {
        monitorJob?.cancel()
        monitorJob = serviceScope.launch {
            AppCaptureSaveCoordinator.inFlightSaveCount.collectLatest { count ->
                if (count <= 0) {
                    stopForegroundAndSelf(startId)
                } else {
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    try {
                        nm?.notify(NOTIFICATION_ID, buildNotification(count))
                    } catch (_: Throwable) {}
                }
            }
        }
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE
            )
        } else {
            @Suppress("DEPRECATION")
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun stopForegroundAndSelf(startId: Int) {
        monitorJob?.cancel()
        monitorJob = null
        try {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        } catch (_: Throwable) {}
        try {
            stopSelf(startId)
        } catch (_: Throwable) {
            stopSelf()
        }
    }

    private fun ensureNotificationChannel() {
        ensureNotificationChannel(this)
    }

    private fun buildNotification(pendingCount: Int): Notification {
        return buildCaptureSaveNotification(this, pendingCount)
    }

    companion object {
        const val CHANNEL_ID = "studo_capture_save_channel"
        const val NOTIFICATION_ID = 4107
        const val ACTION_START = "com.example.action.START_CAPTURE_SAVE_SERVICE"
        const val ACTION_STOP = "com.example.action.STOP_CAPTURE_SAVE_SERVICE"

        fun ensureNotificationChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
                if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                    val channel = NotificationChannel(
                        CHANNEL_ID,
                        "STU•D•O Photo & Video Saving",
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = "Keeps background photo processing and gallery writes safe when minimizing the camera."
                        setShowBadge(false)
                        enableVibration(false)
                        setSound(null, null)
                    }
                    nm.createNotificationChannel(channel)
                }
            }
        }

        fun buildCaptureSaveNotification(context: Context, pendingCount: Int): Notification {
            ensureNotificationChannel(context)
            val text = if (pendingCount > 1) {
                "Saving $pendingCount captures to gallery…"
            } else {
                "Saving capture to gallery…"
            }
            return NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_studo_monoline_mark)
                .setContentTitle("STU•D•O Camera")
                .setContentText(text)
                .setOngoing(true)
                .setSilent(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .build()
        }

        fun startIfSavesPending(context: Context): Boolean {
            if (!AppCaptureSaveCoordinator.hasPendingSaves()) return false
            val appCtx = context.applicationContext
            val intent = Intent(appCtx, CaptureSaveForegroundService::class.java).apply {
                action = ACTION_START
            }
            return try {
                ContextCompat.startForegroundService(appCtx, intent)
                true
            } catch (_: Throwable) {
                false
            }
        }

        fun stop(context: Context) {
            val appCtx = context.applicationContext
            val intent = Intent(appCtx, CaptureSaveForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            try {
                appCtx.stopService(intent)
            } catch (_: Throwable) {}
        }
    }
}
