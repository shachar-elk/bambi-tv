package tv.bambi.app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Offers new versions published in the project's repository. Android itself checks that the signature matches. */
object Updater {
    private const val BASE = "https://raw.githubusercontent.com/shachar-elk/bambi-tv/main/release"

    class Update(val code: Int, val name: String, val notes: String, val sha256: String)

    /** The newer version, or null when this one is current. */
    suspend fun check(): Update? = withContext(Dispatchers.IO) {
        parse(Repo.download("$BASE/version.json")).takeIf { it.code > BuildConfig.VERSION_CODE }
    }

    internal fun parse(json: String): Update = try {
        val o = JSONObject(json)
        Update(o.getInt("versionCode"), o.getString("versionName"), o.optString("notes"), o.getString("sha256"))
    } catch (e: JSONException) {
        throw IOException(e)
    }

    suspend fun download(ctx: Context, u: Update, progress: (Int) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "update").apply { deleteRecursively(); mkdirs() }
        val file = File(dir, "BAMBI.TV-${u.code}.apk")
        val c = URL("$BASE/BAMBI.TV.apk").openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        try {
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            val total = c.contentLength
            val hash = MessageDigest.getInstance("SHA-256")
            file.outputStream().use { out ->
                c.inputStream.use { input ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        hash.update(buffer, 0, n)
                        done += n
                        if (total > 0) { val percent = (done * 100 / total).toInt(); withContext(Dispatchers.Main) { progress(percent) } }
                    }
                }
            }
            val actual = hash.digest().joinToString("") { "%02x".format(it) }
            if (actual != u.sha256) throw IOException("checksum")
            file
        } finally {
            c.disconnect()
        }
    }

    /** Opens Android's installer. False when this TV has none. */
    fun install(ctx: Context, apk: File): Boolean {
        val uri = if (Build.VERSION.SDK_INT >= 24) FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", apk)
        else { apk.setReadable(true, false); apk.parentFile?.setExecutable(true, false); Uri.fromFile(apk) }
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        return try { ctx.startActivity(i); true } catch (e: ActivityNotFoundException) { false }
    }
}
