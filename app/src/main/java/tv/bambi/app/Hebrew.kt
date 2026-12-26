package tv.bambi.app

import java.util.Locale

object Hebrew {
    val locale: Locale = Locale.forLanguageTag("he-IL")

    val channelNames = mapOf(
        "Kan11.il" to "כאן 11", "Keshet12.il" to "קשת 12", "Channel13.il" to "רשת 13", "Now14.il" to "עכשיו 14",
        "Channel16.il" to "ערוץ 16", "Channel24.il" to "ערוץ 24", "Channel9.il" to "ערוץ 9 (רוסית)",
        "KnessetChannel.il" to "ערוץ הכנסת", "KanEducational.il" to "כאן חינוכית", "Makan33.il" to "מכאן 33",
        "EconomyChannel.il" to "ערוץ הכלכלה", "i24NEWSHebrew.il" to "i24 עברית",
        "i24NEWSArabic.il" to "i24 ערבית", "i24NEWSFrench.il" to "i24 צרפתית",
        "i24NEWSEnglishWorld.il" to "i24 אנגלית", "TheIsraeliNetwork.il" to "הערוץ הישראלי",
        "5Sport.il" to "ספורט 5", "5Plus.il" to "ספורט \u200E5+\u200E", "5Live.il" to "ספורט 5 לייב", "5Gold.il" to "ספורט 5 גולד",
        "5Max.il" to "ספורט 5 מקס", "5Stars.il" to "ספורט 5 סטארס", "5Sport4K.il" to "ספורט 5 4K",
        "One.il" to "ONE", "One2.il" to "ONE 2", "OneDoco.il" to "ONE דוקו", "OneEdge.il" to "ONE אדג'",
        "ArutzHaYeladim.il" to "ערוץ הילדים", "ArutzHaKochavim.il" to "ערוץ הכוכבים", "ArutzHaTeva.il" to "ערוץ הטבע",
        "Junior.il" to "ג'וניור", "Logi.il" to "לוגי", "Yalduti.il" to "ילדותי", "YaldutiSongs.il" to "ילדותי שירים",
        "Yoyo.il" to "יויו", "Pele.il" to "הופ! פלא", "Baby.il" to "בייבי", "APlusKids.il" to "\u200EA+\u200E ילדים", "FOMO.il" to "פומו",
        "Beautyz.il" to "ביוטיז", "ComedyChannel.il" to "ערוץ הקומדיה", "DailyDramaChannel.il" to "דיילי דרמה",
        "EretzNehederet.il" to "ארץ נהדרת", "SavriMaranan.il" to "סברי מרנן", "Foody.il" to "פודי",
        "RealityChannel.il" to "ערוץ הריאליטי", "VacationChannel.il" to "ערוץ החופש", "Vamos.il" to "ואמוס",
        "VivaIstanbul.il" to "ויוה איסטנבול", "VivaTelenovelas.il" to "ויוה טלנובלות",
        "KaraokeChannel.il" to "ערוץ הקריוקי", "MusicIL.il" to "מיוזיק IL", "PatefonaTV.il" to "פטיפונה TV",
        "HalaTV.il" to "הלא TV", "Hidabroot.il" to "הידברות", "ShelanuTV.il" to "שלנו TV",
        "KabbalahforthePeopleIsrael.il" to "קבלה לעם", "AngelTV.in" to "Angel TV עברית",
        "FreeTVComedy.il" to "FreeTV קומדיה", "FreeTVComedy2.il" to "FreeTV קומדיה 2", "FreeTVDoco.il" to "FreeTV דוקו",
        "FreeTVDrama.il" to "FreeTV דרמה", "FreeTVFood.il" to "FreeTV אוכל", "FreeTVLifestyle.il" to "FreeTV לייף סטייל",
        "FreeTVMusic.il" to "FreeTV מוזיקה", "FreeTVSeriesGlobal.il" to "FreeTV סדרות מהעולם",
        "FreeTVMovies10Stars.il" to "FreeTV סרטים 10 כוכבים", "FreeTVMoviesAction.il" to "FreeTV סרטי פעולה",
        "FreeTVMoviesComedy.il" to "FreeTV סרטי קומדיה", "FreeTVMoviesDrama.il" to "FreeTV סרטי דרמה",
        "FreeTVMoviesFamily.il" to "FreeTV סרטים למשפחה", "FreeTVMoviesFeelGood.il" to "FreeTV סרטים לנשמה",
        "FreeTVMoviesHorror.il" to "FreeTV סרטי אימה", "FreeTVMoviesIsraeli.il" to "FreeTV סרטים ישראליים",
        "FreeTVMoviesRomantic.il" to "FreeTV סרטים רומנטיים", "FreeTVMoviesThriller.il" to "FreeTV סרטי מתח",
    )

    private val categories = mapOf(
        "Animation" to "אנימציה", "Auto" to "רכב", "Business" to "עסקים", "Classic" to "קלאסי", "Comedy" to "קומדיה",
        "Cooking" to "בישול", "Culture" to "תרבות", "Documentary" to "דוקומנטרי", "Education" to "חינוך",
        "Entertainment" to "בידור", "Family" to "משפחה", "General" to "כללי", "Interactive" to "אינטראקטיבי",
        "Kids" to "ילדים", "Legislative" to "פרלמנט", "Lifestyle" to "לייף סטייל", "Movies" to "סרטים",
        "Music" to "מוזיקה", "News" to "חדשות", "Outdoor" to "טבע וטיולים", "Public" to "ציבורי", "Relax" to "רוגע",
        "Religious" to "דת", "Science" to "מדע", "Series" to "סדרות", "Shop" to "קניות", "Sports" to "ספורט",
        "Travel" to "תיירות", "Weather" to "מזג אוויר",
    )

    private val arabicCategories = mapOf(
        "Animation" to "رسوم متحركة", "Auto" to "سيارات", "Business" to "أعمال", "Classic" to "كلاسيك", "Comedy" to "كوميديا",
        "Cooking" to "طبخ", "Culture" to "ثقافة", "Documentary" to "وثائقي", "Education" to "تعليم", "Entertainment" to "ترفيه",
        "Family" to "عائلة", "General" to "عام", "Interactive" to "تفاعلي", "Kids" to "أطفال", "Legislative" to "برلمان",
        "Lifestyle" to "أسلوب حياة", "Movies" to "أفلام", "Music" to "موسيقى", "News" to "أخبار", "Outdoor" to "طبيعة ورحلات",
        "Public" to "عمومي", "Relax" to "استرخاء", "Religious" to "دين", "Science" to "علوم", "Series" to "مسلسلات",
        "Shop" to "تسوق", "Sports" to "رياضة", "Travel" to "سفر", "Weather" to "طقس",
    )

    fun category(c: String) = when { Lang.english -> c; Lang.arabic -> arabicCategories[c] ?: c; else -> categories[c] ?: c }

    fun country(code: String, fallback: String): String {
        if (Lang.english) return fallback
        if (code == "uk") return tr("בריטניה", fallback, "بريطانيا")
        val name = Locale("", code.uppercase(Locale.ROOT)).getDisplayCountry(Lang.locale)
        return if (name.any { it in 'א'..'ת' || it in 'ء'..'ي' }) name else fallback
    }

    /** Numbers Israelis already know by heart. */
    val familiarNumbers = mapOf(
        "Channel9.il" to 9, "EconomyChannel.il" to 10, "Kan11.il" to 11, "Keshet12.il" to 12, "Channel13.il" to 13,
        "Now14.il" to 14, "i24NEWSHebrew.il" to 15, "Channel16.il" to 16, "KanEducational.il" to 23,
        "Channel24.il" to 24, "Makan33.il" to 33, "KnessetChannel.il" to 99,
    )

    /** Shown as live broadcasts on the home screen, in this order. */
    val live = listOf(
        "Kan11.il", "Keshet12.il", "Channel13.il", "Now14.il", "i24NEWSHebrew.il",
        "Channel16.il", "Channel24.il", "Makan33.il", "KnessetChannel.il", "Channel9.il",
    )
}
