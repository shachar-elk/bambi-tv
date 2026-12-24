package tv.bambi.app

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What is on for the rest of the day, channel by channel. */
class GuideActivity : AppCompatActivity() {
    private lateinit var programmesView: RecyclerView
    private lateinit var message: TextView
    private var shown: Channel? = null
    private var job: Job? = null

    private val channels = ListAdapter<Channel>(R.layout.text_row, { it.id }, { v, c ->
        (v as TextView).text = c.label
        v.isSelected = c.id == shown?.id
        v.setOnFocusChangeListener { _, on -> if (on && c.id != shown?.id) show(c, wait = 250) }
    }) { watch(it) }

    private val programmes = ListAdapter<Programme>(R.layout.programme, { it.start }, ::bindProgramme) { shown?.let(::watch) }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContentView(R.layout.guide)
        message = findViewById(R.id.message)
        programmesView = findViewById(R.id.programmes)
        programmesView.layoutManager = LinearLayoutManager(this)
        programmesView.itemAnimator = null
        programmesView.adapter = programmes
        val list = findViewById<RecyclerView>(R.id.channels)
        list.layoutManager = LinearLayoutManager(this)
        list.itemAnimator = null
        list.adapter = channels
        // Coming back from the programmes lands on the channel they belong to, not on whichever is level with them
        findViewById<ColumnView>(R.id.programmes).sideways = { direction ->
            if (direction != View.FOCUS_RIGHT) null
            else list.findViewHolderForAdapterPosition(channels.items.indexOfFirst { it.id == shown?.id })?.itemView
        }

        message.text = "טוען לוח שידורים…"
        lifecycleScope.launch {
            Guide.load(applicationContext)
            val all = Store(this@GuideActivity).channels.filter(Guide::covers).sortedBy { it.section }
            channels.items = all
            if (all.isEmpty()) {
                message.text = noGuideText()
                return@launch
            }
            val start = all.indexOfFirst { it.id == intent.getStringExtra(PlayerActivity.ID) }.coerceAtLeast(0)
            show(all[start], wait = 0)
            list.focusItem(start)
        }
    }

    private fun show(c: Channel, wait: Long) {
        val previous = shown
        shown = c
        previous?.let(channels::refresh)
        channels.refresh(c)
        findViewById<TextView>(R.id.title).text = c.label
        job?.cancel()
        job = lifecycleScope.launch {
            programmes.items = emptyList()
            message.text = "טוען לוח שידורים…"
            delay(wait) // the remote may just be passing over this channel
            val now = System.currentTimeMillis()
            programmes.items = Guide.known(c).upcoming(now)
            programmesView.scrollToPosition(0)
            message.text = if (programmes.items.isEmpty()) noGuideText() else ""
        }
    }

    private fun watch(c: Channel) =
        startActivity(Intent(this, PlayerActivity::class.java).putExtra(PlayerActivity.ID, c.id))
}

/** From the programme on air until 5 in the morning, when the broadcast day ends. */
fun List<Programme>.upcoming(now: Long): List<Programme> {
    val end = java.util.Calendar.getInstance().apply {
        timeInMillis = now
        if (get(java.util.Calendar.HOUR_OF_DAY) >= 4) add(java.util.Calendar.DAY_OF_MONTH, 1)
        set(java.util.Calendar.HOUR_OF_DAY, 5); set(java.util.Calendar.MINUTE, 0)
    }.timeInMillis
    return filter { it.end > now && it.start < end }
}

fun noGuideText() = "אין כרגע לוח שידורים." + if (Guide.lastError.isEmpty()) "" else "\n(${Guide.lastError})"

fun bindProgramme(v: View, p: Programme) {
    val now = System.currentTimeMillis()
    v.findViewById<TextView>(R.id.time).text = Programme.clock(p.start)
    v.findViewById<TextView>(R.id.name).text = if (p.isOn(now)) "${p.title}  ·  עכשיו" else p.title
    v.findViewById<TextView>(R.id.name).isSelected = p.isOn(now)
    v.findViewById<TextView>(R.id.sub).apply { text = p.text; isVisible = p.text.isNotEmpty() }
}
