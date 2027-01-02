package com.brewlog.app.brewing

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import com.brewlog.app.AppContainer
import com.brewlog.app.BrewCurveApplication
import com.brewlog.app.domain.tr

/**
 * Keeps the app running from "Start brew" to the end, so Android neither freezes nor closes it while you use another
 * app or lock the phone. The brew itself is in [LiveBrew]; this only shows its notification. Afterwards it goes on while
 * the milk is steamed, to notice when that is done (MachinePower).
 */
class BrewService : Service() {
    private val container get() = (application as BrewCurveApplication).container
    private val brew get() = container.activeBrew

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val brew = brew
        if (brew == null && !container.power.watching) {
            stopSelf()
            return START_NOT_STICKY
        }
        val content = brew?.notificationContent()
            ?: NotificationContent(tr("Steaming the milk"), tr("BrewCurve notices when you are done."), timer = false)
        val notification = BrewNotificationManager.build(this, content, brew?.notificationClock)
        // Refused by the system: the brew goes on as long as the app is open.
        runCatching {
            ServiceCompat.startForeground(this, BrewNotificationManager.NOTIFICATION_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        }.onFailure { Log.w("BrewService", "Not in the foreground", it) }
        return START_NOT_STICKY
    }

    /** Swiped away in the recent apps: a running brew goes on, one that hasn't started is over. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        brew?.takeIf { it.session.phase != BrewPhase.BREWING }?.discard()
    }

    companion object {
        /** Called with the app in front or the service already running, so a plain start is allowed. */
        fun start(context: Context) {
            runCatching { context.startService(Intent(context, BrewService::class.java)) }
                .onFailure { Log.w("BrewService", "Not started", it) }
        }

        /** A brew or steaming started or ended. */
        fun refresh(context: Context, container: AppContainer) {
            if (container.activeBrew != null || container.power.watching) start(context) else stop(context)
        }

        private fun stop(context: Context) {
            context.stopService(Intent(context, BrewService::class.java))
            BrewNotificationManager.dismiss(context)
        }
    }
}
