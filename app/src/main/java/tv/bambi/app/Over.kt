package tv.bambi.app

import android.content.Intent

// The same screens, over the picture: see-through, so that Android keeps the player below them running.
// They are separate because Android decides by the manifest whether what is below stays on.

class HomeOver : HomeActivity() { override val over = true }
class GuideOver : GuideActivity() { override val over = true }
class SearchOver : SearchActivity() { override val over = true }
class AddOver : AddActivity() { override val over = true }
class CountriesOver : CountriesActivity() { override val over = true }

/** From one of the screens to another. Over the picture there is only one at a time, and "back" leads to the picture. */
fun Screen.go(normal: Class<out Screen>, overPicture: Class<out Screen>, prepare: Intent.() -> Unit = {}) {
    startActivity(Intent(this, if (over) overPicture else normal).apply(prepare))
    if (over) finish()
}

/** Watches a channel; the player that is already open below takes it, if there is one. */
fun Screen.watch(id: String, favourites: Boolean = false) = startActivity(
    Intent(this, PlayerActivity::class.java).putExtra(PlayerActivity.ID, id).putExtra(PlayerActivity.FAVOURITES, favourites)
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
