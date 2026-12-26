package tv.bambi.app

/** The home screen's menus. [firstNumber] keeps each menu's channel numbers together (3xx = kids). */
enum class Section(private val hebrew: String, private val english: String, private val arabic: String, val firstNumber: Int) {
    LIVE("שידורים חיים", "Live TV", "بث مباشر", 100),
    SERIES("סדרות", "Series", "مسلسلات", 200),
    KIDS("ילדים", "Kids", "أطفال", 300),
    SPORTS("ספורט", "Sports", "رياضة", 400),
    MOVIES("סרטים", "Movies", "أفلام", 500),
    OTHER("אחרים", "More", "أخرى", 600);

    val title get() = tr(hebrew, english, arabic)

    companion object {
        /** iptv-org leaves some Israeli channels without a category, or with a vague one. */
        private val known = mapOf(
            "KanEducational.il" to KIDS, "Baby.il" to KIDS, "Pele.il" to KIDS,
            "One.il" to SPORTS, "One2.il" to SPORTS, "OneEdge.il" to SPORTS, "OneDoco.il" to SPORTS,
            "DailyDramaChannel.il" to SERIES, "EretzNehederet.il" to SERIES, "VivaIstanbul.il" to SERIES,
            "FreeTVDrama.il" to SERIES, "FreeTVComedy.il" to SERIES, "FreeTVComedy2.il" to SERIES,
            "ComedyChannel.il" to SERIES, "RealityChannel.il" to SERIES, "Vamos.il" to SERIES,
        )

        private val general = listOf("General", "Family", "Entertainment", "Public", "News")

        /** What the main screen shows of a country: each channel once, the general ones first, and no more than fits. */
        fun ofCountry(code: String, all: List<Channel>): List<Channel> = all.distinctBy { it.baseId }
            .map { c -> c.copy(home = true, addedFrom = code).let { it.copy(section = of(it)) } }
            .sortedBy { c -> if (c.groups.any { it != "News" && it in general }) 0 else if ("News" in c.groups) 1 else 2 }
            .groupBy { it.section }.toSortedMap().flatMap { (s, list) -> list.take(if (s == LIVE) 30 else 20) }

        fun of(c: Channel): Section = when {
            c.baseId in Hebrew.live -> LIVE
            c.baseId in known -> known.getValue(c.baseId)
            c.home && "Kids" !in c.groups && (c.groups.isEmpty() || c.groups.any(general::contains)) -> LIVE
            "Sports" in c.groups -> SPORTS
            "Kids" in c.groups || "Animation" in c.groups -> KIDS
            "Movies" in c.groups -> MOVIES
            "Series" in c.groups -> SERIES
            else -> OTHER
        }
    }
}
