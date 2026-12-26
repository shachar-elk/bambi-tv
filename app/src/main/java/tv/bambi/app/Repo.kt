package tv.bambi.app

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.Collator
import java.util.zip.GZIPInputStream

/** [zone] is empty for countries that have several times, such as the United States. */
data class Country(val code: String, val name: String, val flag: String, val zone: String = "")

/** Reads iptv-org playlists, keeping a copy on disk so the app still opens when the network is down. */
object Repo {
    private const val BASE = "https://iptv-org.github.io/iptv"
    // Same published files, straight from the repository, for networks where github.io fails
    private const val MIRROR = "https://raw.githubusercontent.com/iptv-org/iptv/gh-pages"
    private const val SOURCES = "https://raw.githubusercontent.com/iptv-org/iptv/master/streams"
    private const val FRESH_MS = 6 * 60 * 60 * 1000L

    private val popular get() = (if (Lang.arabic) listOf("sy", "lb", "eg", "iq", "jo", "ps", "sa", "ae", "ma") else emptyList()) + listOf("il", "us", "uk", "fr", "ru", "ua", "de", "es", "it", "ma", "ro", "tr", "ar", "br", "ge", "in", "sy", "lb", "eg", "iq")

    @Volatile private var worldCache: List<Channel>? = null

    fun countries(ctx: Context): List<Country> {
        val arr = JSONArray(ctx.assets.open("countries.json").bufferedReader().use { it.readText() })
        val all = (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            val code = o.getString("code").lowercase()
            Country(code, Hebrew.country(code, o.getString("name")), o.optString("flag"), o.optString("zone"))
        }
        val collator = Collator.getInstance(Lang.locale)
        val popular = popular
        val (top, rest) = all.partition { it.code in popular }
        return top.sortedBy { popular.indexOf(it.code) } + rest.sortedWith { a, b -> collator.compare(a.name, b.name) }
    }

    @Volatile private var known: Map<String, Country>? = null

    fun forgetNames() { known = null }

    /** What is known about a country, without its channels. */
    fun about(ctx: Context, code: String): Country? = (known ?: countries(ctx).associateBy { it.code }.also { known = it })[code]

    fun countryName(ctx: Context, code: String): String = about(ctx, code)?.name ?: code.uppercase()

    /** What the main screen needs of each country; Israel's list is part of the app. */
    suspend fun forHome(ctx: Context, codes: List<String>): Map<String, List<Channel>> = (codes - "il").associateWith { country(ctx, it) }

    /** An empty list means the country has no channels. Throws [IOException] when offline with no saved copy. */
    suspend fun country(ctx: Context, code: String, force: Boolean = false): List<Channel> = withContext(Dispatchers.IO) {
        try {
            M3u.parse(load(ctx, "countries/$code.m3u", force))
        } catch (e: FileNotFoundException) {
            emptyList()
        } catch (e: IOException) {
            if (code == "il") bundledIsrael(ctx) else throw e
        }
    }

    suspend fun world(ctx: Context): List<Channel> = withContext(Dispatchers.IO) {
        worldCache ?: M3u.parse(load(ctx, "index.m3u", false)).also { worldCache = it }
    }

    /** Other known streams of the same channel, used when the main one fails. */
    suspend fun alternatives(channel: Channel): List<Channel> = withContext(Dispatchers.IO) {
        if (channel.country.isEmpty()) return@withContext emptyList()
        try {
            M3u.parse(download("$SOURCES/${channel.country}.m3u"))
                .filter { it.baseId == channel.baseId && it.url != channel.url }
        } catch (e: IOException) {
            emptyList()
        }
    }

    fun bundledIsrael(ctx: Context) =
        M3u.parse(ctx.assets.open("il.m3u").bufferedReader().use { it.readText() })

    private fun load(ctx: Context, path: String, force: Boolean): String {
        val file = File(ctx.filesDir, path.replace('/', '_'))
        val fresh = file.exists() && System.currentTimeMillis() - file.lastModified() in 0..FRESH_MS
        if (fresh && !force) return file.readText()
        return try {
            val text = try {
                download("$BASE/$path")
            } catch (e: FileNotFoundException) {
                throw e
            } catch (e: IOException) {
                download("$MIRROR/$path")
            }
            val tmp = File(file.path + ".tmp")
            tmp.writeText(text)
            tmp.renameTo(file)
            text
        } catch (e: IOException) {
            if (file.exists()) file.readText() else throw e
        }
    }

    internal fun download(url: String): String = open(url) { it.bufferedReader().readText() }

    internal fun downloadGzip(url: String): String = open(url) { GZIPInputStream(it).bufferedReader().readText() }

    private fun open(url: String, read: (InputStream) -> String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 20_000
        try {
            if (c.responseCode == 404) throw FileNotFoundException(url)
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            return c.inputStream.use(read)
        } finally {
            c.disconnect()
        }
    }
}
