package tv.bambi.app

/** The home screen's menus. [firstNumber] keeps each menu's channel numbers together (3xx = kids). */
enum class Section(private val hebrew: String, private val english: String, val firstNumber: Int) {
    LIVE("שידורים חיים", "Live TV", 100),
    SERIES("סדרות", "Series", 200),
    KIDS("ילדים", "Kids", 300),
    SPORTS("ספורט", "Sports", 400),
    MOVIES("סרטים", "Movies", 500),
    OTHER("אחרים", "More", 600);

    val title get() = tr(hebrew, english)

    companion object {
        /** iptv-org leaves some Israeli channels without a category, or with a vague one. */
        private val known = mapOf(
            "KanEducational.il" to KIDS, "Baby.il" to KIDS, "Pele.il" to KIDS,
            "One.il" to SPORTS, "One2.il" to SPORTS, "OneEdge.il" to SPORTS, "OneDoco.il" to SPORTS,
            "DailyDramaChannel.il" to SERIES, "EretzNehederet.il" to SERIES, "VivaIstanbul.il" to SERIES,
            "FreeTVDrama.il" to SERIES, "FreeTVComedy.il" to SERIES, "FreeTVComedy2.il" to SERIES,
            "ComedyChannel.il" to SERIES, "RealityChannel.il" to SERIES, "Vamos.il" to SERIES,
        )

        fun of(c: Channel): Section = when {
            c.baseId in Hebrew.live -> LIVE
            c.baseId in known -> known.getValue(c.baseId)
            "Sports" in c.groups -> SPORTS
            "Kids" in c.groups || "Animation" in c.groups -> KIDS
            "Movies" in c.groups -> MOVIES
            "Series" in c.groups -> SERIES
            else -> OTHER
        }
    }
}
