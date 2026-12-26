package tv.bambi.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * The opening: the moon rises over a forest, the fawn pops up in front of it and the name drops in letter by letter.
 * It keeps its own time, because some TVs have Android's animations switched off.
 */
class SplashView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private class Hill(val color: Int, val path: Path, val delay: Float)
    private class Firefly(val x: Float, val y: Float, val size: Float, val phase: Float, val speed: Float)

    private val began = SystemClock.uptimeMillis()
    private val fawn = ContextCompat.getDrawable(context, R.drawable.fawn)!!
    private val sky = Paint()
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val moon = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = CREAM }
    private val ground = Paint(Paint.ANTI_ALIAS_FLAG)
    private val light = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = GOLD }
    private val letters = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = ResourcesCompat.getFont(context, R.font.secular_one) }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = ResourcesCompat.getFont(context, R.font.heebo); textAlign = Paint.Align.CENTER; color = DIM
    }
    private val eye = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val lid = Path().apply { moveTo(59.6f, 57.6f); quadTo(63.5f, 52.4f, 67.4f, 57.6f) }
    private var hills = emptyList<Hill>()
    private val fireflies = Random(7).let { r -> List(26) { Firefly(r.nextFloat(), 0.35f + 0.6f * r.nextFloat(), 0.6f + r.nextFloat(), 6.28f * r.nextFloat(), 0.6f + r.nextFloat()) } }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (w == 0 || h == 0) return
        val hf = h.toFloat()
        sky.shader = LinearGradient(0f, 0f, 0f, hf, intArrayOf(0xFF07100D.toInt(), 0xFF12201C.toInt(), 0xFF2C463D.toInt()), null, Shader.TileMode.CLAMP)
        glow.shader = RadialGradient(0f, 0f, hf * 0.52f, intArrayOf(0xB3E39A55.toInt(), 0x40E39A55, 0x00E39A55), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        letters.textSize = hf * 0.17f
        hills = listOf(
            Hill(0xFF1F362F.toInt(), hill(w, hf, 0.66f, 0.05f, 1.3f, 0.4f, 0.09f, 3), 0f),
            Hill(0xFF152621.toInt(), hill(w, hf, 0.76f, 0.04f, 1.9f, 2.1f, 0.13f, 5), 0.1f),
            Hill(0xFF0B1512.toInt(), hill(w, hf, 0.9f, 0.03f, 1.1f, 4.0f, 0.2f, 9), 0.2f),
        )
    }

    /** A wavy ridge with pine trees; the middle stays clear for the name. */
    private fun hill(w: Int, h: Float, level: Float, wave: Float, waves: Float, phase: Float, tree: Float, seed: Int) = Path().apply {
        fun y(x: Float) = h * (level + wave * sin(phase + waves * 2 * PI.toFloat() * x / w))
        moveTo(0f, h * 1.5f)
        for (i in 0..60) (w * i / 60f).let { lineTo(it, y(it)) }
        lineTo(w.toFloat(), h * 1.5f)
        close()
        val r = Random(seed)
        repeat(16) {
            val side = r.nextFloat() * 0.27f
            val x = w * (if (it % 2 == 0) side else 1 - side)
            val size = h * tree * (0.6f + 0.6f * r.nextFloat())
            val base = y(x) + size * 0.08f
            for (level3 in 0..2) {
                val top = base - size * (0.52f + 0.24f * level3)
                val half = size * (0.26f - 0.06f * level3)
                moveTo(x, top - size * 0.06f); lineTo(x + half, top + size * 0.42f); lineTo(x - half, top + size * 0.42f); close()
            }
            addRect(x - size * 0.03f, base - size * 0.2f, x + size * 0.03f, base + size * 0.05f, Path.Direction.CW)
        }
    }

    /** Covers the eye on the right with fur and closes it into a curved line. Numbers are in the drawing's own units. */
    private fun drawWink(canvas: Canvas, size: Float, closed: Float) {
        canvas.save()
        canvas.translate(-size / 2, -size / 2)
        canvas.scale(size / 80, size / 58)
        canvas.translate(-14f, -29.5f)
        eye.style = Paint.Style.FILL
        eye.color = ORANGE
        canvas.drawOval(58.9f, 50.4f, 68.1f, 61.6f, eye)
        eye.color = BARK
        if (closed < 0.75f) {
            val half = 5 * (1 - closed)
            canvas.drawOval(59.5f, 56 - half, 67.5f, 56 + half, eye)
        } else {
            eye.style = Paint.Style.STROKE
            eye.strokeWidth = 1.5f
            canvas.drawPath(lid, eye)
        }
        canvas.restore()
    }

    /** 0 to 1 between two moments, in seconds. */
    private fun part(t: Float, from: Float, to: Float) = ((t - from) / (to - from)).coerceIn(0f, 1f)
    private fun smooth(p: Float) = 1 - (1 - p).pow(3)
    /** Goes a little past the end and settles back. */
    private fun bounce(p: Float) = 1 + 2.7f * (p - 1).pow(3) + 1.7f * (p - 1).pow(2)

    override fun onDraw(canvas: Canvas) = drawAt(canvas, (SystemClock.uptimeMillis() - began) / 1000f).also { postInvalidateOnAnimation() }

    internal fun drawAt(canvas: Canvas, t: Float) {
        val w = width.toFloat(); val h = height.toFloat()
        val cx = w / 2
        canvas.drawRect(0f, 0f, w, h, sky)

        val rise = smooth(part(t, 0f, 0.9f))
        val moonY = h * (0.75f - 0.41f * rise)
        val radius = h * 0.2f
        canvas.save()
        canvas.translate(cx, moonY)
        glow.alpha = (255 * rise * (0.9f + 0.1f * sin(t * 3))).toInt()
        canvas.drawCircle(0f, 0f, h * 0.52f, glow)
        canvas.drawCircle(0f, 0f, radius, moon)
        canvas.restore()

        for (hill in hills) {
            canvas.save()
            canvas.translate(0f, h * 0.35f * (1 - smooth(part(t, hill.delay, hill.delay + 0.8f))))
            ground.color = hill.color
            canvas.drawPath(hill.path, ground)
            canvas.restore()
        }

        // Closes one eye once the name is in place
        val wink = smooth(part(t, 2.05f, 2.2f)) * (1 - smooth(part(t, 2.6f, 2.8f)))
        val pop = part(t, 0.6f, 1.15f)
        if (pop > 0) {
            val size = h * 0.3f * max(0f, bounce(pop))
            canvas.save()
            canvas.translate(cx, moonY + h * 0.01f)
            canvas.rotate(3f * sin(t * 2.2f) * pop + 7f * wink)
            fawn.setBounds((-size / 2).toInt(), (-size / 2).toInt(), (size / 2).toInt(), (size / 2).toInt())
            fawn.draw(canvas)
            if (wink > 0) drawWink(canvas, size, wink)
            canvas.restore()
        }

        for (f in fireflies) {
            val shine = 0.5f + 0.5f * sin(f.phase + t * 3 * f.speed)
            val x = w * f.x + h * 0.03f * sin(f.phase + t * f.speed)
            val y = h * f.y - h * 0.03f * t * f.speed
            light.alpha = (70 * shine * rise).toInt()
            canvas.drawCircle(x, y, h * 0.011f * f.size, light)
            light.alpha = (255 * shine * rise).toInt()
            canvas.drawCircle(x, y, h * 0.0035f * f.size, light)
        }

        small.textSize = h * 0.05f
        small.alpha = (255 * part(t, 0.85f, 1.15f)).toInt()
        canvas.drawText(tr("טוען את", "Loading", "جارٍ تحميل"), cx, h * 0.598f, small)

        val name = context.getString(R.string.app_name)
        var x = cx - letters.measureText(name) / 2
        val dot = name.indexOf('.')
        for ((i, ch) in name.withIndex()) {
            val p = part(t, 0.95f + 0.07f * i, 1.4f + 0.07f * i)
            letters.color = if (dot in 0..i) ORANGE else CREAM
            letters.alpha = (255 * part(p, 0f, 0.4f)).toInt()
            canvas.drawText(ch.toString(), x, h * 0.755f - h * 0.16f * (1 - bounce(p)), letters)
            x += letters.measureText(ch.toString())
        }

        small.textSize = h * 0.036f
        small.alpha = (255 * part(t, 1.7f, 2.1f)).toInt()
        canvas.drawText(tr("\u200Fגרסה ${BuildConfig.VERSION_NAME}", "Version ${BuildConfig.VERSION_NAME}", "الإصدار ${BuildConfig.VERSION_NAME}"), cx, h * 0.845f, small)
    }

    private companion object {
        const val CREAM = 0xFFFBF1E3.toInt()
        const val ORANGE = 0xFFE39A55.toInt()
        const val BARK = 0xFF2A1709.toInt()
        const val GOLD = 0xFFFFD28A.toInt()
        val DIM = Color.rgb(200, 212, 205)
    }
}
