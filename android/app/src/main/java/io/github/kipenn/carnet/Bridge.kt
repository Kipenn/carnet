package io.github.kipenn.carnet

import android.content.ComponentName
import android.content.Intent
import android.provider.Settings
import android.webkit.JavascriptInterface
import org.json.JSONArray
import org.json.JSONObject

/** Ce que la page peut demander à Android, sous le nom window.CarnetAndroid. */
class Bridge(private val activity: MainActivity) {

    /** Bloquer (true) ou libérer (false) les applis choisies. Appelé quand le chrono démarre ou s'arrête. */
    @JavascriptInterface
    fun setFocus(on: Boolean) {
        FocusState.active = on
    }

    @JavascriptInterface
    fun state(): String = JSONObject()
        .put("service", serviceEnabled())
        .put("active", FocusState.active)
        .put("blocked", JSONArray(FocusState.blocked(activity).toList()))
        .toString()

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

    @JavascriptInterface
    fun openAccessibilitySettings() {
        activity.runOnUiThread {
            runCatching { activity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }
    }

    @JavascriptInterface
    fun openAppSettings() {
        activity.runOnUiThread {
            runCatching {
                activity.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                        .setData(android.net.Uri.fromParts("package", activity.packageName, null))
                )
            }
        }
    }

    private fun serviceEnabled(): Boolean {
        val enabled = Settings.Secure.getString(
            activity.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val me = ComponentName(activity, FocusService::class.java)
        return enabled.split(':').any { ComponentName.unflattenFromString(it) == me }
    }
}
