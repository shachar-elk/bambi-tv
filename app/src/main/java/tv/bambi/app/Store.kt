package tv.bambi.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONException

/** The user's own channel list and settings. */
class Store(private val ctx: Context) {
    private val prefs = ctx.getSharedPreferences("bambi", Context.MODE_PRIVATE)

    var channels: List<Channel>
        get() {
            val saved = prefs.getString("channels", null) ?: return defaults().also { channels = it }
            return try {
                val a = JSONArray(saved)
                (0 until a.length()).map { Channel.fromJson(a.getJSONObject(it)) }
            } catch (e: JSONException) {
                defaults()
            }
        }
        set(value) = prefs.edit().putString("channels", JSONArray(value.map { it.toJson() }).toString()).apply()

    var lastId: String?
        get() = prefs.getString("last", null)
        set(v) = prefs.edit().putString("last", v).apply()

    /** The channel watched before the last one. */
    var previousId: String?
        get() = prefs.getString("previous", null)
        set(v) = prefs.edit().putString("previous", v).apply()

    var updateCheckedAt: Long
        get() = prefs.getLong("updateCheckedAt", 0)
        set(v) = prefs.edit().putLong("updateCheckedAt", v).apply()

    var startOnLast: Boolean
        get() = prefs.getBoolean("startOnLast", false)
        set(v) = prefs.edit().putBoolean("startOnLast", v).apply()

    var startOnFavourites: Boolean
        get() = prefs.getBoolean("startOnFavourites", false)
        set(v) = prefs.edit().putBoolean("startOnFavourites", v).apply()

    private var favouriteIds: List<String>
        get() = JSONArray(prefs.getString("favourites", "[]")).let { a -> (0 until a.length()).map(a::getString) }
        set(value) = prefs.edit().putString("favourites", JSONArray(value).toString()).apply()

    /** In their own order; the channels also stay in their usual menus. */
    val favourites: List<Channel>
        get() = channels.associateBy { it.id }.let { all -> favouriteIds.mapNotNull(all::get) }

    fun isFavourite(id: String) = id in favouriteIds

    /** Returns whether the channel is a favourite now. */
    fun toggleFavourite(id: String): Boolean {
        val on = !isFavourite(id)
        favouriteIds = if (on) favouriteIds + id else favouriteIds - id
        return on
    }

    fun moveFavourite(id: String, to: Int) {
        val list = favourites.map { it.id }.filter { it != id }.toMutableList()
        list.add(to.coerceIn(0, list.size), id)
        favouriteIds = list
    }

    /** The highest picture the viewer wants, in lines; 0 = whatever the connection allows. */
    var maxHeight: Int
        get() = prefs.getInt("maxHeight", 0)
        set(v) = prefs.edit().putInt("maxHeight", v).apply()

    /** How the picture fills the screen, for each channel separately; 0 = all of it, with bars if needed. */
    fun pictureSize(c: Channel) = prefs.getInt("size:${c.baseId}", 0)
    fun setPictureSize(c: Channel, mode: Int) = prefs.edit().putInt("size:${c.baseId}", mode).apply()

    /** Hours without a key press before asking whether anyone is still watching; 0 = never. */
    var askAfterHours: Int
        get() = prefs.getInt("askAfterHours", 4)
        set(v) = prefs.edit().putInt("askAfterHours", v).apply()

    fun contains(id: String) = channels.any { it.id == id }

    fun add(c: Channel) {
        val list = channels
        if (list.none { it.id == c.id }) channels = list + placed(list, c, Section.of(c))
    }

    fun remove(id: String) {
        channels = channels.filter { it.id != id }
        favouriteIds = favouriteIds - id
    }

    /** Moves a channel among the channels of its own menu. */
    fun move(id: String, to: Int) {
        val all = channels
        val c = all.firstOrNull { it.id == id } ?: return
        val (same, rest) = all.partition { it.menu == c.menu }
        val menu = same.filter { it.id != id }.toMutableList()
        menu.add(to.coerceIn(0, menu.size), c)
        channels = rest + menu
    }

    fun moveToSection(id: String, section: Section) {
        val c = channels.firstOrNull { it.id == id } ?: return
        val rest = channels.filter { it.id != id }
        channels = rest + placed(rest, c, section)
    }

    fun reset() {
        channels = defaults()
        favouriteIds = favourites.map { it.id }
    }

    /** Stream addresses change often: take the current ones, keep the user's order and numbers. */
    fun refresh(latest: List<Channel>) {
        val byId = latest.associateBy { it.id }
        channels = channels.map { old -> byId[old.id]?.copy(number = old.number, section = old.section, addedFrom = old.addedFrom) ?: old }
    }

    /** Every Israeli channel, sorted into the menus. */
    private fun defaults(): List<Channel> = Repo.bundledIsrael(ctx)
        .filter { it.country == "il" }
        .sortedBy { c -> Hebrew.live.indexOf(c.baseId).let { if (it < 0) Int.MAX_VALUE else it } }
        .fold(emptyList()) { acc, c -> acc + placed(acc, c, Section.of(c)) }

    private fun placed(list: List<Channel>, c: Channel, section: Section): Channel {
        val used = list.map { it.number }.toSet()
        val number = Hebrew.familiarNumbers[c.baseId]?.takeIf { it !in used }
            ?: generateSequence(section.firstNumber) { it + 1 }.first { it !in used }
        return c.copy(number = number, section = section)
    }
}
