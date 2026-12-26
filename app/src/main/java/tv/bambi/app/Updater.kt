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
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Offers new versions. The files are public but locked; the site gives the key only to TVs whose access is on.
 * Android itself checks that the signature matches.
 */
object Updater {
    /** Tests replace this. */
    internal var base = "https://raw.githubusercontent.com/shachar-elk/bambi-files/main/app"

    class Update(val code: Int, val name: String, val notes: String, val sha256: String)

    /** The newer version, or null when this one is current. */
    suspend fun check(): Update? = withContext(Dispatchers.IO) {
        parse(Repo.download("$base/version.json")).takeIf { it.code > BuildConfig.VERSION_CODE }
    }

    internal fun parse(json: String): Update = try {
        val o = JSONObject(json)
        Update(o.getInt("versionCode"), o.getString("versionName"), o.optString("notes").let { he -> o.optString("notesEn").ifEmpty { he }.let { en -> tr(he, en, o.optString("notesAr").ifEmpty { en }) } }, o.getString("sha256"))
    } catch (e: JSONException) {
        throw IOException(e)
    }

    suspend fun download(ctx: Context, u: Update, progress: (Int) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "update").apply { deleteRecursively(); mkdirs() }
        val file = File(dir, "BAMBI.TV-${u.code}.apk")
        val key = Access.filesKey(ctx)
        val c = URL("$base/BAMBI.TV.bin").openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        try {
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            val total = c.contentLength - 16 // without the start that unlock() takes off
            val hash = MessageDigest.getInstance("SHA-256")
            file.outputStream().use { out ->
                c.inputStream.use { input ->
                    val cipher = unlock(input, key)
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    var shown = -1
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        cipher.update(buffer, 0, n)?.let { out.write(it); hash.update(it) }
                        done += n
                        val percent = if (total > 0) (done * 100 / total).toInt() else shown
                        // The screen is told only of what it will show; more would slow the download down
                        if (percent != shown) { shown = percent; withContext(Dispatchers.Main) { progress(percent) } }
                    }
                    cipher.doFinal()?.let { out.write(it); hash.update(it) }
                }
            }
            val actual = hash.digest().joinToString("") { "%02x".format(it) }
            if (actual != u.sha256) throw IOException("checksum")
            file
        } finally {
            c.disconnect()
        }
    }

    /** The first 16 bytes are random and start the AES counter; tools/release.py is the other side of this. */
    internal fun unlock(from: InputStream, key: ByteArray): Cipher {
        val start = ByteArray(16)
        DataInputStream(from).readFully(start)
        val cipher = Cipher.getInstance("AES/CTR/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(start))
        return cipher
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
