package tv.bambi.app

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat.getSystemService
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException

open class AddActivity : Screen() {
    private lateinit var store: Store
    private lateinit var channelsView: RecyclerView
    private lateinit var message: TextView
    private lateinit var search: EditText

    private var chosen = setOf<String>()
    private var country: Country? = null
    private var category: String? = null
    private var loaded = listOf<Channel>()
    private var job: Job? = null
    private var toast: Toast? = null

    private val countries = ListAdapter<Country>(R.layout.text_row, { it.code }, { v, c ->
        (v as TextView).text = "${c.flag}  ${c.name}"
        v.isSelected = c == country
    }) { search.text.clear(); open(it, moveFocus = true) }

    private lateinit var categories: FlowLayout
    private var topics = emptyList<String>()

    /** All of them at once, on as many lines as it takes. */
    private fun showCategories(list: List<String>) {
        topics = list
        categories.removeAllViews()
        for (c in list) {
            val v = layoutInflater.inflate(R.layout.text_row, categories, false) as TextView
            v.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (38 * resources.displayMetrics.density).toInt())
            v.text = if (c == ALL) tr("הכול", "All", "الكل") else Hebrew.category(c)
            v.setOnClickListener { pickCategory(c) }
            categories.addView(v)
        }
        markCategory()
    }

    private fun markCategory() = topics.forEachIndexed { i, c -> categories.getChildAt(i).isSelected = c == (category ?: ALL) }

    private val channels = ListAdapter<Channel>(R.layout.row, { it.id }, ::bindRow, onLongClick = ::preview, onClick = ::toggle)

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        store = Store(this)
        setContentView(R.layout.add)
        message = findViewById(R.id.message)
        search = findViewById(R.id.search)
        channelsView = findViewById(R.id.channels)
        channelsView.layoutManager = GridLayoutManager(this, 2)
        channelsView.itemAnimator = null
        channelsView.adapter = channels
        findViewById<RecyclerView>(R.id.countries).apply {
            layoutManager = LinearLayoutManager(context); itemAnimator = null; adapter = countries
        }
        categories = findViewById(R.id.categories)

        for (id in listOf(R.id.countries, R.id.channels)) findViewById<ColumnView>(id).leaveUpwards = true
        findViewById<ColumnView>(R.id.channels).sideways = ::backToCountry
        categories.sideways = ::backToCountry

        chosen = store.channels.map { it.id }.toSet()
        countries.items = store.homeCountries.let { mine -> Repo.countries(this).sortedBy { c -> mine.indexOf(c.code).let { if (it < 0) mine.size else it } } }
        open(countries.items.first(), moveFocus = false)
        findViewById<RecyclerView>(R.id.countries).focusItem(0)

        search.doAfterTextChanged { if (search.isFocused) onSearch(it.toString().trim()) }
        search.setOnEditorActionListener { _, _, _ ->
            getSystemService(this, InputMethodManager::class.java)?.hideSoftInputFromWindow(search.windowToken, 0)
            if (channels.items.isNotEmpty()) channelsView.focusItem(0)
            true
        }
    }

    /** Coming back to the countries lands on the one whose channels are shown, not on whichever is level with them. */
    private fun backToCountry(direction: Int): View? {
        if (direction != if (Lang.english) View.FOCUS_LEFT else View.FOCUS_RIGHT) return null
        val list = findViewById<RecyclerView>(R.id.countries)
        val i = countries.items.indexOf(country)
        list.findViewHolderForAdapterPosition(i)?.let { return it.itemView }
        list.focusItem(i) // scrolled out of sight; until it is back, the focus waits where it is
        return currentFocus
    }

    private fun open(c: Country, moveFocus: Boolean) {
        val previous = country
        country = c
        previous?.let(countries::refresh)
        countries.refresh(c)
        load(tr("אין כרגע ערוצים זמינים ב${c.name}", "No channels available in ${c.name} right now", "لا توجد قنوات متاحة في ${c.name} حاليًا"), moveFocus) {
            val list = Repo.country(applicationContext, c.code)
            // As on the home screen: 11, 12, 13… and then topic by topic, not by the English alphabet
            if (c.code != "il") list
            else list.sortedWith(compareBy({ x -> Hebrew.live.indexOf(x.baseId).let { if (it < 0) Int.MAX_VALUE else it } }, { Section.of(it).ordinal }))
        }
    }

    private fun onSearch(q: String) {
        if (q.length < 2) {
            if (q.isEmpty()) country?.let { open(it, moveFocus = false) }
            return
        }
        load(tr("לא נמצא ערוץ בשם ״$q״.\nערוצים מחו״ל כדאי לחפש באנגלית.", "No channel called “$q” was found.", "لم يتم العثور على قناة باسم «$q».\nيُفضَّل البحث عن القنوات بالإنجليزية."), moveFocus = false) {
            delay(350) // wait for typing to settle
            Repo.world(applicationContext).filter { q in it.name.lowercase() || q.lowercase() in it.name.lowercase() || q in it.displayName }
                .sortedBy { !it.name.startsWith(q, ignoreCase = true) && !it.displayName.startsWith(q) }
                .take(300)
        }
    }

    private fun load(emptyText: String, moveFocus: Boolean, source: suspend () -> List<Channel>) {
        job?.cancel()
        job = lifecycleScope.launch {
            channels.items = emptyList()
            message.text = tr("טוען ערוצים…", "Loading channels…", "جارٍ تحميل القنوات…")
            loaded = try {
                source()
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                message.text = tr("לא הצלחנו לטעון את הערוצים.\nכדאי לבדוק את החיבור לאינטרנט ולנסות שוב.", "Could not load the channels.\nCheck the internet connection and try again.", "تعذّر تحميل القنوات.\nتحققوا من الاتصال بالإنترنت وحاولوا مرة أخرى.")
                showCategories(emptyList())
                return@launch
            }
            val counts = loaded.flatMap { it.groups }.groupingBy { it }.eachCount()
            category = null
            showCategories(if (counts.isEmpty()) emptyList() else listOf(ALL) + counts.entries.sortedByDescending { it.value }.map { it.key })
            showLoaded(emptyText)
            if (moveFocus && loaded.isNotEmpty()) channelsView.focusItem(0)
        }
    }

    private fun showLoaded(emptyText: String = "") {
        channels.items = category?.let { g -> loaded.filter { g in it.groups } } ?: loaded
        channelsView.scrollToPosition(0)
        message.text = if (channels.items.isEmpty()) emptyText else ""
    }

    private fun pickCategory(c: String) {
        category = c.takeIf { it != ALL }
        markCategory()
        showLoaded()
    }

    private fun bindRow(v: View, c: Channel) {
        bindLogo(v, c)
        v.findViewById<TextView>(R.id.name).text = c.label
        val place = if (search.text.isNotBlank()) countries.items.firstOrNull { it.code == c.country }?.name else null
        v.findViewById<TextView>(R.id.sub).text = (listOfNotNull(place) + c.groups.map(Hebrew::category)).joinToString(" · ")
        val on = c.id in chosen
        v.findViewById<TextView>(R.id.mark).apply { text = if (on) tr("✓ ברשימה", "✓ Added", "✓ في القائمة") else tr("+ הוספה", "+ Add", "+ إضافة"); isSelected = on }
    }

    private fun toggle(c: Channel) {
        if (c.id in chosen) store.remove(c.id) else {
            val added = store.add(c.copy(addedFrom = if (search.text.isBlank()) country?.code.orEmpty() else ""))
            toast?.cancel()
            toast = Toast.makeText(this, tr("נוסף לתפריט ${added.menu.title(this)}", "Added to ${added.menu.title(this)}", "أُضيفت إلى ${added.menu.title(this)}"), Toast.LENGTH_SHORT).apply { show() }
        }
        chosen = store.channels.map { it.id }.toSet()
        channels.refresh(c)
    }

    private fun preview(c: Channel) =
        startActivity(Intent(this, PlayerActivity::class.java).putExtra(PlayerActivity.PREVIEW, c.toJson().toString()))

    private companion object { const val ALL = "*" }
}
