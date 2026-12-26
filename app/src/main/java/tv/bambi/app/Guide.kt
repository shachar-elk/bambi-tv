package tv.bambi.app

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** Times are in milliseconds since the epoch. */
data class Programme(val start: Long, val end: Long, val title: String, val text: String) {
    fun isOn(now: Long) = now in start until end
    fun progress(now: Long) = ((now - start) * 100 / (end - start)).toInt().coerceIn(0, 100)

    companion object {
        fun clock(t: Long): String = SimpleDateFormat("H:mm", Locale.ROOT).format(t)

        /** The time in the channel's own country, with its flag; null where it is the same as here, or not known. */
        fun clockThere(ctx: Context, country: String, t: Long): String? {
            val there = zoneThere(ctx, country, t) ?: return null
            return Repo.about(ctx, country)!!.flag + "\u00A0" + SimpleDateFormat("H:mm", Locale.ROOT).apply { timeZone = there }.format(t)
        }

        fun zoneThere(ctx: Context, country: String, t: Long = System.currentTimeMillis()): TimeZone? {
            val id = Repo.about(ctx, country)?.zone.orEmpty().ifEmpty { return null }
            // Old TVs do not know that Egypt went back to summer time, and no second clock is better than a wrong one
            if (id == "Africa/Cairo" && TimeZone.getTimeZone(id).getOffset(JULY) != 3 * 3_600_000) return null
            return TimeZone.getTimeZone(id).takeIf { it.getOffset(t) != TimeZone.getDefault().getOffset(t) }
        }

        private const val JULY = 1_783_000_000_000L // 2026
    }
}

/** Programme guide: one small file that the public bambi-files repository rebuilds every three hours. */
object Guide {
    internal const val URL = "https://github.com/shachar-elk/bambi-files/releases/download/guide/guide.json.gz"
    private const val FRESH_MS = 3 * 60 * 60 * 1000L
    private const val RETRY_MS = 2 * 60 * 1000L

    @Volatile private var channels: Map<String, List<Programme>> = emptyMap()
    @Volatile private var loadedAt = 0L
    @Volatile private var failedAt = 0L
    private val lock = Mutex()

    /** Why the last download failed, shown to the viewer so that problems can be reported. */
    @Volatile var lastError = ""
        private set

    /** Tests replace this. */
    internal var fetch: () -> String = { Repo.downloadGzip(URL) }

    fun covers(c: Channel) = c.baseId in channels

    /** What is already known, without waiting. */
    fun known(c: Channel): List<Programme> = channels[c.baseId].orEmpty()

    fun now(c: Channel, t: Long = System.currentTimeMillis()) = known(c).firstOrNull { it.isOn(t) }

    fun next(c: Channel, t: Long = System.currentTimeMillis()) = known(c).firstOrNull { it.start > t }

    /** Brings the guide up to date. Without a connection the last saved copy stays in use. */
    suspend fun load(ctx: Context) = withContext(Dispatchers.IO) {
        lock.withLock {
            val now = System.currentTimeMillis()
            if (now - loadedAt in 0..FRESH_MS || now - failedAt in 0..RETRY_MS) return@withLock
            val file = File(ctx.filesDir, "guide.json")
            if (file.exists() && now - file.lastModified() in 0..FRESH_MS && use(file.readText())) {
                loadedAt = file.lastModified()
                return@withLock
            }
            try {
                val text = fetch()
                if (!use(text)) throw IOException(tr("קובץ לא תקין", "bad file", "ملف غير صالح"))
                loadedAt = now
                lastError = ""
                file.writeText(text)
            } catch (e: IOException) {
                failedAt = now
                lastError = e.message ?: e.javaClass.simpleName
                if (channels.isEmpty() && file.exists()) use(file.readText())
            }
        }
    }

    private fun use(json: String): Boolean = try {
        channels = parse(json)
        channels.isNotEmpty()
    } catch (e: JSONException) {
        false
    }

    internal fun parse(json: String): Map<String, List<Programme>> {
        val all = JSONObject(json).getJSONObject("channels")
        return all.keys().asSequence().associateWith { id ->
            val rows = all.getJSONArray(id)
            (0 until rows.length()).map {
                val p = rows.getJSONArray(it)
                Programme(p.getLong(0) * 1000, p.getLong(1) * 1000, p.getString(2), p.getString(3))
            }
        }
    }

    internal fun forget() { channels = emptyMap(); loadedAt = 0; failedAt = 0; lastError = "" }
}
