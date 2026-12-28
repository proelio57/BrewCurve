package com.brewlog.app.machine

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.brewlog.app.BrewCurveApplication
import com.brewlog.app.MainActivity
import com.brewlog.app.R
import com.brewlog.app.domain.tr
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The notification that asks "Done steaming?" while another app is open or the phone is locked. */
object SteamNotice {
    private const val CHANNEL_ID = "machine_steamed"
    private const val NOTIFICATION_ID = 3001
    internal const val SWITCH_OFF = "com.brewlog.app.STEAMED_SWITCH_OFF"
    internal const val KEEP_ON = "com.brewlog.app.STEAMED_KEEP_ON"

    fun show(context: Context, question: String) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            // High: it matters now, while the machine is still on.
            NotificationChannel(CHANNEL_ID, tr("After steaming"), NotificationManager.IMPORTANCE_HIGH).apply {
                description = tr("Asks whether to switch the machine off when you are done steaming")
            },
        )
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        fun answer(action: String) =
            PendingIntent.getBroadcast(context, 0, Intent(context, SteamNoticeReceiver::class.java).setAction(action), flags)
        // A tap on the notification itself only opens the app, which shows the question.
        val open = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFF6B35C9.toInt())
            .setContentTitle(tr("Done steaming?"))
            .setContentText(question)
            .setStyle(NotificationCompat.BigTextStyle().bigText(question))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(context, NOTIFICATION_ID, open, flags))
            .addAction(0, tr("Switch off"), answer(SWITCH_OFF))
            .addAction(0, tr("Not now"), answer(KEEP_ON))
            .build()
        try {
            manager.notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // Notification permission withheld (Android 13+): the app asks when it is opened.
        }
    }

    fun cancel(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
    }
}

/** "Switch off" or "Not now" on the notification. */
class SteamNoticeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val container = (context.applicationContext as BrewCurveApplication).container
        val job = when (intent.action) {
            SteamNotice.SWITCH_OFF -> container.power.answer(switchOff = true)
            SteamNotice.KEEP_ON -> container.power.answer(switchOff = false)
            else -> null
        } ?: return
        // The app may only just have been started for this: give the connection a moment.
        val pending = goAsync()
        container.scope.launch {
            withTimeoutOrNull(8_000) { job.join() }
            pending.finish()
        }
    }
}
