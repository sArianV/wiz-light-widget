package com.sarianv.wizlight.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import com.sarianv.wizlight.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(val version: String, val tag: String, val apkUrl: String)

/**
 * Busca versiones nuevas en los releases de GitHub. Los releases de Android usan el tag
 * "android-vX.Y.Z" y llevan un .apk adjunto; los "vX.Y.Z" son de la app de escritorio.
 */
class UpdateChecker(context: Context) {
    private val appContext = context.applicationContext

    suspend fun check(): UpdateInfo? = withContext(Dispatchers.IO) {
        try {
            val conn = open(RELEASES_URL, timeoutMs = 6000)
            val releases = JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
            for (i in 0 until releases.length()) {
                val release = releases.getJSONObject(i)
                if (release.optBoolean("draft") || release.optBoolean("prerelease")) continue

                val tag = release.optString("tag_name")
                if (!tag.startsWith(TAG_PREFIX)) continue

                // GitHub devuelve los más nuevos primero: el primero "android-v" es el último.
                val version = tag.removePrefix(TAG_PREFIX)
                if (compareVersions(version, BuildConfig.VERSION_NAME) <= 0) return@withContext null

                val assets = release.getJSONArray("assets")
                for (j in 0 until assets.length()) {
                    val asset = assets.getJSONObject(j)
                    if (asset.optString("name").endsWith(".apk", ignoreCase = true)) {
                        return@withContext UpdateInfo(version, tag, asset.getString("browser_download_url"))
                    }
                }
                return@withContext null
            }
            null
        } catch (_: Exception) {
            // Sin internet, límite de GitHub, etc.: no es crítico, se sigue con la versión actual.
            null
        }
    }

    suspend fun download(info: UpdateInfo, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(appContext.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val target = File(dir, "LucesWiz-${info.version}.apk")

        val conn = open(info.apkUrl, timeoutMs = 20000)
        val total = conn.contentLengthLong
        conn.inputStream.use { input ->
            target.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var readTotal = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    readTotal += read
                    if (total > 0) onProgress(readTotal.toFloat() / total)
                }
            }
        }
        target
    }

    /** Abre el instalador de Android; si falta el permiso de "apps desconocidas", abre ese ajuste. */
    fun install(apk: File): Boolean {
        if (!appContext.packageManager.canRequestPackageInstalls()) {
            appContext.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${appContext.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return false
        }
        val uri = FileProvider.getUriForFile(appContext, "${appContext.packageName}.fileprovider", apk)
        appContext.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        return true
    }

    private fun open(url: String, timeoutMs: Int): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "LucesWiz-Android-Updater")
        }

    private fun compareVersions(a: String, b: String): Int {
        val pa = a.split(".").map { it.toIntOrNull() ?: 0 }
        val pb = b.split(".").map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val diff = pa.getOrElse(i) { 0 } - pb.getOrElse(i) { 0 }
            if (diff != 0) return diff
        }
        return 0
    }

    private companion object {
        const val RELEASES_URL = "https://api.github.com/repos/sArianV/wiz-light-widget/releases?per_page=30"
        const val TAG_PREFIX = "android-v"
    }
}
