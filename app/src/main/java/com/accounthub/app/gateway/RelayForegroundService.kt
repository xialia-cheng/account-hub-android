package com.accounthub.app.gateway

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
import com.accounthub.app.AccountHubApplication
import com.accounthub.app.R
import com.accounthub.app.ui.MainActivity

class RelayForegroundService : Service() {
    @Volatile
    private var activePort: Int = DEFAULT_PORT

    @Volatile
    private var stopping: Boolean = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (intent.action == ACTION_STOP) {
            val port = intent.getIntExtra(EXTRA_PORT, activePort)
            stopSyncAndRelay(startId, port)
            return START_NOT_STICKY
        }

        val port = intent.getIntExtra(EXTRA_PORT, DEFAULT_PORT)
        stopping = false
        activePort = port
        ensureChannel()
        val notification = buildNotification(port)
        val started = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }
        if (started.isFailure) {
            stopping = true
            stopSelf(startId)
            return START_NOT_STICKY
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopSyncAndRelay(startId, activePort)
    }

    override fun onDestroy() {
        val app = application as? AccountHubApplication
        if (!stopping && app?.relay?.runningPort == activePort) {
            app.stopRelayFromService(activePort)
        }
        super.onDestroy()
    }

    private fun stopSyncAndRelay(startId: Int, port: Int) {
        stopping = true
        (application as? AccountHubApplication)?.stopRelayFromService(port)
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf(startId)
    }

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Pocket Relay 本地网关",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "保持本地 127.0.0.1 反代网关在后台活跃"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(port: Int): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, RelayForegroundService::class.java).apply {
                action = ACTION_STOP
                putExtra(EXTRA_PORT, port)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_relay_notification)
            .setContentTitle("Pocket Relay 运行中")
            .setContentText("仅监听 127.0.0.1:$port · 点击返回账号中枢")
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(
                Notification.Action.Builder(
                    null,
                    "停止网关",
                    stopIntent,
                ).build(),
            )
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "pocket_relay_keep_alive"
        private const val NOTIFICATION_ID = 18765
        private const val DEFAULT_PORT = 18765
        private const val EXTRA_PORT = "extra_port"
        private const val ACTION_STOP = "com.accounthub.app.action.STOP_RELAY"

        fun start(context: Context, port: Int): Result<Unit> = runCatching {
            val intent = Intent(context, RelayForegroundService::class.java).apply {
                putExtra(EXTRA_PORT, port)
            }
            context.startForegroundService(intent)
            Unit
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, RelayForegroundService::class.java))
            }
        }
    }
}
