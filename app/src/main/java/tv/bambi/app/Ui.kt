package tv.bambi.app

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatDialog
import androidx.core.view.doOnNextLayout
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.dispose
import coil.load

/** Shows the channel's logo, or its number (or first letters) when there is none or it fails to load. */
fun bindLogo(item: View, c: Channel) {
    val initial = item.findViewById<TextView>(R.id.initial)
    val image = item.findViewById<ImageView>(R.id.logo)
    // Rows are rebound every minute for the guide; reloading the same logo would make it flicker
    val key = "${c.id}|${c.logo}|${c.number}"
    if (image.tag == key) return
    image.tag = key
    initial.text = if (c.number > 0) c.number.toString() else c.name.take(2)
    initial.visibility = View.VISIBLE
    image.dispose()
    image.setImageDrawable(null)
    if (c.logo.isNotEmpty()) image.load(c.logo) {
        listener(onSuccess = { _, _ -> initial.visibility = View.INVISIBLE })
    }
}

class Item(val label: String, val action: () -> Unit)

fun showMenu(ctx: Context, title: String, items: List<Item>, text: String = ""): AppCompatDialog {
    val dialog = AppCompatDialog(ctx, R.style.BambiDialog)
    dialog.setContentView(R.layout.menu)
    val root = dialog.findViewById<ViewGroup>(R.id.menu)!!
    root.findViewById<TextView>(R.id.title).text = title
    root.findViewById<TextView>(R.id.text).apply { this.text = text; isVisible = text.isNotEmpty() }
    for (i in items) {
        val row = LayoutInflater.from(dialog.context).inflate(R.layout.text_row, root, false) as TextView
        row.text = i.label
        row.setOnClickListener { dialog.dismiss(); i.action() }
        root.addView(row)
    }
    dialog.show()
    root.getChildAt(2)?.requestFocus()
    return dialog
}

class Holder(v: View) : RecyclerView.ViewHolder(v)

/** Small list adapter shared by every list in the app. */
class ListAdapter<T>(
    private val layout: Int,
    private val key: (T) -> Any,
    private val bind: (View, T) -> Unit,
    private val onLongClick: ((T) -> Unit)? = null,
    private val onClick: (T) -> Unit,
) : RecyclerView.Adapter<Holder>() {
    init { setHasStableIds(true) }

    private val ids = HashMap<Any, Long>()
    var items: List<T> = emptyList()
        set(value) { field = value; notifyDataSetChanged() }

    override fun getItemCount() = items.size
    override fun getItemId(position: Int) = ids.getOrPut(key(items[position])) { ids.size.toLong() }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val h = Holder(LayoutInflater.from(parent.context).inflate(layout, parent, false))
        h.itemView.setOnClickListener { items.getOrNull(h.bindingAdapterPosition)?.let(onClick) }
        if (onLongClick != null) h.itemView.setOnLongClickListener {
            items.getOrNull(h.bindingAdapterPosition)?.let(onLongClick); true
        }
        return h
    }

    override fun onBindViewHolder(holder: Holder, position: Int) = bind(holder.itemView, items[position])

    fun refresh(item: T) {
        val i = items.indexOf(item)
        if (i >= 0) notifyItemChanged(i, Unit) // a payload rebinds in place, so focus stays put
    }
}

/** [top] puts the row at the top of the list rather than wherever it first becomes visible. */
fun RecyclerView.focusItem(position: Int, top: Boolean = false) {
    if (position < 0) return
    if (top) (layoutManager as LinearLayoutManager).scrollToPositionWithOffset(position, 0) else scrollToPosition(position)
    // The row exists only after the coming layout pass, so focusing any earlier silently does nothing
    doOnNextLayout { post { findViewHolderForAdapterPosition(position)?.itemView?.requestFocus() } }
    requestLayout()
}
