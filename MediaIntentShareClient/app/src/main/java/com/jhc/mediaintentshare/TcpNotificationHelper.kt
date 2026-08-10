package com.jhc.mediaintentshare

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat

class TcpNotificationHelper(private val context: Context) {

    companion object {
        const val CHANNEL_ID = "TcpClientChannel"
        const val NOTIFICATION_ID = 1
    }

    private val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    init {
        createNotificationChannel()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, "TCP Client Service", NotificationManager.IMPORTANCE_LOW
            )
            notificationManager.createNotificationChannel(channel)
        }
    }

    fun getNotification(status: String): Notification {
        val stopIntent = Intent(context, TcpClientService::class.java).apply {
            action = "STOP_SERVICE"
        }
        val stopPendingIntent = PendingIntent.getService(
            context, 0, stopIntent, PendingIntent.FLAG_IMMUTABLE
        )

        val pauseIntent = Intent(context, TcpClientService::class.java).apply {
            action = "SEND_DATA"
            putExtra("command", 5) // CMD_PAUSE
            putExtra("data", "")
        }
        val pausePendingIntent = PendingIntent.getService(
            context, 2, pauseIntent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val resumeIntent = Intent(context, TcpClientService::class.java).apply {
            action = "SEND_DATA"
            putExtra("command", 6) // CMD_RESUME
            putExtra("data", "")
        }
        val resumePendingIntent = PendingIntent.getService(
            context, 3, resumeIntent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val tcpStopIntent = Intent(context, TcpClientService::class.java).apply {
            action = "SEND_DATA"
            putExtra("command", 7) // CMD_STOP
            putExtra("data", "")
        }
        val tcpStopPendingIntent = PendingIntent.getService(
            context, 5, tcpStopIntent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setContentTitle("TCP Client")
            .setContentText(status)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", tcpStopPendingIntent)
            .addAction(android.R.drawable.ic_media_pause, "Pause", pausePendingIntent)
            .addAction(android.R.drawable.ic_media_play, "Play", resumePendingIntent)
            .addAction(
                android.R.drawable.ic_lock_power_off, "Disconnect", stopPendingIntent
            )
            .setStyle(androidx.media.app.NotificationCompat.MediaStyle()
                .setShowActionsInCompactView(1, 2, 3)) // Pause, Play, Forward
            .build()
    }

    fun updateNotification(status: String) {
        notificationManager.notify(NOTIFICATION_ID, getNotification(status))
    }
}
