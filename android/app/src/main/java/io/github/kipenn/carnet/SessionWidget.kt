package io.github.kipenn.carnet

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews

/**
 * Widget d'écran d'accueil, de 2×2 à toute la largeur.
 *  - Sans session : boutons Lecture et Étude, qui ouvrent la fenêtre rapide.
 *  - Session en cours : titre, chrono (ou compte à rebours), Pause et Terminer.
 *  - Session terminée : Reprendre et Publier.
 */
class SessionWidget : AppWidgetProvider() {

    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) = updateAll(ctx)

    // Avant Android 12, on choisit la version à chaque redimensionnement
    override fun onAppWidgetOptionsChanged(ctx: Context, mgr: AppWidgetManager, id: Int, options: Bundle) = updateAll(ctx)

    override fun onReceive(ctx: Context, intent: Intent) {
        super.onReceive(ctx, intent)
        when (intent.action) {
            ACTION_PAUSE -> SessionStore.pause(ctx)
            ACTION_RESUME -> SessionStore.resume(ctx)
        }
    }

    companion object {
        private const val ACTION_PAUSE = "io.github.kipenn.carnet.PAUSE"
        private const val ACTION_RESUME = "io.github.kipenn.carnet.RESUME"
        private const val SMALL_MAX_WIDTH_DP = 170

        fun updateAll(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, SessionWidget::class.java))
            for (id in ids) {
                val views = if (Build.VERSION.SDK_INT >= 31) {
                    // Android choisit la plus grande version qui tient dans la taille du widget
                    RemoteViews(mapOf(SizeF(100f, 100f) to build(ctx, true), SizeF(SMALL_MAX_WIDTH_DP.toFloat(), 100f) to build(ctx, false)))
                } else {
                    val w = mgr.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250)
                    build(ctx, w < SMALL_MAX_WIDTH_DP)
                }
                mgr.updateAppWidget(id, views)
            }
        }

        private fun build(ctx: Context, small: Boolean): RemoteViews {
            val v = RemoteViews(ctx.packageName, if (small) R.layout.widget_session_small else R.layout.widget_session)
            val s = SessionStore.get(ctx)
            v.setOnClickPendingIntent(R.id.w_head, openApp(ctx))

            if (s == null) {
                v.setViewVisibility(R.id.w_idle, View.VISIBLE)
                v.setViewVisibility(R.id.w_active, View.GONE)
                v.setOnClickPendingIntent(R.id.w_lecture, dialog(ctx, SessionDialogActivity.MODE_START, "lecture", 1))
                v.setOnClickPendingIntent(R.id.w_etude, dialog(ctx, SessionDialogActivity.MODE_START, "etude", 2))
                return v
            }

            v.setViewVisibility(R.id.w_idle, View.GONE)
            v.setViewVisibility(R.id.w_active, View.VISIBLE)
            val kind = s.optString("kind")
            val subject = SessionStore.subjectLabel(ctx, s.optString("subject"))
            val title = s.optString("title")
            v.setTextViewText(R.id.w_title, if (title.isNotBlank()) title else subject)
            if (!small) v.setTextViewText(R.id.w_kind, (if (kind == "lecture") "Lecture" else "Étude") + " · " + subject)

            val running = SessionStore.running(s)
            val stopped = s.optBoolean("stopped")
            val target = SessionStore.targetMs(s)
            val elapsed = SessionStore.elapsedMs(s)
            // Le chrono défile tout seul à partir d'une base, sans mise à jour chaque seconde.
            // Session minutée : compte à rebours jusqu'à la durée visée.
            if (target > 0 && !stopped) {
                v.setChronometer(R.id.w_chrono, SystemClock.elapsedRealtime() + (target - elapsed), null, running)
                v.setChronometerCountDown(R.id.w_chrono, true)
            } else {
                v.setChronometer(R.id.w_chrono, SystemClock.elapsedRealtime() - elapsed, null, running)
                v.setChronometerCountDown(R.id.w_chrono, false)
            }
            val goal = if (target > 0 && !stopped) " · " + SessionStore.fmtDur(target) else ""
            v.setTextViewText(R.id.w_status, when {
                running -> "En cours$goal"
                stopped -> "Terminée"
                else -> "En pause$goal"
            })

            val left = if (running) broadcast(ctx, ACTION_PAUSE) else broadcast(ctx, ACTION_RESUME)
            val right = dialog(ctx, SessionDialogActivity.MODE_FINISH, kind, 3)
            v.setOnClickPendingIntent(R.id.w_left, left)
            v.setOnClickPendingIntent(R.id.w_right, right)
            if (small) {
                v.setImageViewResource(R.id.w_left, if (running) R.drawable.w_ic_pause else R.drawable.w_ic_play)
                v.setInt(R.id.w_left, "setColorFilter", 0xFF1F1B16.toInt())
                v.setImageViewResource(R.id.w_right, if (stopped) R.drawable.w_ic_check else R.drawable.w_ic_stop)
                v.setInt(R.id.w_right, "setColorFilter", 0xFFFFFFFF.toInt())
                v.setContentDescription(R.id.w_left, if (running) "Pause" else "Reprendre")
                v.setContentDescription(R.id.w_right, if (stopped) "Publier" else "Terminer")
            } else {
                v.setTextViewText(R.id.w_left, if (running) "Pause" else "Reprendre")
                v.setTextViewText(R.id.w_right, if (stopped) "Publier" else "Terminer")
            }
            return v
        }

        private fun broadcast(ctx: Context, action: String): PendingIntent =
            PendingIntent.getBroadcast(
                ctx, action.hashCode(),
                Intent(ctx, SessionWidget::class.java).setAction(action),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

        private fun dialog(ctx: Context, mode: String, kind: String, code: Int): PendingIntent =
            PendingIntent.getActivity(
                ctx, code,
                Intent(ctx, SessionDialogActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    .putExtra(SessionDialogActivity.EXTRA_MODE, mode)
                    .putExtra(SessionDialogActivity.EXTRA_KIND, kind),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

        private fun openApp(ctx: Context): PendingIntent =
            PendingIntent.getActivity(
                ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
            )
    }
}
