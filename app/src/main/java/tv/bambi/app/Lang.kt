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
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat.getColor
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

    override fun onResume() {
        super.onResume()
        if (shownInEnglish != Lang.english) recreate()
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
