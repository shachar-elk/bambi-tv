package tv.bambi.app

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup

/** Puts its children one after the other, and goes on to another line when a line is full. */
class FlowLayout @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : ViewGroup(context, attrs) {
    /** Chooses where a sideways press that leaves the lines lands; null leaves it to Android. */
    var sideways: ((direction: Int) -> View?)? = null

    override fun focusSearch(focused: View, direction: Int): View? {
        val next = super.focusSearch(focused, direction)
        if (next?.parent === this || direction != View.FOCUS_LEFT && direction != View.FOCUS_RIGHT) return next
        return sideways?.invoke(direction) ?: next
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val width = MeasureSpec.getSize(widthSpec)
        measureChildren(MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        setMeasuredDimension(width, place(width) { _, _, _ -> })
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
        place(width) { v, start, top ->
            val x = if (rtl) width - start - v.measuredWidth else start
            v.layout(x, top, x + v.measuredWidth, top + v.measuredHeight)
        }
    }

    /** Returns the height of all lines. */
    private fun place(width: Int, put: (View, Int, Int) -> Unit): Int {
        var x = 0; var y = 0; var line = 0
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            if (x > 0 && x + v.measuredWidth > width) { x = 0; y += line; line = 0 }
            put(v, x, y)
            x += v.measuredWidth
            line = maxOf(line, v.measuredHeight)
        }
        return y + line
    }
}
