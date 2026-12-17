package io.github.kipenn.carnet

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews

/**
 * Widget d'écran d'accueil.
 *  - Sans session : boutons Lecture et Étude, qui ouvrent la fenêtre rapide.
 *  - Session en cours : titre, chrono qui défile seul, Pause et Terminer.
 *  - Session terminée : Reprendre et Publier.
 */
class SessionWidget : AppWidgetProvider() {

    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        val views = build(ctx)
        ids.forEach { mgr.updateAppWidget(it, views) }
    }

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

        fun updateAll(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, SessionWidget::class.java))
            if (ids.isNotEmpty()) mgr.updateAppWidget(ids, build(ctx))
        }

        private fun build(ctx: Context): RemoteViews {
            val v = RemoteViews(ctx.packageName, R.layout.widget_session)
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
            v.setTextViewText(R.id.w_kind, (if (kind == "lecture") "Lecture" else "Étude") + " · " + subject)

            val running = SessionStore.running(s)
            val stopped = s.optBoolean("stopped")
            // Le chrono du widget défile tout seul à partir de cette base, sans mise à jour chaque seconde
            val base = SystemClock.elapsedRealtime() - SessionStore.elapsedMs(s)
            v.setChronometer(R.id.w_chrono, base, null, running)
            v.setTextViewText(R.id.w_status, when {
                running -> "En cours"
                stopped -> "Terminée"
                else -> "En pause"
            })

            if (running) {
                v.setTextViewText(R.id.w_left, "Pause")
                v.setOnClickPendingIntent(R.id.w_left, broadcast(ctx, ACTION_PAUSE))
            } else {
                v.setTextViewText(R.id.w_left, "Reprendre")
                v.setOnClickPendingIntent(R.id.w_left, broadcast(ctx, ACTION_RESUME))
            }
            v.setTextViewText(R.id.w_right, if (stopped) "Publier" else "Terminer")
            v.setOnClickPendingIntent(R.id.w_right, dialog(ctx, SessionDialogActivity.MODE_FINISH, kind, 3))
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
