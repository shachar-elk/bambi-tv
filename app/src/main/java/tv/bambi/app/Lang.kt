package tv.bambi.app

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.drawable.Drawable
import android.view.View
import android.widget.TextClock
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.core.content.ContextCompat.getColor
import java.util.Locale

/** The display language. Hebrew until the viewer chooses otherwise, whatever the TV itself is set to. */
object Lang {
    const val HEBREW = "he"
    const val ENGLISH = "en"
    const val ARABIC = "ar"
    /** Each by its own name, so that whoever switched by mistake finds the way back. */
    val names = linkedMapOf(HEBREW to "עברית", ARABIC to "العربية", ENGLISH to "English")

    @Volatile var code = HEBREW
        private set
    val english get() = code == ENGLISH
    val arabic get() = code == ARABIC
    val locale: Locale get() = if (code == HEBREW) Hebrew.locale else Locale(code)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("bambi", Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        val p = prefs(ctx)
        code = p.getString("language", null)?.takeIf { it in names } ?: if (p.getBoolean("english", false)) ENGLISH else HEBREW // until 1.9.7
        Repo.forgetNames()
    }

    fun choose(ctx: Context, code: String) {
        prefs(ctx).edit().putString("language", code).apply()
        load(ctx)
    }
}

/** What the screen says, in the chosen language. Texts that are in layouts are in strings.xml. */
fun tr(hebrew: String, english: String, arabic: String) = when (Lang.code) { Lang.ENGLISH -> english; Lang.ARABIC -> arabic; else -> hebrew }

/** Offers the languages, and redraws the screen in the chosen one. */
fun AppCompatActivity.chooseLanguage() = showMenu(this, "שפה · اللغة · Language", Lang.names.map { (code, name) ->
    Item(name + if (code == Lang.code) "  ✓" else "") { if (code != Lang.code) { Lang.choose(this, code); recreate() } }
})

/** For a title inside a longer line: keeps the line in English order around a Hebrew title. */
val String.inLine get() = if (Lang.english) "\u200E$this\u200E" else this

/** Every screen shows the chosen language and direction, and redraws itself when that was changed elsewhere. */
abstract class Screen : AppCompatActivity() {
    private val shownIn = Lang.code

    override fun attachBaseContext(base: Context) =
        super.attachBaseContext(base.createConfigurationContext(Configuration().apply { setLocale(Lang.locale) }))

    /** Whether this screen is shown over a channel that goes on playing. */
    open val over = false

    /**
     * The content paints its own background, all of it whenever something scrolls. On some TVs the window's
     * background was not repainted, and every step of the scrolling stayed on the screen over the one before.
     */
    override fun onContentChanged() {
        super.onContentChanged()
        val content = findViewById<View>(android.R.id.content) ?: return
        content.background = Wipe(getColor(this, if (over) R.color.veil else R.color.night))
        content.viewTreeObserver.addOnScrollChangedListener { content.invalidate() }
    }

    /** Beside the clock at the top: the time where the channels are from, when it is not the time here. */
    fun showClockThere() {
        val clock = findViewById<TextClock>(R.id.clockThere) ?: return
        val (c, zone) = Store(this).homeCountries.firstNotNullOfOrNull { code -> Programme.zoneThere(this, code)?.let { code to it } } ?: run { clock.isVisible = false; return }
        val format = "'${Repo.about(this, c)!!.flag}\u00A0'H:mm"
        clock.format12Hour = format; clock.format24Hour = format
        clock.timeZone = zone.id
        clock.isVisible = true
    }

    override fun onResume() {
        super.onResume()
        if (shownIn != Lang.code) recreate()
    }
}

/**
 * Replaces what was there instead of painting over it; with a see-through colour that makes the difference.
 * A rounded shape, larger than the screen, is painted like any button; a plain fill may take another way in the graphics chip.
 */
class Wipe(val color: Int) : Drawable() {
    private val paint = Paint().apply { color = this@Wipe.color; xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) }

    override fun draw(canvas: Canvas) = bounds.let {
        canvas.drawRoundRect(it.left - EDGE, it.top - EDGE, it.right + EDGE, it.bottom + EDGE, EDGE, EDGE, paint)
    }
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(filter: ColorFilter?) {}
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT

    private companion object { const val EDGE = 40f }
}
