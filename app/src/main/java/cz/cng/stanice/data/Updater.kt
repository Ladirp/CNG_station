package cz.cng.stanice.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import cz.cng.stanice.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class Release(val versionCode: Int, val versionName: String, val notes: String, val apkUrl: String)

/** Reads the version written into the release notes by the build workflow. */
fun parseRelease(text: String): Release? {
    val o = json.parseToJsonElement(text).jsonObject
    val body = o["body"]?.jsonPrimitive?.content ?: return null
    val code = Regex("""versionCode:\s*(\d+)""").find(body)?.groupValues?.get(1)?.toInt() ?: return null
    val name = Regex("""versionName:\s*(\S+)""").find(body)?.groupValues?.get(1) ?: code.toString()
    val apk = o["assets"]?.jsonArray?.map { it.jsonObject }
        ?.firstOrNull { it["name"]?.jsonPrimitive?.content?.endsWith(".apk") == true }
        ?.get("browser_download_url")?.jsonPrimitive?.content ?: return null
    val notes = body.lines().filterNot { it.startsWith("versionCode") || it.startsWith("versionName") }
        .drop(1).joinToString("\n").trim()
    return Release(code, name, notes, apk)
}

object Updater {
    const val RELEASE_PAGE = "https://github.com/${BuildConfig.UPDATE_REPO}/releases/latest"

    /** Returns the newest release, or null when this phone already has it. */
    suspend fun check(): Release? = withContext(Dispatchers.IO) {
        val c = URL("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 15_000
            c.useCaches = false
            c.setRequestProperty("Accept", "application/vnd.github+json")
            c.setRequestProperty("User-Agent", "CNG-stanice")
            if (c.responseCode != 200) throw IOException("Chyba ${c.responseCode}")
            parseRelease(c.inputStream.use { it.readBytes().decodeToString() })
                ?.takeIf { it.versionCode > BuildConfig.VERSION_CODE }
        } finally {
            c.disconnect()
        }
    }

    suspend fun download(context: Context, release: Release, progress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "update").apply { mkdirs() }
        val file = File(dir, "CNG_stanice.apk")
        val c = URL(release.apkUrl).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            if (c.responseCode != 200) throw IOException("Chyba ${c.responseCode}")
            val total = c.contentLengthLong
            var done = 0L
            c.inputStream.use { input ->
                file.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) progress(done.toFloat() / total)
                    }
                }
            }
            if (total > 0 && done != total) throw IOException("Stahování se přerušilo")
        } finally {
            c.disconnect()
        }
        file
    }

    /** Opens the installer. Returns false when the user first has to allow installs from this app. */
    fun install(context: Context, file: File): Boolean {
        if (!context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return false
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        return true
    }
}
