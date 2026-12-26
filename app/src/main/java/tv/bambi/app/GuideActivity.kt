package tv.bambi.app

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar

/** What is on today and tomorrow, channel by channel. */
open class GuideActivity : Screen() {
    private lateinit var programmesView: RecyclerView
    private lateinit var message: TextView
    private var shown: Channel? = null
    private var job: Job? = null

    private val channels = ListAdapter<Channel>(R.layout.text_row, { it.id }, { v, c ->
        (v as TextView).text = c.label
        v.isSelected = c.id == shown?.id
        v.setOnFocusChangeListener { _, on -> if (on && c.id != shown?.id) show(c, wait = 250) }
    }) { watch(it) }

    private val programmes = ListAdapter<Programme>(R.layout.programme, { it.start }, { v, p ->
        bindProgramme(v, p, shown?.country.orEmpty(), reminder = shown?.let { Reminders.has(this, it, p) } == true)
    }, onClick = ::choose)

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
            if (direction != if (Lang.english) View.FOCUS_LEFT else View.FOCUS_RIGHT) null
            else list.findViewHolderForAdapterPosition(channels.items.indexOfFirst { it.id == shown?.id })?.itemView
        }

        val days = Days(System.currentTimeMillis())
        findViewById<TextView>(R.id.today).apply { text = days.first; setOnClickListener { programmesView.focusItem(0) } }
        findViewById<TextView>(R.id.tomorrow).apply {
            text = days.second
            setOnClickListener {
                val at = programmes.items.indexOfFirst { it.start >= Days(System.currentTimeMillis()).split }
                if (at >= 0) programmesView.focusItem(at, top = true)
                else Toast.makeText(context, tr("אין עדיין לוח ל${days.second} בערוץ הזה", "This channel has no guide for ${days.second.lowercase()} yet", "لا يوجد بعد دليل ${days.second} لهذه القناة"), Toast.LENGTH_SHORT).show()
            }
        }
        findViewById<ColumnView>(R.id.programmes).leaveUpwards = true

        message.text = tr("טוען לוח שידורים…", "Loading the TV guide…", "جارٍ تحميل دليل البرامج…")
        lifecycleScope.launch {
            Guide.load(applicationContext)
            val all = Store(this@GuideActivity).channels.filter(Guide::covers).sortedBy { it.section }
            channels.items = all
            if (all.isEmpty()) {
                message.text = if (Guide.lastError.isNotEmpty()) noGuideText()
                else tr("אין עדיין לוח שידורים לערוצים שברשימה שלך.", "There is no TV guide yet for the channels on your list.", "لا يوجد بعد دليل برامج للقنوات الموجودة في قائمتكم.")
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
            message.text = tr("טוען לוח שידורים…", "Loading the TV guide…", "جارٍ تحميل دليل البرامج…")
            delay(wait) // the remote may just be passing over this channel
            val now = System.currentTimeMillis()
            programmes.items = Guide.known(c).upcoming(now)
            programmesView.scrollToPosition(0)
            message.text = if (programmes.items.isEmpty()) noGuideText() else ""
        }
    }

    private fun choose(p: Programme) {
        val c = shown ?: return
        if (p.start <= System.currentTimeMillis()) watch(c)
        else Reminders.offer(this, c, p, watch = { watch(c) }) { programmes.refresh(p) }
    }

    private fun watch(c: Channel) = watch(c.id)
}

/** The broadcast day, which ends at 5 in the morning, and the one after it. */
class Days(now: Long) {
    private val afterMidnight: Boolean
    /** When the second day starts and when it ends. */
    val split: Long
    val end: Long

    init {
        val c = Calendar.getInstance().apply { timeInMillis = now }
        afterMidnight = c.get(Calendar.HOUR_OF_DAY) < 4
        if (!afterMidnight) c.add(Calendar.DAY_OF_MONTH, 1)
        c.set(Calendar.HOUR_OF_DAY, 5); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        split = c.timeInMillis
        c.add(Calendar.DAY_OF_MONTH, 1)
        end = c.timeInMillis
    }

    // At 2 in the morning, what starts at 5 is not "tomorrow" but today
    val first get() = if (afterMidnight) tr("הלילה", "Tonight", "الليلة") else tr("היום", "Today", "اليوم")
    val second get() = if (afterMidnight) tr("היום", "Today", "اليوم") else tr("מחר", "Tomorrow", "غدًا")
}

/** From the programme on air until the end of tomorrow. */
fun List<Programme>.upcoming(now: Long): List<Programme> {
    val end = Days(now).end
    return filter { it.end > now && it.start < end }
}

fun noGuideText() = tr("אין כרגע לוח שידורים.", "No TV guide right now.", "لا يوجد دليل برامج حاليًا.") + if (Guide.lastError.isEmpty()) "" else "\n(${Guide.lastError})"

fun bindProgramme(v: View, p: Programme, country: String, reminder: Boolean) {
    val now = System.currentTimeMillis()
    val days = Days(now)
    v.findViewById<TextView>(R.id.time).text = Programme.clock(p.start)
    v.findViewById<TextView>(R.id.there).apply { text = Programme.clockThere(context, country, p.start); isVisible = !text.isNullOrEmpty() }
    v.findViewById<TextView>(R.id.day).apply { text = days.second; isVisible = p.start >= days.split }
    v.findViewById<TextView>(R.id.name).text = p.title.inLine + if (p.isOn(now)) tr("  ·  עכשיו", "  ·  Now", "  ·  الآن") else if (reminder) tr("  ·  תזכורת", "  ·  Reminder", "  ·  تذكير") else ""
    v.findViewById<TextView>(R.id.name).isSelected = p.isOn(now) || reminder
    v.findViewById<TextView>(R.id.sub).apply { text = p.text; isVisible = p.text.isNotEmpty() }
}
