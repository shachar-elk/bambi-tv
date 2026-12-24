package tv.bambi.app

import android.content.Context
import android.util.AttributeSet
import android.view.View
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView

/**
 * A list that stands next to another one. By default Android moves the focus from the last row to whatever is
 * lower on the screen, even in the neighbouring list; here pressing down at the end simply stays put.
 */
class ColumnView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : RecyclerView(context, attrs) {
    /** Whether pressing up on the first row may go to what is above the list. */
    var leaveUpwards = false

    /** Chooses where a sideways press lands; null leaves it to Android. */
    var sideways: ((direction: Int) -> View?)? = null

    override fun focusSearch(focused: View, direction: Int): View? {
        val next = super.focusSearch(focused, direction)
        if (next != null && findContainingItemView(next) != null) return next
        return when (direction) {
            View.FOCUS_DOWN -> focused
            // Rows above that are not laid out yet also end up here, so leave only from the real top
            View.FOCUS_UP -> if (leaveUpwards && inFirstRow(focused)) next else focused
            View.FOCUS_LEFT, View.FOCUS_RIGHT -> sideways?.invoke(direction) ?: next
            else -> next
        }
    }

    private fun inFirstRow(v: View): Boolean {
        val item = findContainingItemView(v) ?: return false
        return getChildAdapterPosition(item) < ((layoutManager as? GridLayoutManager)?.spanCount ?: 1)
    }
}
