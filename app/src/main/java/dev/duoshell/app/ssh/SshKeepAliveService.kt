/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import android.app.ForegroundServiceStartNotAllowedException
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
import android.util.Log
import androidx.core.app.NotificationCompat
import dev.duoshell.app.MainActivity

internal enum class KeepAliveCommandDirective {
    DISCONNECT_ALL_AND_STOP,
    STOP_IDLE_OR_POLICY_DISABLED,
    RUN_FOREGROUND_KEEPALIVE
}

internal fun resolveKeepAliveCommandDirective(action: String?, shouldRunService: Boolean): KeepAliveCommandDirective =
    when {
        action == SshKeepAliveService.ACTION_DISCONNECT_ALL -> KeepAliveCommandDirective.DISCONNECT_ALL_AND_STOP
        !shouldRunService -> KeepAliveCommandDirective.STOP_IDLE_OR_POLICY_DISABLED
        else -> KeepAliveCommandDirective.RUN_FOREGROUND_KEEPALIVE
    }

/**
 * Keeps SSH TCP channels alive in background according to [SshBackgroundKeepAlivePolicy].
 *
 * Wake locks are acquired only in [onStartCommand] with bounded policy timeouts when
 * `activeRemoteCount() > 0` and the app is backgrounded — never unconditionally in [onCreate].
 * On Android 15+, `dataSync` foreground services are capped at ~6h cumulative runtime per 24h;
 * if the OS terminates the service or socket, [SshSessionManager.reconnectAbnormalSessionsOnWake]
 * restores dropped sessions in-place on foreground wake.
 */
class SshKeepAliveService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val plan = SshSessionManager.currentKeepAlivePlan()
        val directive = resolveKeepAliveCommandDirective(
            action = intent?.action,
            shouldRunService = plan.shouldRunService && SshSessionManager.activeRemoteCount() > 0
        )

        when (directive) {
            KeepAliveCommandDirective.DISCONNECT_ALL_AND_STOP -> {
                SshSessionManager.disconnectAllRemote(applicationContext)
                releaseWakeLock()
                stopSelfCleanly()
                return START_NOT_STICKY
            }
            KeepAliveCommandDirective.STOP_IDLE_OR_POLICY_DISABLED -> {
                // Promote briefly before stopping so a concurrent `startForegroundService` call
                // never trips Android's ForegroundServiceDidNotStartInTimeException.
                promoteToForeground(buildNotification(plan.notificationLabel))
                releaseWakeLock()
                stopSelfCleanly()
                return START_NOT_STICKY
            }
            KeepAliveCommandDirective.RUN_FOREGROUND_KEEPALIVE -> {
                if (!promoteToForeground(buildNotification(plan.notificationLabel))) {
                    releaseWakeLock()
                    stopSelf()
                    return START_NOT_STICKY
                }
                syncWakeLock(plan.wakeLockTimeoutMs)
                return START_NOT_STICKY
            }
        }
    }

    override fun onTimeout(startId: Int) {
        Log.w(TAG, "SshKeepAliveService timeout reached (startId=$startId); stopping gracefully")
        releaseWakeLock()
        stopSelfCleanly()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(
            TAG,
            "SshKeepAliveService timeout reached (startId=$startId, fgsType=$fgsType); stopping gracefully"
        )
        releaseWakeLock()
        stopSelfCleanly()
    }

    override fun onDestroy() {
        releaseWakeLock()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun promoteToForeground(notification: Notification): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        true
    }.getOrElse { err ->
        Log.w(TAG, "Unable to promote SshKeepAliveService to foreground; stopping service", err)
        false
    }

    private fun stopSelfCleanly() {
        runCatching {
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
        stopSelf()
    }

    private fun syncWakeLock(timeoutMs: Long) {
        if (timeoutMs <= 0L) {
            releaseWakeLock()
            return
        }
        val boundedMs = timeoutMs.coerceAtMost(MAX_LONG_KEEPALIVE_TIMEOUT_MS)
        val lock = wakeLock ?: (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)
            .apply { setReferenceCounted(false) }
            .also { wakeLock = it }
        runCatching {
            lock.acquire(boundedMs)
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.let { lock ->
            runCatching {
                if (lock.isHeld) lock.release()
            }
        }
        wakeLock = null
    }

    private fun ensureChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "DuoShell SSH Keep-Alive",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Maintains active SSH terminal sessions in background"
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(policyLabel: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPi = PendingIntent.getActivity(
            this,
            1,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val disconnectIntent = Intent(this, SshKeepAliveService::class.java).apply {
            action = ACTION_DISCONNECT_ALL
        }
        val disconnectPi = PendingIntent.getService(
            this,
            2,
            disconnectIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val activeCount = SshSessionManager.activeRemoteCount().coerceAtLeast(1)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("DuoShell SSH Active ($activeCount)")
            .setContentText(policyLabel)
            .setOngoing(true)
            .setContentIntent(openPi)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Disconnect", disconnectPi)
            .build()
    }

    companion object {
        private const val TAG = "SshKeepAliveService"
        private const val CHANNEL_ID = "duoshell_ssh_keepalive"
        private const val NOTIFICATION_ID = 4201
        private const val WAKE_LOCK_TAG = "DuoShell::SshKeepAlive"
        internal const val ACTION_DISCONNECT_ALL = "dev.duoshell.app.DISCONNECT_ALL"

        fun start(context: Context): Boolean {
            val intent = Intent(context, SshKeepAliveService::class.java)
            return try {
                context.startForegroundService(intent)
                true
            } catch (e: RuntimeException) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    e is ForegroundServiceStartNotAllowedException
                ) {
                    Log.w(TAG, "Background FGS start blocked; relying on wake auto-reconnect", e)
                } else {
                    Log.w(TAG, "Failed to start SSH keep-alive foreground service; relying on wake auto-reconnect", e)
                }
                false
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, SshKeepAliveService::class.java)
            runCatching {
                context.stopService(intent)
            }.onFailure { err ->
                Log.w(TAG, "Failed to stop SSH keep-alive service", err)
            }
        }
    }
}
