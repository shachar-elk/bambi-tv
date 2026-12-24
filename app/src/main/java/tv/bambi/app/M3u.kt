package tv.bambi.app

/** Parser for the playlists published by iptv-org. */
object M3u {
    private val attr = Regex("""([A-Za-z-]+)="([^"]*)"""")
    private val quality = Regex("""\s*\(\d{3,4}[pi]\)""")
    private val label = Regex("""\s*\[[^\]]*]""")

    fun parse(text: String): List<Channel> {
        val out = LinkedHashMap<String, Channel>()
        var pending: Channel? = null
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            when {
                line.startsWith("#EXTINF") -> pending = parseInfo(line)
                line.startsWith("#EXTVLCOPT:http-referrer=") ->
                    pending = pending?.copy(referrer = line.substringAfter('='))
                line.startsWith("#EXTVLCOPT:http-user-agent=") ->
                    pending = pending?.copy(userAgent = line.substringAfter('='))
                line.isEmpty() || line.startsWith("#") -> Unit
                else -> {
                    val c = pending
                    pending = null
                    // rtmp/srt entries (a handful) are not playable here
                    if (c != null && (line.startsWith("http://") || line.startsWith("https://"))) {
                        val id = c.id.ifEmpty { line }
                        // Same id twice means an alternative stream: keep both, under distinct keys
                        out.putIfAbsentCompat(if (id in out) "$id|$line" else id, c.copy(id = id, url = line))
                    }
                }
            }
        }
        return out.values.toList()
    }

    // Map.putIfAbsent needs API 24
    private fun <K, V> MutableMap<K, V>.putIfAbsentCompat(k: K, v: V) { if (k !in this) put(k, v) }

    private fun parseInfo(line: String): Channel {
        val attrs = attr.findAll(line).toList()
        val map = attrs.associate { it.groupValues[1] to it.groupValues[2] }
        // The title starts at the first comma after the last attribute (attributes may contain commas)
        val title = line.substring(attrs.lastOrNull()?.range?.last?.plus(1) ?: 0).substringAfter(',')
        return Channel(
            id = map["tvg-id"].orEmpty(),
            name = title.replace(quality, "").replace(label, "").trim(),
            url = "",
            logo = map["tvg-logo"].orEmpty(),
            groups = map["group-title"].orEmpty().split(';').filter { it.isNotEmpty() && it != "Undefined" },
            userAgent = map["http-user-agent"].orEmpty(),
            referrer = map["http-referrer"].orEmpty(),
        )
    }
}
