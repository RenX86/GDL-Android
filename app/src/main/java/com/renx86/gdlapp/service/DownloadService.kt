package com.renx86.gdlapp.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.renx86.gdlapp.GDLApplication
import com.renx86.gdlapp.MainActivity
import com.renx86.gdlapp.data.DownloadCoordinator
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Foreground "keep-alive" service for downloads. The actual work is owned by
 * [DownloadCoordinator] (application scope), so it survives the Activity.
 */
@AndroidEntryPoint
class DownloadService : Service() {

    @Inject
    lateinit var coordinator: DownloadCoordinator

    companion object {
        const val NOTIFICATION_ID = 1
        const val COMPLETION_NOTIFICATION_ID = 3
        const val ACTION_CANCEL_ALL = "com.renx86.gdlapp.action.CANCEL_ALL"
        private const val EXTRA_STATUS = "status_text"

        /** True once startForeground() has completed for the current service instance. */
        @Volatile
        var foregroundStarted = false

        /** True between startForegroundService() and the first onStartCommand(). */
        @Volatile
        var startPending = false

        fun startIntent(context: Context, statusText: String): Intent {
            return Intent(context, DownloadService::class.java).apply {
                putExtra(EXTRA_STATUS, statusText)
            }
        }

        private fun openAppPendingIntent(context: Context): PendingIntent {
            return PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        }

        fun buildNotification(context: Context, statusText: String): Notification {
            val cancelAll = PendingIntent.getService(
                context,
                1,
                Intent(context, DownloadService::class.java).setAction(ACTION_CANCEL_ALL),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            return NotificationCompat.Builder(context, GDLApplication.CHANNEL_ID)
                .setContentTitle("GDL Download")
                .setContentText(statusText)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(openAppPendingIntent(context))
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .addAction(0, "Cancel", cancelAll)
                .build()
        }

        /** Dismissible, auto-cancelling completion notice posted after the ongoing foreground service stops. */
        fun buildCompletionNotification(context: Context, title: String, body: String): Notification {
            return NotificationCompat.Builder(context, GDLApplication.CHANNEL_ID)
                .setContentTitle(title)
                .setContentText(body)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setOngoing(false)
                .setAutoCancel(true)
                .setContentIntent(openAppPendingIntent(context))
                .build()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val statusText = coordinator.currentNotificationText()
            ?: intent?.getStringExtra(EXTRA_STATUS)
            ?: "Downloading media..."

        // Always call startForeground() first, otherwise Android may crash the app with
        // ForegroundServiceDidNotStartInTimeException.
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification(this, statusText),
            fgsType
        )

        if (intent?.action == ACTION_CANCEL_ALL) {
            foregroundStarted = true
            startPending = false
            coordinator.cancelAll("Cancelled from notification")
            stopAndClearForeground()
            return START_NOT_STICKY
        }

        // Atomically register as foreground and verify work is still active
        if (!coordinator.onServiceForegroundStarted()) {
            stopAndClearForeground()
        }

        return START_NOT_STICKY
    }

    private fun stopAndClearForeground() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
        stopSelf()
    }

    /** Android 15+: the dataSync quota (6h/24h) is exhausted. We must stop promptly. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        coordinator.cancelAll("Stopped by Android background time limit")
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
        stopSelf(startId)
    }

    /** Android 14 variant. */
    override fun onTimeout(startId: Int) {
        coordinator.cancelAll("Stopped by Android background time limit")
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
        stopSelf(startId)
    }

    override fun onDestroy() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
        super.onDestroy()
        if (::coordinator.isInitialized) {
            coordinator.onServiceDestroyed()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
