package tv.bambi.app

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.launch

/** A channel, or a programme on it. */
data class Hit(val channel: Channel, val programme: Programme? = null)

object Search {
    // Letters that have several forms, in Hebrew and in Arabic
    private const val FINALS = "ךםןףץأإآىةؤئ"
    private const val REGULAR = "כמנפצااايهوي"

    /** Ignores punctuation and final letters, so that "גוניור" finds "ג'וניור" and "שלומ" finds "שלום". */
    fun fold(s: String): String = buildString {
        for (ch in s.lowercase()) {
            val f = FINALS.indexOf(ch)
            when {
                f >= 0 -> append(REGULAR[f])
                ch.isLetterOrDigit() -> append(ch)
                ch.isWhitespace() || ch == '-' || ch == '־' -> if (isNotEmpty() && last() != ' ') append(' ')
            }
        }
    }.trim()

    fun find(query: String, channels: List<Channel>, now: Long = System.currentTimeMillis()): List<Hit> {
        val q = fold(query)
        if (q.isEmpty()) return emptyList()
        val byName = channels.filter { c -> q in fold(c.displayName) || q in fold(Hebrew.channelNames[c.baseId].orEmpty()) || q in fold(c.name) || q == c.number.toString() }
            .sortedBy { !fold(it.displayName).startsWith(q) }.map { Hit(it) }
        if (q.length < 2) return byName
        val programmes = channels.flatMap { c -> Guide.known(c).upcoming(now).filter { q in fold(it.title) }.map { Hit(c, it) } }
            .sortedBy { it.programme!!.start }
        return byName + programmes.take(200)
    }
}

/** Searches the viewer's channels and their programmes. Has its own keyboard: many TVs come without a Hebrew one. */
open class SearchActivity : Screen() {
    private lateinit var all: List<Channel>
    private lateinit var message: TextView
    private var query = ""
    /** The alphabets, starting with that of the display language; the last key goes from one to the next. */
    private val alphabets = listOf("אבגדהוזחטיכלמנסעפצקרשת", "abcdefghijklmnopqrstuvwxyz", "ابتثجحخدذرزسشصضطظعغفقكلمنهوي").let { (he, en, ar) ->
        when (Lang.code) { Lang.ENGLISH -> listOf(en, he); Lang.ARABIC -> listOf(ar, en, he); else -> listOf(he, en) }
    }
    private var alphabet = 0

    private val keys = ListAdapter<String>(R.layout.key, { it }, { v, k -> (v as TextView).text = if (k == LANGUAGE) alphabets[(alphabet + 1) % alphabets.size].take(3).uppercase() else k }, onClick = ::press)

    private val results = ListAdapter<Hit>(R.layout.row, { it.channel.id to it.programme?.start }, { v, h ->
        bindLogo(v, h.channel)
        val p = h.programme
        val now = System.currentTimeMillis()
        v.findViewById<TextView>(R.id.name).text = p?.title ?: h.channel.label
        v.findViewById<TextView>(R.id.sub).text = when {
            p == null -> Guide.now(h.channel, now)?.let { tr("עכשיו: ${it.title}", "Now: ${it.title}", "الآن: ${it.title}") } ?: h.channel.menu.title(this)
            p.isOn(now) -> tr("${h.channel.label}  ·  עד ${Programme.clock(p.end)}", "${h.channel.label.inLine}  ·  until ${Programme.clock(p.end)}", "${h.channel.label}  ·  حتى ${Programme.clock(p.end)}")
            else -> "${h.channel.label.inLine}  ·  ${Reminders.moment(p.start)}"
        }
        v.findViewById<TextView>(R.id.mark).text = when {
            p == null -> tr("ערוץ", "Channel", "قناة")
            p.isOn(now) -> tr("עכשיו", "Now", "الآن")
            Reminders.has(this, h.channel, p) -> tr("תזכורת", "Reminder", "تذكير")
            else -> ""
        }
    }, onClick = ::choose)

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContentView(R.layout.search)
        message = findViewById(R.id.message)
        all = Store(this).channels
        val keysView = findViewById<ColumnView>(R.id.keys)
        keysView.layoutManager = GridLayoutManager(this, COLUMNS).apply {
            spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int) = if (keys.items[position].length > 1) 2 else 1
            }
        }
        keysView.itemAnimator = null
        keysView.adapter = keys
        findViewById<RecyclerView>(R.id.results).apply {
            layoutManager = LinearLayoutManager(context); itemAnimator = null; adapter = results
        }
        query = state?.getString("query").orEmpty()
        showKeys()
        keysView.focusItem(0)
        search()
        lifecycleScope.launch { Guide.load(applicationContext); search() }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString("query", query)
    }

    private fun showKeys() {
        keys.items = (alphabets[alphabet] + "1234567890").map { it.toString() } + listOf(SPACE, DELETE, LANGUAGE)
    }

    private fun press(key: String) {
        when (key) {
            LANGUAGE -> { alphabet = (alphabet + 1) % alphabets.size; showKeys(); findViewById<RecyclerView>(R.id.keys).focusItem(keys.items.lastIndex); return }
            DELETE -> query = query.dropLast(1)
            SPACE -> if (query.isNotEmpty() && !query.endsWith(' ')) query += ' '
            else -> query += key
        }
        search()
    }

    private fun search() {
        findViewById<TextView>(R.id.query).text = query
        results.items = Search.find(query, all)
        findViewById<RecyclerView>(R.id.results).scrollToPosition(0)
        message.text = when {
            results.items.isNotEmpty() -> ""
            query.isBlank() -> tr("מחפש בערוצים שלך\nובתוכניות של היום ומחר", "Searches your channels\nand the programs of today and tomorrow", "يبحث في قنواتكم\nوفي برامج اليوم والغد")
            else -> tr("לא נמצא ״${query.trim()}״.\nערוצים חדשים מוסיפים ב״הוספת ערוצים״.", "“${query.trim()}” was not found.\nNew channels are added in “Add channels”.", "لم يتم العثور على «${query.trim()}».\nتُضاف قنوات جديدة من «إضافة قنوات».")
        }
    }

    private fun choose(h: Hit) {
        val p = h.programme
        if (p == null || p.start <= System.currentTimeMillis()) watch(h.channel)
        else Reminders.offer(this, h.channel, p, watch = { watch(h.channel) }) { results.refresh(h) }
    }

    private fun watch(c: Channel) = watch(c.id)

    /** A real keyboard, or a phone used as a remote, types straight into the search. */
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (e.action == KeyEvent.ACTION_DOWN) {
            if (e.keyCode == KeyEvent.KEYCODE_DEL) { press(DELETE); return true }
            val ch = e.unicodeChar.takeIf { it > 0 }?.toChar()
            if (ch != null && ch.isLetterOrDigit()) { press(ch.toString()); return true }
            if (e.keyCode == KeyEvent.KEYCODE_SPACE) { press(SPACE); return true }
        }
        return super.dispatchKeyEvent(e)
    }

    private companion object {
        const val COLUMNS = 6
        val SPACE get() = tr("רווח", "Space", "مسافة")
        val DELETE get() = tr("מחיקה", "Delete", "حذف")
        const val LANGUAGE = "ABC/אבג"
    }
}
