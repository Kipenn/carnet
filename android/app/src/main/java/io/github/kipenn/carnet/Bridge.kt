package io.github.kipenn.carnet

import android.Manifest
import android.app.AppOpsManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.webkit.JavascriptInterface
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject

/** Ce que la page peut demander à Android, sous le nom window.CarnetAndroid. */
class Bridge(private val activity: MainActivity) {

    /** Bloquer (true) ou libérer (false) les applis choisies. Appelé quand le chrono démarre ou s'arrête. */
    @JavascriptInterface
    fun setFocus(on: Boolean) {
        FocusState.active = on
        val service = Intent(activity, FocusService::class.java)
        if (on && usageGranted() && overlayGranted() && FocusState.blocked(activity).isNotEmpty()) {
            askNotifications()
            runCatching { ContextCompat.startForegroundService(activity, service) }
        } else if (!on) {
            activity.stopService(service)
        }
    }

    @JavascriptInterface
    fun state(): String {
        val usage = usageGranted()
        val overlay = overlayGranted()
        return JSONObject()
            .put("usage", usage)
            .put("overlay", overlay)
            .put("service", usage && overlay)
            .put("active", FocusState.active)
            .put("blocked", JSONArray(FocusState.blocked(activity).toList()))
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
        FocusState.setBlocked(activity, (0 until arr.length()).map { arr.getString(it) }.toSet())
    }

    /** Réglage « Accès aux données d'utilisation » : savoir quelle appli s'ouvre. */
    @JavascriptInterface
    fun openUsageSettings() = open(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))

    /** Réglage « Affichage par-dessus les autres applis » : pouvoir revenir sur Carnet. */
    @JavascriptInterface
    fun openOverlaySettings() = open(
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + activity.packageName))
    )

    private fun open(intent: Intent) {
        activity.runOnUiThread { runCatching { activity.startActivity(intent) } }
    }

    private fun askNotifications() {
        if (Build.VERSION.SDK_INT < 33) return
        if (activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        activity.runOnUiThread { activity.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1) }
    }

    private fun overlayGranted() = Settings.canDrawOverlays(activity)

    private fun usageGranted(): Boolean {
        val ops = activity.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = if (Build.VERSION.SDK_INT >= 29) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), activity.packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), activity.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }
}
