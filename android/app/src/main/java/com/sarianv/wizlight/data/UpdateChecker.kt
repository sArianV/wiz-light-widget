package com.sarianv.wizlight.data

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.IntentCompat
import com.sarianv.wizlight.BuildConfig
import com.sarianv.wizlight.MainActivity
import com.sarianv.wizlight.wizApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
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

    /** Resultados de la instalación que no terminan con la app reiniciada (cancelada o fallida). */
    val installResults = MutableSharedFlow<InstallResult>(extraBufferCapacity = 1)

    /**
     * Instala el APK con PackageInstaller: Android muestra solo su aviso de confirmación
     * ("¿Actualizar esta app?"), que [UpdateInstallReceiver] abre. La confirmación es a
     * propósito: sin una pantalla del instalador abierta, Play Protect no puede mostrar su
     * aviso para apps que no vienen de Play Store y la instalación queda trabada.
     * Si falta el permiso de "apps desconocidas", abre ese ajuste y devuelve false.
     */
    suspend fun install(apk: File): Boolean = withContext(Dispatchers.IO) {
        if (!appContext.packageManager.canRequestPackageInstalls()) {
            appContext.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${appContext.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return@withContext false
        }

        val installer = appContext.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(appContext.packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
            }
        }
        val sessionId = installer.createSession(params)
        try {
            installer.openSession(sessionId).use { session ->
                apk.inputStream().use { input ->
                    session.openWrite("base.apk", 0, apk.length()).use { output ->
                        input.copyTo(output)
                        session.fsync(output)
                    }
                }
                // Marca que la actualización la pidió la app, para reabrirla cuando termine.
                prefs().edit().putLong(KEY_SELF_UPDATE_AT, System.currentTimeMillis()).commit()
                val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                val status = PendingIntent.getBroadcast(
                    appContext, sessionId,
                    Intent(appContext, UpdateInstallReceiver::class.java).setAction(ACTION_INSTALL_STATUS),
                    PendingIntent.FLAG_UPDATE_CURRENT or mutable,
                )
                session.commit(status.intentSender)
            }
        } catch (e: Exception) {
            installer.abandonSession(sessionId)
            clearSelfUpdate()
            throw e
        }
        true
    }

    /** True si hay una actualización pedida por la app hace poco (para reabrirla al terminar). */
    fun consumeSelfUpdate(): Boolean {
        val at = prefs().getLong(KEY_SELF_UPDATE_AT, 0)
        clearSelfUpdate()
        return at > 0 && System.currentTimeMillis() - at < SELF_UPDATE_WINDOW_MS
    }

    fun clearSelfUpdate() {
        prefs().edit().remove(KEY_SELF_UPDATE_AT).apply()
    }

    /** Borra los APK descargados una vez instalada la actualización. */
    fun deleteDownloads() {
        File(appContext.cacheDir, "updates").deleteRecursively()
    }

    private fun prefs() = appContext.getSharedPreferences("updates", Context.MODE_PRIVATE)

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

    companion object {
        const val ACTION_INSTALL_STATUS = "com.sarianv.wizlight.UPDATE_INSTALL_STATUS"
        private const val RELEASES_URL = "https://api.github.com/repos/sArianV/wiz-light-widget/releases?per_page=30"
        private const val TAG_PREFIX = "android-v"
        private const val KEY_SELF_UPDATE_AT = "self_update_at"
        private const val SELF_UPDATE_WINDOW_MS = 10 * 60 * 1000L
    }
}

sealed interface InstallResult {
    data object Cancelled : InstallResult
    data class Failed(val message: String) : InstallResult
}

/**
 * Recibe el resultado de PackageInstaller y, después de una actualización pedida desde la app,
 * la vuelve a abrir (MY_PACKAGE_REPLACED llega a la versión nueva).
 */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val updates = context.wizApp.updates
        when (intent.action) {
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                updates.deleteDownloads()
                if (updates.consumeSelfUpdate()) {
                    // Android puede bloquear abrir una pantalla desde segundo plano; en ese caso
                    // la app queda actualizada y se abre a mano.
                    runCatching {
                        context.startActivity(
                            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                }
            }

            UpdateChecker.ACTION_INSTALL_STATUS -> when (
                val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
            ) {
                // Se abre el aviso de confirmación de Android.
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                    if (confirm != null) context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }

                PackageInstaller.STATUS_SUCCESS -> Unit

                PackageInstaller.STATUS_FAILURE_ABORTED -> {
                    updates.clearSelfUpdate()
                    updates.installResults.tryEmit(InstallResult.Cancelled)
                }

                else -> {
                    updates.clearSelfUpdate()
                    val detail = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "código $status"
                    updates.installResults.tryEmit(InstallResult.Failed("No se pudo instalar la actualización ($detail)."))
                }
            }
        }
    }
}
