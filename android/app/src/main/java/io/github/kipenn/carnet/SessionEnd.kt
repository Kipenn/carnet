package io.github.kipenn.carnet

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import org.json.JSONObject

/**
 * Fin d'une session minutée : une alarme arrête le chrono à l'heure prévue,
 * même appli fermée, et une notification propose de publier.
 */
object SessionEnd {

    private const val CHANNEL = "fin"
    private const val NOTIF_ID = 2

    private fun alarmIntent(ctx: Context): PendingIntent =
        PendingIntent.getBroadcast(
            ctx, 10, Intent(ctx, SessionEndReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    fun canExact(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 31 || ctx.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    /** Programme (ou annule) l'alarme selon la session enregistrée. */
    fun schedule(ctx: Context, s: JSONObject?) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = alarmIntent(ctx)
        am.cancel(pi)
        if (s == null || !SessionStore.running(s) || SessionStore.targetMs(s) <= 0) return
        val at = System.currentTimeMillis() + (SessionStore.targetMs(s) - SessionStore.elapsedMs(s)).coerceAtLeast(0)
        if (canExact(ctx)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    /** Arrête la session à sa durée visée et prévient l'utilisateur. */
    fun end(ctx: Context) {
        val s = SessionStore.get(ctx) ?: return
        if (!SessionStore.running(s)) return
        SessionStore.stop(ctx)

        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Fin de session", NotificationManager.IMPORTANCE_HIGH)
        )
        val open = PendingIntent.getActivity(
            ctx, 11,
            Intent(ctx, SessionDialogActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra(SessionDialogActivity.EXTRA_MODE, SessionDialogActivity.MODE_FINISH),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val title = s.optString("title").ifBlank { SessionStore.subjectLabel(ctx, s.optString("subject")) }
        val n = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Temps écoulé")
            .setContentText("$title · ${SessionStore.fmtDur(SessionStore.targetMs(s))}. Touche pour publier la session")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(NOTIF_ID, n) }
    }
}

class SessionEndReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val s = SessionStore.get(ctx) ?: return
        if (SessionStore.running(s) && SessionStore.elapsedMs(s) >= SessionStore.targetMs(s) - 2000) SessionEnd.end(ctx)
        else SessionEnd.schedule(ctx, s) // session reprise ou durée changée entre-temps
    }
}
