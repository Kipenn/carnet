package io.github.kipenn.carnet

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * La session en cours, partagée entre la page web, le widget et la fenêtre rapide.
 * Format : {kind, subject, title, author, startPage, startedAt, elapsed, stopped, target, focus}
 *  - startedAt : heure de (re)démarrage en ms, 0 si le chrono est arrêté
 *  - elapsed   : temps déjà compté avant startedAt
 *  - stopped   : « Terminer » touché, la session attend d'être publiée
 *  - target    : durée visée en minutes, 0 = libre ; le chrono s'arrête seul à la fin
 *  - focus     : bloquer les applis choisies pendant cette session
 */
object SessionStore {

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("session", Context.MODE_PRIVATE)

    fun get(ctx: Context): JSONObject? =
        prefs(ctx).getString("current", null)?.let { runCatching { JSONObject(it) }.getOrNull() }

    /** Enregistre (ou efface avec null) puis met à jour le widget et le mode focus. */
    fun set(ctx: Context, s: JSONObject?) {
        prefs(ctx).edit().apply { if (s == null) remove("current") else putString("current", s.toString()) }.commit()
        FocusState.apply(ctx)
        SessionEnd.schedule(ctx, s)
        SessionWidget.updateAll(ctx)
    }

    fun isRunning(ctx: Context) = get(ctx)?.let { running(it) } ?: false
    fun running(s: JSONObject) = s.optLong("startedAt") > 0

    fun elapsedMs(s: JSONObject): Long {
        val started = s.optLong("startedAt")
        return s.optLong("elapsed") + if (started > 0) System.currentTimeMillis() - started else 0
    }

    fun targetMs(s: JSONObject) = s.optLong("target") * 60_000

    fun start(ctx: Context, kind: String, subject: String, title: String, author: String, startPage: Int?, target: Int, focus: Boolean) {
        set(ctx, JSONObject()
            .put("kind", kind).put("subject", subject).put("title", title).put("author", author)
            .put("startPage", startPage ?: JSONObject.NULL)
            .put("startedAt", System.currentTimeMillis()).put("elapsed", 0).put("stopped", false)
            .put("target", target).put("focus", focus))
    }

    fun pause(ctx: Context) {
        val s = get(ctx) ?: return
        if (!running(s)) return
        set(ctx, s.put("elapsed", elapsedMs(s)).put("startedAt", 0))
    }

    fun resume(ctx: Context) {
        val s = get(ctx) ?: return
        if (running(s)) return
        set(ctx, s.put("startedAt", System.currentTimeMillis()).put("stopped", false))
    }

    fun stop(ctx: Context) {
        val s = get(ctx) ?: return
        var e = elapsedMs(s)
        // Session minutée : on ne compte pas au-delà de la durée visée
        if (targetMs(s) > 0) e = minOf(e, targetMs(s))
        set(ctx, s.put("elapsed", e).put("startedAt", 0).put("stopped", true))
    }

    /* Sessions publiées depuis le widget : la page les ajoute au fil à sa prochaine ouverture */
    fun addPending(ctx: Context, session: JSONObject) {
        val list = JSONArray(prefs(ctx).getString("pending", "[]"))
        list.put(session)
        prefs(ctx).edit().putString("pending", list.toString()).commit()
    }

    fun takePending(ctx: Context): String {
        val p = prefs(ctx).getString("pending", "[]") ?: "[]"
        prefs(ctx).edit().remove("pending").commit()
        return p
    }

    /* Copie de la bibliothèque et des sujets, envoyée par la page, pour la fenêtre rapide */
    fun setData(ctx: Context, json: String) = prefs(ctx).edit().putString("data", json).apply()

    fun data(ctx: Context): JSONObject =
        prefs(ctx).getString("data", null)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()

    fun subjectLabel(ctx: Context, key: String): String {
        val subs = data(ctx).optJSONArray("subjects") ?: return key
        for (i in 0 until subs.length()) {
            val o = subs.getJSONObject(i)
            if (o.optString("key") == key) return o.optString("label", key)
        }
        return key
    }

    /** « 25 min », « 1 h 05 » : même format que la page. */
    fun fmtDur(ms: Long): String {
        val min = Math.round(ms / 60000.0).toInt()
        val h = min / 60
        val m = min % 60
        return when {
            h == 0 -> "$m min"
            m == 0 -> "$h h"
            else -> "$h h " + m.toString().padStart(2, '0')
        }
    }
}
