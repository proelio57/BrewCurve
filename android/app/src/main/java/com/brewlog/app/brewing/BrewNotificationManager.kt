package com.brewlog.app.brewing

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.brewlog.app.MainActivity
import com.brewlog.app.R
import com.brewlog.app.domain.tr

/** What the notification says; it is only posted again when this changes. [progress]: seconds into the step, of its length. */
data class NotificationContent(val title: String, val text: String, val timer: Boolean, val progress: Pair<Int, Int>? = null)

/** The time next to the app's name, which the system ticks: up from the [seconds] so far, or down from those left. */
data class NotificationClock(val seconds: Double, val countsDown: Boolean)

/**
 * Ongoing notification from "Start brew" to the end of the brew: first what to do, then the timer and the step.
 * Equivalent to iOS BrewLiveActivity (Lock Screen timer and Dynamic Island).
 */
object BrewNotificationManager {
    private const val CHANNEL_ID = "brew_session"
    const val NOTIFICATION_ID = 1001

    fun build(context: Context, content: NotificationContent, clock: NotificationClock?): Notification {
        val manager = context.getSystemService(NotificationManager::class.java)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                tr("Brew Assistant"),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = tr("Shows live timer, step and weight while brewing")
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val offset = ((clock?.seconds ?: 0.0) * 1000).toLong()
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFF6B35C9.toInt())
            .setContentTitle(content.title)
            .setContentText(content.text)
            // The system ticks the time itself, so it runs every second even between updates.
            .setUsesChronometer(clock != null)
            .setChronometerCountDown(clock?.countsDown == true)
            .setShowWhen(clock != null)
            .setWhen(System.currentTimeMillis() + if (clock?.countsDown == true) offset else -offset)
            .apply { content.progress?.let { (done, length) -> setProgress(length, done, false) } }
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pendingIntent)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            // Otherwise Android may hold back a service's notification for ten seconds.
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    fun show(context: Context, content: NotificationContent, clock: NotificationClock?) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        try {
            manager.notify(NOTIFICATION_ID, build(context, content, clock))
        } catch (_: SecurityException) {
            // Notification permission might be withheld on Android 13+
        }
    }

    fun dismiss(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        manager.cancel(NOTIFICATION_ID)
    }
}
