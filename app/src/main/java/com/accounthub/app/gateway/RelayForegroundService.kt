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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class RelayForegroundService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var activePort: Int = DEFAULT_PORT

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopRelayAndSelf(intent.getIntExtra(EXTRA_PORT, activePort))
            return START_NOT_STICKY
        }

        val port = intent?.getIntExtra(EXTRA_PORT, DEFAULT_PORT) ?: return START_NOT_STICKY
        activePort = port
        ensureChannel()
        val notification = buildNotification(port)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopRelayAndSelf(activePort)
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun stopRelayAndSelf(port: Int) {
        val app = application as? AccountHubApplication
        serviceScope.launch {
            runCatching {
                app?.relay?.stop()
                app?.preferences?.setRelay(false, port)
            }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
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

        fun start(context: Context, port: Int) {
            val intent = Intent(context, RelayForegroundService::class.java).apply {
                putExtra(EXTRA_PORT, port)
            }
            runCatching {
                context.startForegroundService(intent)
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, RelayForegroundService::class.java))
            }
        }
    }
}
