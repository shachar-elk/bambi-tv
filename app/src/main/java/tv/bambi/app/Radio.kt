package tv.bambi.app

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException

data class Station(val id: String, val name: String, val url: String, val logo: String = "", val tags: List<String> = emptyList(), val hls: Boolean = false, val country: String = "") {
    /** For the views that show channels. */
    val asChannel get() = Channel(id, name, url, logo)

    fun toJson(): JSONArray = JSONArray(listOf(id, name, url, logo, tags.joinToString(","), if (hls) "1" else "", country))

    companion object {
        fun fromJson(a: JSONArray, country: String = a.optString(6)) =
            Station(a.getString(0), a.getString(1), a.getString(2), a.optString(3), a.optString(4).split(',').filter { it.isNotEmpty() }, a.optString(5) == "1", country)
    }
}

/** The usual words for what a station plays; others stay as the station wrote them. */
object Genres {
    private val words = mapOf(
        "pop" to ("פופ" to "بوب"), "news" to ("חדשות" to "أخبار"), "talk" to ("דיבורים" to "حوارات"), "dance" to ("דאנס" to "دانس"), "rock" to ("רוק" to "روك"),
        "classical" to ("קלאסית" to "كلاسيكية"), "hits" to ("להיטים" to "أغانٍ رائجة"), "top 40" to ("להיטים" to "أغانٍ رائجة"), "oldies" to ("נוסטלגיה" to "أغانٍ قديمة"), "classic hits" to ("נוסטלגיה" to "أغانٍ قديمة"),
        "nostalgia" to ("נוסטלגיה" to "أغانٍ قديمة"), "jazz" to ("ג׳אז" to "جاز"), "folk" to ("פולק" to "فولكلور"), "electronic" to ("אלקטרונית" to "إلكترونية"), "classic rock" to ("רוק קלאסי" to "روك كلاسيكي"),
        "christian" to ("נוצרי" to "مسيحي"), "islamic" to ("אסלאם" to "إسلامي"), "islam" to ("אסלאם" to "إسلامي"), "quran" to ("קוראן" to "قرآن"), "religious" to ("דת" to "ديني"), "jewish" to ("יהדות" to "يهودي"),
        "arabic" to ("ערבית" to "عربي"), "arabic music" to ("מוזיקה ערבית" to "موسيقى عربية"), "public radio" to ("רדיו ציבורי" to "إذاعة عامة"), "local news" to ("חדשות מקומיות" to "أخبار محلية"), "local radio" to ("רדיו מקומי" to "إذاعة محلية"),
        "hip hop" to ("היפ הופ" to "هيب هوب"), "alternative" to ("אלטרנטיבי" to "بديل"), "alternative rock" to ("רוק אלטרנטיבי" to "روك بديل"), "chillout" to ("רגוע" to "هادئة"), "relax" to ("רגוע" to "هادئة"), "easy listening" to ("רגוע" to "هادئة"),
        "ambient" to ("אווירה" to "أجواء"), "sports" to ("ספורט" to "رياضة"), "culture" to ("תרבות" to "ثقافة"), "information" to ("מידע" to "معلومات"), "entertainment" to ("בידור" to "ترفيه"), "christmas" to ("חג המולד" to "عيد الميلاد"), "christmas music" to ("חג המולד" to "عيد الميلاد"),
        "country" to ("קאנטרי" to "كانتري"), "latin" to ("לטינית" to "لاتينية"), "house" to ("האוס" to "هاوس"), "variety" to ("מגוון" to "منوعات"), "kids" to ("ילדים" to "أطفال"), "love songs" to ("שירי אהבה" to "أغاني حب"), "romantic" to ("רומנטי" to "رومانسية"),
        "world music" to ("מוזיקת עולם" to "موسيقى العالم"), "blues" to ("בלוז" to "بلوز"), "reggae" to ("רגאיי" to "ريغي"), "education" to ("חינוך" to "تعليم"),
    )

    fun name(tag: String) = Regex("(19|20)([0-9]0)s").matchEntire(tag)?.let { m -> tr("שנות ה־${if (m.groupValues[1] == "20") m.value.dropLast(1) else m.groupValues[2]}", tag, "سنوات ${m.value.dropLast(1)}") }
        ?: words[tag]?.let { (he, ar) -> tr(he, tag, ar) } ?: tag

    fun line(tags: List<String>) = tags.map(::name).distinct()
}

/** Radio stations of the whole world: one file, which the public bambi-files repository rebuilds every day from Radio Browser. */
object Radio {
    private const val URL = "https://github.com/shachar-elk/bambi-files/releases/download/guide/radio.json.gz"
    private const val FRESH_MS = 24 * 60 * 60 * 1000L

    @Volatile private var stations: Map<String, List<Station>> = emptyMap()
    private var loadedAt = 0L
    private val lock = Mutex()

    /** Tests replace this. */
    internal var fetch: () -> String = { Repo.downloadGzip(URL) }

    /** By country, the most popular stations first. Throws [IOException] when offline with no saved copy. */
    suspend fun load(ctx: Context): Map<String, List<Station>> = withContext(Dispatchers.IO) {
        lock.withLock {
            val now = System.currentTimeMillis()
            if (stations.isNotEmpty() && now - loadedAt in 0..FRESH_MS) return@withLock stations
            val file = File(ctx.filesDir, "radio.json")
            val saved = { if (file.exists()) read(file.readText()) else null }
            val fresh = if (now - file.lastModified() in 0..FRESH_MS) saved() else null
            stations = fresh ?: try {
                val text = fetch()
                (read(text) ?: throw IOException("bad file")).also { file.writeText(text) }
            } catch (e: IOException) {
                stations.ifEmpty { null } ?: saved() ?: throw e
            }
            loadedAt = now
            stations
        }
    }

    /** Null when the file is damaged or empty. */
    internal fun read(json: String): Map<String, List<Station>>? = try {
        val o = JSONObject(json).getJSONObject("countries")
        o.keys().asSequence().associateWith { c -> o.getJSONArray(c).let { a -> (0 until a.length()).map { Station.fromJson(a.getJSONArray(it), c) } } }.ifEmpty { null }
    } catch (e: JSONException) {
        null
    }

    fun find(query: String, all: Map<String, List<Station>>): List<Station> {
        val q = Search.fold(query)
        return if (q.isEmpty()) emptyList() else all.values.flatten().filter { q in Search.fold(it.name) }
            .distinctBy { it.id }.sortedBy { !Search.fold(it.name).startsWith(q) }.take(200)
    }

    internal fun forget() { stations = emptyMap(); loadedAt = 0 }
}
