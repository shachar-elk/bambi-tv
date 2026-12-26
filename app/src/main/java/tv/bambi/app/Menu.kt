package tv.bambi.app

import android.content.Context

/** A list of channels that opens from the home screen: a topic, a country, or the favourites. */
data class Menu(val key: String) {
    val section get() = Section.entries.firstOrNull { it.name == key }

    fun title(ctx: Context): String = when {
        this == FAVOURITES -> tr("מועדפים", "Favorites", "المفضلة")
        section != null -> section!!.title
        else -> Repo.countryName(ctx, key.removePrefix(COUNTRY))
    }

    fun channels(store: Store): List<Channel> =
        if (this == FAVOURITES) store.favourites else store.channels.filter { it.menu == this }

    companion object {
        private const val COUNTRY = "country:"
        val FAVOURITES = Menu("FAVOURITES")
        val LIVE = of(Section.LIVE)
        fun of(s: Section) = Menu(s.name)
        fun country(code: String) = Menu(COUNTRY + code)
    }

    val isCountry get() = key.startsWith(COUNTRY)
}

/** Israeli channels are sorted by topic, all others by country, unless the viewer moved one to the live broadcasts. */
val Channel.menu: Menu
    get() = if (section == Section.LIVE) Menu.LIVE else abroad?.let(Menu::country) ?: Menu.of(section)
