package tv.bambi.app

import org.json.JSONArray
import org.json.JSONObject

data class Channel(
    val id: String,
    val name: String,
    val url: String,
    val logo: String = "",
    val groups: List<String> = emptyList(),
    val userAgent: String = "",
    val referrer: String = "",
    val number: Int = 0,
    /** Set once the channel is in the user's list. */
    val section: Section = Section.OTHER,
    /** The country whose list it was added from; some channels appear in the list of a country not their own. */
    val addedFrom: String = "",
) {
    /** "Kan11.il@SD" -> "Kan11.il" */
    val baseId get() = id.substringBefore('@')

    /** iptv-org ids end in the country code: "Kan11.il@SD" -> "il" */
    val country: String
        get() = baseId.substringAfterLast('.', "").takeIf { c -> c.length == 2 && c.all { it in 'a'..'z' } } ?: ""

    /** The country a foreign channel is listed under; null for Israeli channels and when unknown. */
    val abroad: String?
        get() = if (country == "il") null else listOf(addedFrom, country).firstOrNull { it.isNotEmpty() && it != "il" }

    val displayName get() = if (Lang.english) name.removeSuffix(" (Israel)") else Hebrew.channelNames[baseId] ?: name

    /** For the screen: the RTL mark keeps names such as "i24 עברית" in reading order. */
    val label get() = if (displayName.any { it in 'א'..'ת' }) "\u200F$displayName" else displayName

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("url", url).put("logo", logo)
        .put("groups", JSONArray(groups)).put("ua", userAgent).put("ref", referrer).put("num", number)
        .put("section", section.name).put("from", addedFrom)

    companion object {
        fun fromJson(o: JSONObject): Channel {
            val g = o.optJSONArray("groups") ?: JSONArray()
            return Channel(
                o.getString("id"), o.getString("name"), o.getString("url"), o.optString("logo"),
                (0 until g.length()).map { g.getString(it) },
                o.optString("ua"), o.optString("ref"), o.optInt("num"),
                Section.entries.firstOrNull { it.name == o.optString("section") } ?: Section.OTHER,
                o.optString("from"),
            )
        }
    }
}
