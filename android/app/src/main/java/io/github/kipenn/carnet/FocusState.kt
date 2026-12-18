package io.github.kipenn.carnet

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import android.provider.Settings
import androidx.core.content.ContextCompat

/**
 * Mode focus. Il suit la session partagée (SessionStore) :
 * actif seulement quand le chrono tourne, qu'il soit lancé depuis l'appli ou depuis le widget.
 */
object FocusState {
    @Volatile var active = false
    @Volatile private var cache: Set<String>? = null

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("focus", Context.MODE_PRIVATE)

    fun blocked(ctx: Context): Set<String> =
        cache ?: (prefs(ctx).getStringSet("blocked", emptySet()) ?: emptySet()).toSet().also { cache = it }

    fun setBlocked(ctx: Context, packages: Set<String>) {
        prefs(ctx).edit().putStringSet("blocked", packages).apply()
        cache = packages
        apply(ctx)
    }

    /** Démarre ou arrête le service de blocage selon l'état de la session. */
    fun apply(ctx: Context) {
        val s = SessionStore.get(ctx)
        active = s != null && SessionStore.running(s) && s.optBoolean("focus", true)
        val service = Intent(ctx, FocusService::class.java)
        if (active && usageGranted(ctx) && overlayGranted(ctx) && blocked(ctx).isNotEmpty()) {
            runCatching { ContextCompat.startForegroundService(ctx, service) }
        } else {
            ctx.stopService(service)
        }
    }

    fun overlayGranted(ctx: Context) = Settings.canDrawOverlays(ctx)

    fun usageGranted(ctx: Context): Boolean {
        val ops = ctx.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = if (Build.VERSION.SDK_INT >= 29) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }
}
