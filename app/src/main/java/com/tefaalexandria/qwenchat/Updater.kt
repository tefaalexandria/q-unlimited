package com.tefaalexandria.qwenchat

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * In-app update: fetch the newest release from GitHub, download its APK into
 * the app's cache, and hand it to the system installer. The user sees the
 * normal Android install prompt and decides.
 */
object Updater {

    data class Release(val tag: String, val apkUrl: String?)

    private fun getText(url: String): String? = try {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 15_000
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.inputStream.bufferedReader().use { it.readText() }
    } catch (e: Exception) {
        null
    }

    /** Newest published release, with the APK asset when it has one. */
    fun latest(): Release? {
        val body = getText(RELEASES_API) ?: return null
        val tag = Regex("\"tag_name\"\\s*:\\s*\"v?([^\"]+)\"").find(body)
            ?.groupValues?.get(1) ?: return null
        val apk = Regex("\"browser_download_url\"\\s*:\\s*\"([^\"]+\\.apk)\"")
            .find(body)?.groupValues?.get(1)
        return Release(tag, apk)
    }

    fun isNewer(latest: String, current: String): Boolean {
        fun parts(v: String) = v.split('.').map { it.toIntOrNull() ?: 0 }
        val a = parts(latest)
        val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /**
     * Downloads [url] and opens the system installer. Runs on a background
     * thread; [onProgress] is called with 0..100, [onDone] with an error text
     * or null on success.
     */
    fun downloadAndInstall(
        context: Context,
        url: String,
        onProgress: (Int) -> Unit,
        onDone: (String?) -> Unit
    ) {
        try {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            val target = File(dir, "q-unlimited.apk")
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 15_000
            conn.readTimeout = 60_000
            conn.instanceFollowRedirects = true
            conn.inputStream.use { input ->
                val total = conn.contentLengthLong
                var copied = 0L
                target.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                        copied += read
                        if (total > 0) onProgress(((copied * 100) / total).toInt())
                    }
                }
            }
            if (target.length() < 1_000_000) {
                onDone("الملف اللي نزل مش APK سليم.")
                return
            }
            val uri: Uri = FileProvider.getUriForFile(
                context, context.packageName + ".files", target
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            onDone(null)
        } catch (e: Exception) {
            onDone("مش قادر أنزّل التحديث: ${e.message ?: "خطأ غير معروف"}")
        }
    }
}
