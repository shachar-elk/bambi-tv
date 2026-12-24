package tv.bambi.app

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap

/** Times are in milliseconds since the epoch. */
data class Programme(val start: Long, val end: Long, val title: String, val text: String) {
    fun isOn(now: Long) = now in start until end
    fun progress(now: Long) = ((now - start) * 100 / (end - start)).toInt().coerceIn(0, 100)

    companion object {
        fun clock(t: Long): String = SimpleDateFormat("H:mm", Locale.ROOT).format(t)
    }
}

/**
 * Programme guide. The TV asks the broadcasters' own schedule pages, one channel at a time and once a day:
 * they answer viewers in Israel but refuse foreign servers, so the guide cannot be collected centrally.
 */
object Guide {
    private val zone = TimeZone.getTimeZone("Asia/Jerusalem")
    private const val RETRY_MS = 15 * 60 * 1000L

    private val yes = mapOf(
        "Kan11.il" to "CH30", "Keshet12.il" to "CH34", "Channel13.il" to "CH36", "Now14.il" to "PT92",
        "Makan33.il" to "CH32", "KanEducational.il" to "CH57", "KnessetChannel.il" to "TV89", "Channel24.il" to "TV67",
        "Channel9.il" to "TV50", "EconomyChannel.il" to "CN32", "i24NEWSHebrew.il" to "CN28", "i24NEWSArabic.il" to "CN14",
        "i24NEWSEnglishWorld.il" to "CN13", "5Sport.il" to "PT26", "5Plus.il" to "CH54", "5Live.il" to "PT62",
        "5Gold.il" to "MU03", "5Stars.il" to "CH56", "5Sport4K.il" to "CH55", "One.il" to "TR01", "One2.il" to "CH58",
        "OneDoco.il" to "CHN2", "OneEdge.il" to "CHN3", "ArutzHaYeladim.il" to "TVR6", "ArutzHaKochavim.il" to "CH19",
        "Junior.il" to "TA05", "Baby.il" to "TA02", "Yalduti.il" to "CN08", "YaldutiSongs.il" to "CN09", "Yoyo.il" to "CN24",
        "RealityChannel.il" to "CH72", "VacationChannel.il" to "CH97", "VivaIstanbul.il" to "PT60",
        "VivaTelenovelas.il" to "TV20", "MusicIL.il" to "CH79", "HalaTV.il" to "PT63", "Hidabroot.il" to "PT30",
    )
    private val freetv = mapOf(
        "Channel13.il" to "3328044", "Keshet12.il" to "3340020", "KnessetChannel.il" to "3362990",
        "Kan11.il" to "3370462", "KanEducational.il" to "3370497", "Now14.il" to "3457869",
    )

    private class Day(val date: String, val programmes: List<Programme>)

    private val memory = ConcurrentHashMap<String, Day>()
    private val failedAt = ConcurrentHashMap<String, Long>()

    /** Why the last request failed, shown to the viewer so that problems can be reported. */
    @Volatile var lastError = ""
        private set

    /** Tests replace this. */
    internal var fetch: (String) -> String = { Repo.download(it, PlayerActivity.USER_AGENT) }

    fun covers(c: Channel) = c.baseId in yes || c.baseId in freetv

    /** What is already known, without waiting. */
    fun known(c: Channel): List<Programme> = memory[c.baseId]?.programmes.orEmpty()

    fun now(c: Channel, t: Long = System.currentTimeMillis()) = known(c).firstOrNull { it.isOn(t) }

    fun next(c: Channel, t: Long = System.currentTimeMillis()) = known(c).firstOrNull { it.start > t }

    /** Today's and tomorrow's programmes; empty when there is no guide. */
    suspend fun load(ctx: Context, c: Channel): List<Programme> = withContext(Dispatchers.IO) {
        val id = c.baseId
        if (!covers(c)) return@withContext emptyList()
        val today = day(0)
        memory[id]?.takeIf { it.date == today }?.let { return@withContext it.programmes }
        val file = File(ctx.filesDir, "guide_$id.json")
        read(file)?.takeIf { it.date == today }?.let { memory[id] = it; return@withContext it.programmes }
        if (System.currentTimeMillis() - (failedAt[id] ?: 0) < RETRY_MS) return@withContext known(c)

        val fresh = download(id)
        if (fresh.isEmpty()) {
            failedAt[id] = System.currentTimeMillis()
            // Yesterday's copy already held today's schedule
            (memory[id] ?: read(file))?.let { memory[id] = it }
        } else {
            failedAt.remove(id)
            memory[id] = Day(today, fresh).also { write(file, it) }
        }
        known(c)
    }

    private fun download(id: String): List<Programme> {
        // Shortly after midnight the programme on air still belongs to yesterday's page
        val days = if (Calendar.getInstance(zone).get(Calendar.HOUR_OF_DAY) < 4) -1..1 else 0..1
        yes[id]?.let { site ->
            val rows = days.flatMap { d ->
                attempt("yes") {
                    parseYes(fetch("https://svc.yes.co.il/api/content/broadcast-schedule/channels/$site?date=${day(d, "yyyy-M-d")}&ignorePastItems=false"))
                }
            }
            if (rows.isNotEmpty()) return tidy(rows)
        }
        freetv[id]?.let { site ->
            fun edge(d: Int) = URLEncoder.encode(day(d, "yyyy-MM-dd'T'00:00Z"), "UTF-8")
            val rows = attempt("FreeTV") {
                parseFreeTv(fetch("https://web.freetv.tv/api/products/lives/programmes?liveId[]=$site&since=${edge(days.first)}&till=${edge(2)}&lang=HEB&platform=BROWSER"))
            }
            return tidy(rows)
        }
        return emptyList()
    }

    private fun attempt(source: String, get: () -> List<Programme>): List<Programme> = try {
        get()
    } catch (e: IOException) {
        lastError = "$source: ${e.message}"; emptyList()
    } catch (e: JSONException) {
        lastError = "$source: תשובה לא מובנת"; emptyList()
    }

    internal fun parseYes(json: String) = JSONObject(json).optJSONArray("items").rows("starts", "ends")
    internal fun parseFreeTv(json: String) = JSONArray(json).rows("since", "till")

    private fun JSONArray?.rows(start: String, end: String): List<Programme> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { i ->
            val o = getJSONObject(i)
            val title = o.text("title")
            val s = time(o.text(start)); val e = time(o.text(end))
            if (title.isEmpty() || s == null || e == null || e <= s) null
            else Programme(s, e, title, o.text("description").ifEmpty { o.text("lead") })
        }
    }

    private fun JSONObject.text(key: String) =
        if (isNull(key)) "" else optString(key).replace(Regex("\\s+"), " ").trim()

    private val iso = Regex("""(\d{4}-\d\d-\d\dT\d\d:\d\d)(:\d\d)?(\.\d+)?(Z|[+-]\d\d:?\d\d)?""")

    internal fun time(s: String): Long? {
        val m = iso.matchEntire(s) ?: return null
        val (minute, second, _, offset) = m.destructured
        val f = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.ROOT)
        val z = if (offset.isEmpty() || offset == "Z") "+0000" else offset.replace(":", "")
        return f.parse(minute + second.ifEmpty { ":00" } + z)?.time
    }

    /** In order, without repeats or overlaps. */
    internal fun tidy(rows: List<Programme>): List<Programme> {
        val out = ArrayList<Programme>()
        for (p in rows.sortedBy { it.start }) {
            val last = out.lastOrNull()
            if (last != null && p.start < last.end) {
                if (p.start == last.start) continue
                out[out.lastIndex] = last.copy(end = p.start)
            }
            out += p
        }
        return out
    }

    private fun day(offset: Int, pattern: String = "yyyy-MM-dd"): String {
        val c = Calendar.getInstance(zone).apply { add(Calendar.DAY_OF_MONTH, offset) }
        return SimpleDateFormat(pattern, Locale.ROOT).apply { timeZone = zone }.format(c.time)
    }

    private fun read(f: File): Day? = try {
        val o = JSONObject(f.readText())
        val a = o.getJSONArray("p")
        Day(o.getString("date"), (0 until a.length()).map {
            val p = a.getJSONArray(it)
            Programme(p.getLong(0), p.getLong(1), p.getString(2), p.getString(3))
        })
    } catch (e: IOException) { null } catch (e: JSONException) { null }

    private fun write(f: File, d: Day) = f.writeText(
        JSONObject().put("date", d.date)
            .put("p", JSONArray(d.programmes.map { JSONArray(listOf(it.start, it.end, it.title, it.text)) })).toString()
    )

    internal fun forget() { memory.clear(); failedAt.clear(); lastError = "" }
}
