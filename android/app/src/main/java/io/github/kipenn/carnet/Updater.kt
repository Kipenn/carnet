package io.github.kipenn.carnet

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Mises à jour depuis la release GitHub « android » :
 * version.json dit quelle est la dernière version, carnet.apk est la nouvelle appli.
 * Fonctionne parce que toutes les versions sont signées avec la même clé.
 */
object Updater {

    private const val BASE = "https://github.com/Kipenn/carnet/releases/latest/download/"

    fun currentVersion(ctx: Context): Long {
        val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        return if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
    }

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            useCaches = false
        }

    /** La dernière version publiée, ou null si l'appli est à jour (ou hors connexion). À appeler hors du fil principal. */
    fun latestIfNewer(ctx: Context): JSONObject? = runCatching {
        val c = open(BASE + "version.json?t=" + System.currentTimeMillis())
        val json = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
        c.disconnect()
        if (json.optLong("versionCode") > currentVersion(ctx)) json else null
    }.getOrNull()

    /** Android demande d'autoriser Carnet à installer des applis, une seule fois. */
    fun canInstall(ctx: Context) = ctx.packageManager.canRequestPackageInstalls()

    fun openInstallPermission(ctx: Context) {
        ctx.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    /** Télécharge carnet.apk dans le cache. onProgress reçoit un pourcentage. À appeler hors du fil principal. */
    fun download(ctx: Context, onProgress: (Int) -> Unit): File {
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
        val file = File(dir, "carnet.apk")
        val c = open(BASE + "carnet.apk")
        val total = c.contentLengthLong
        c.inputStream.use { input ->
            file.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                var done = 0L
                var last = -1
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    done += n
                    if (total > 0) {
                        val pct = (done * 100 / total).toInt()
                        if (pct != last) { last = pct; onProgress(pct) }
                    }
                }
            }
        }
        c.disconnect()
        return file
    }

    /** Ouvre l'installeur d'Android sur l'APK téléchargé : « Mettre à jour ». */
    fun install(ctx: Context, file: File) {
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file)
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
