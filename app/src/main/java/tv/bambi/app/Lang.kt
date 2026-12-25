package tv.bambi.app

import android.content.Context
import android.content.res.Configuration
import androidx.appcompat.app.AppCompatActivity
import java.util.Locale

/** The display language. Hebrew until the viewer chooses otherwise, whatever the TV itself is set to. */
object Lang {
    @Volatile var english = false
        private set
    val locale: Locale get() = if (english) Locale.ENGLISH else Hebrew.locale

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("bambi", Context.MODE_PRIVATE)

    fun load(ctx: Context) { english = prefs(ctx).getBoolean("english", false); Repo.forgetNames() }

    fun choose(ctx: Context, english: Boolean) {
        prefs(ctx).edit().putBoolean("english", english).apply()
        load(ctx)
    }
}

/** What the screen says, in the chosen language. Texts that are in layouts are in strings.xml. */
fun tr(hebrew: String, english: String) = if (Lang.english) english else hebrew

/** For a title inside a longer line: keeps the line in English order around a Hebrew title. */
val String.inLine get() = if (Lang.english) "\u200E$this\u200E" else this

/** Every screen shows the chosen language and direction, and redraws itself when that was changed elsewhere. */
abstract class Screen : AppCompatActivity() {
    private val shownInEnglish = Lang.english

    override fun attachBaseContext(base: Context) =
        super.attachBaseContext(base.createConfigurationContext(Configuration().apply { setLocale(Lang.locale) }))

    /** Whether this screen is shown over a channel that goes on playing. */
    open val over = false

    override fun onResume() {
        super.onResume()
        if (shownInEnglish != Lang.english) recreate()
    }
}
