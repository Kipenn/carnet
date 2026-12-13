package io.github.kipenn.carnet

import android.content.Context

/**
 * État du mode focus, partagé entre la page (via Bridge) et FocusService.
 * « active » vit seulement en mémoire : si le processus de Carnet s'arrête, le blocage s'arrête aussi.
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
    }
}
