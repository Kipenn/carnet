package io.github.kipenn.carnet

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.ServiceCompat

/**
 * Tourne pendant que le chrono d'une session tourne.
 * Toutes les 0,6 s, regarde quelle appli est passée au premier plan (accès à l'utilisation) ;
 * si elle est bloquée, ramène Carnet devant (affichage par-dessus les autres applis).
 */
class FocusService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var lastCheck = 0L
    private val tick = object : Runnable {
        override fun run() {
            check()
            if (FocusState.active) handler.postDelayed(this, 600)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startInForeground()
        if (!FocusState.active) {
            stopSelf()
            return START_NOT_STICKY
        }
        lastCheck = System.currentTimeMillis() - 1000
        handler.removeCallbacks(tick)
        handler.post(tick)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        super.onDestroy()
    }

    private fun check() {
        if (!FocusState.active) {
            stopSelf()
            return
        }
        SessionStore.get(this)?.let { s ->
            if (SessionStore.targetMs(s) > 0 && SessionStore.elapsedMs(s) >= SessionStore.targetMs(s)) {
                SessionEnd.end(this)
                return
            }
        }
        val usm = getSystemService(UsageStatsManager::class.java) ?: return
        val now = System.currentTimeMillis()
        val events = usm.queryEvents(lastCheck, now)
        lastCheck = now
        var foreground: String? = null
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            @Suppress("DEPRECATION")
            if (e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) foreground = e.packageName
        }
        val pkg = foreground ?: return
        if (pkg == packageName || pkg !in FocusState.blocked(this)) return

        val label = runCatching {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        }.getOrDefault(pkg)
        runCatching {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra(MainActivity.EXTRA_BLOCKED, label)
            )
        }
    }

    private fun startInForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.focus_channel), NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Session en cours")
            .setContentText("Les applis choisies restent fermées jusqu'à la pause")
            .setOngoing(true)
            .setContentIntent(open)
            .build()
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, 1, n, type)
    }

    companion object {
        const val CHANNEL = "session"
    }
}
