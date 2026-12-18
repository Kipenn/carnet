package io.github.kipenn.carnet

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.webkit.JavascriptInterface
import org.json.JSONArray
import org.json.JSONObject

/** Ce que la page peut demander à Android, sous le nom window.CarnetAndroid. */
class Bridge(private val activity: MainActivity) {

    companion object {
        @Volatile private var lastCheck = 0L
    }

    /* ---- Session partagée avec le widget ---- */

    @JavascriptInterface
    fun getSession(): String = SessionStore.get(activity)?.toString() ?: "null"

    /** La page envoie l'état de son chrono à chaque changement ("null" = pas de session). */
    @JavascriptInterface
    fun setSession(json: String) {
        val s = if (json == "null") null else JSONObject(json)
        activity.runOnUiThread {
            if (s != null && SessionStore.running(s)) activity.askNotifications()
            SessionStore.set(activity, s)
        }
    }

    @JavascriptInterface
    fun takePending(): String = SessionStore.takePending(activity)

    @JavascriptInterface
    fun syncData(json: String) = SessionStore.setData(activity, json)

    /* ---- Mises à jour ---- */

    @JavascriptInterface
    fun version(): String = "0.1." + Updater.currentVersion(activity)

    /** Cherche une version plus récente ; si oui, appelle carnetUpdate({versionCode, versionName}) dans la page. */
    @JavascriptInterface
    fun checkUpdate() {
        val now = System.currentTimeMillis()
        if (now - lastCheck < 30 * 60_000) return
        lastCheck = now
        Thread {
            val latest = Updater.latestIfNewer(activity) ?: return@Thread
            activity.evalJs("window.carnetUpdate && window.carnetUpdate($latest)")
        }.start()
    }

    /** Télécharge et ouvre l'installeur. La page suit l'avancement avec carnetUpdateState(état, %). */
    @JavascriptInterface
    fun installUpdate() {
        if (!Updater.canInstall(activity)) {
            activity.runOnUiThread { runCatching { Updater.openInstallPermission(activity) } }
            state("permission")
            return
        }
        Thread {
            try {
                val file = Updater.download(activity) { pct -> state("download", pct) }
                activity.runOnUiThread { Updater.install(activity, file) }
                state("install")
            } catch (e: Exception) {
                state("error")
            }
        }.start()
    }

    private fun state(s: String, pct: Int = 0) =
        activity.evalJs("window.carnetUpdateState && window.carnetUpdateState('$s', $pct)")

    /* ---- Mode focus ---- */

    @JavascriptInterface
    fun refreshFocus() = activity.runOnUiThread { FocusState.apply(activity) }

    @JavascriptInterface
    fun state(): String {
        val usage = FocusState.usageGranted(activity)
        val overlay = FocusState.overlayGranted(activity)
        return JSONObject()
            .put("usage", usage)
            .put("overlay", overlay)
            .put("service", usage && overlay)
            .put("active", FocusState.active)
            .put("blocked", JSONArray(FocusState.blocked(activity).toList()))
            .put("exactAlarm", SessionEnd.canExact(activity))
            .toString()
    }

    /** Applis installées qu'on peut ouvrir depuis l'écran d'accueil, sauf Carnet. */
    @JavascriptInterface
    fun apps(): String {
        val pm = activity.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val list = pm.queryIntentActivities(launcher, 0)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .filter { it.first != activity.packageName }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
        return JSONArray(list.map { JSONObject().put("pkg", it.first).put("label", it.second) }).toString()
    }

    @JavascriptInterface
    fun setBlocked(json: String) {
        val arr = JSONArray(json)
        val set = (0 until arr.length()).map { arr.getString(it) }.toSet()
        activity.runOnUiThread { FocusState.setBlocked(activity, set) }
    }

    /** Réglage « Accès aux données d'utilisation » : savoir quelle appli s'ouvre. */
    @JavascriptInterface
    fun openUsageSettings() = open(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))

    /** Réglage « Affichage par-dessus les autres applis » : pouvoir revenir sur Carnet. */
    @JavascriptInterface
    fun openOverlaySettings() = open(
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + activity.packageName))
    )

    /** Réglage « Alarmes et rappels » : arrêter une session minutée pile à l'heure. */
    @JavascriptInterface
    fun openExactAlarmSettings() {
        if (android.os.Build.VERSION.SDK_INT >= 31)
            open(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + activity.packageName)))
    }

    private fun open(intent: Intent) {
        activity.runOnUiThread { runCatching { activity.startActivity(intent) } }
    }
}
