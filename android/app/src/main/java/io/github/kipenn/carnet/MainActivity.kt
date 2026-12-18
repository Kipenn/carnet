package io.github.kipenn.carnet

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewClientCompat
import org.json.JSONObject

/** Affiche l'appli web Carnet (assets/index.html) et lui donne accès au mode focus. */
class MainActivity : Activity() {

    private lateinit var web: WebView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Bord à bord : on laisse la place des barres système autour de la page
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val root = FrameLayout(this).apply { setBackgroundColor(0xFFF7F4EE.toInt()) }
        web = WebView(this)
        root.addView(web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(b.left, b.top, b.right, b.bottom)
            WindowInsetsCompat.CONSUMED
        }
        WindowCompat.getInsetsController(window, root).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }

        // Page servie depuis une adresse https locale : localStorage fonctionne normalement
        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.webViewClient = object : WebViewClientCompat() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                loader.shouldInterceptRequest(request.url)

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (request.url.host == HOST) return false
                // Liens externes : navigateur du téléphone
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, request.url)) }
                return true
            }
        }
        web.addJavascriptInterface(Bridge(this), "CarnetAndroid")

        if (savedInstanceState != null) web.restoreState(savedInstanceState)
        else web.loadUrl("https://$HOST/assets/index.html")
        handleBlocked(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleBlocked(intent)
    }

    /** Le mode focus nous a ramenés ici depuis une appli bloquée : on le dit dans la page. */
    private fun handleBlocked(intent: Intent?) {
        val label = intent?.getStringExtra(EXTRA_BLOCKED) ?: return
        intent.removeExtra(EXTRA_BLOCKED)
        web.postDelayed({
            web.evaluateJavascript("window.carnetBlocked && window.carnetBlocked(${JSONObject.quote(label)})", null)
        }, 300)
    }

    override fun onResume() {
        super.onResume()
        web.onResume()
        // Au retour des réglages Android, la page met à jour l'état du mode focus
        web.evaluateJavascript("window.carnetResume && window.carnetResume()", null)
    }

    override fun onPause() {
        web.onPause()
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    @Deprecated("Retour système")
    override fun onBackPressed() {
        // Retour = page précédente ; sur la première page, on passe en arrière-plan sans fermer la session
        if (web.canGoBack()) web.goBack() else moveTaskToBack(true)
    }

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }

    /** Android 13+ : la notification « Session en cours » demande l'accord de l'utilisateur. */
    fun askNotifications() {
        if (android.os.Build.VERSION.SDK_INT < 33) return
        if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED) return
        requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
    }

    /** Exécute du JavaScript dans la page (depuis le fil principal). */
    fun evalJs(code: String) = runOnUiThread { web.evaluateJavascript(code, null) }

    companion object {
        const val HOST = "appassets.androidplatform.net"
        const val EXTRA_BLOCKED = "blocked"
    }
}
