package tv.bambi.app

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.addCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.children
import androidx.core.view.doOnNextLayout
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException

class HomeActivity : AppCompatActivity() {
    private lateinit var store: Store
    private lateinit var grid: RecyclerView
    private lateinit var menus: ViewGroup
    private lateinit var topics: RecyclerView
    private lateinit var countriesView: RecyclerView
    private var menu = Menu.LIVE
    /** Inside a country with many channels: the one topic to show. */
    private var topic: String? = null
    private var guide: Job? = null
    private var clock: Job? = null

    private val adapter = ListAdapter<Channel>(
        R.layout.card, { it.id }, ::bindCard, onLongClick = ::channelMenu,
    ) { watch(it.id) }

    private val topicsAdapter = ListAdapter<String>(R.layout.text_row, { it }, { v, t ->
        v.layoutParams.width = RecyclerView.LayoutParams.WRAP_CONTENT
        (v as TextView).text = if (t == ALL) "הכול" else Hebrew.category(t)
        v.isSelected = t == (topic ?: ALL)
    }) { pickTopic(it) }

    private val countries = ListAdapter<Pair<Menu, Int>>(R.layout.country_tile, { it.first }, { v, (m, n) ->
        v.findViewById<TextView>(R.id.name).text = m.title(this)
        v.findViewById<TextView>(R.id.count).text = count(n)
    }) { open(it.first) }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        store = Store(this)
        setContentView(R.layout.home)
        grid = findViewById(R.id.grid)
        grid.layoutManager = GridLayoutManager(this, 5)
        grid.itemAnimator = null
        grid.adapter = adapter
        topics = findViewById(R.id.topics)
        countriesView = findViewById(R.id.countries)
        for ((view, a) in listOf(topics to topicsAdapter, countriesView to countries)) {
            view.layoutManager = LinearLayoutManager(this, RecyclerView.HORIZONTAL, false)
            view.itemAnimator = null
            view.adapter = a
        }
        findViewById<View>(R.id.favourites).setOnClickListener { open(Menu.FAVOURITES) }
        findViewById<View>(R.id.guide).setOnClickListener { startActivity(Intent(this, GuideActivity::class.java)) }
        findViewById<View>(R.id.add).setOnClickListener { startActivity(Intent(this, AddActivity::class.java)) }
        findViewById<View>(R.id.settings).setOnClickListener { settings() }

        menus = findViewById(R.id.menus)
        for (s in Section.entries - Section.LIVE) {
            val tile = layoutInflater.inflate(R.layout.menu_tile, menus, false)
            tile.tag = Menu.of(s)
            tile.findViewById<TextView>(R.id.name).text = s.title
            tile.setOnClickListener { open(Menu.of(s)) }
            menus.addView(tile)
        }
        state?.getString("menu")?.let { menu = Menu(it) }
        if (state == null && store.startOnFavourites && store.favourites.isNotEmpty()) menu = Menu.FAVOURITES
        onBackPressedDispatcher.addCallback(this) {
            val from = menu
            if (from == Menu.LIVE) finish() else {
                menu = Menu.LIVE
                topic = null
                show(focusId = null)
                // Back where the remote was: on the menu that was just closed
                val country = countries.items.indexOfFirst { it.first == from }
                val tile = if (from == Menu.FAVOURITES) findViewById(R.id.favourites) else menus.children.firstOrNull { it.tag == from }
                if (country >= 0) countriesView.focusItem(country)
                else tile?.let { grid.doOnNextLayout { _ -> grid.post { it.requestFocus() } } }
            }
        }

        refresh(force = false)
        val last = store.lastId
        if (state == null && store.startOnLast && last != null && store.contains(last)) watch(last)
    }

    override fun onStart() {
        super.onStart()
        show(focusId = store.lastId)
        if (System.currentTimeMillis() - store.updateCheckedAt > 12 * 60 * 60 * 1000L) checkForUpdate(asked = false)
        // Keep "what is on now" true while the home screen stays open
        clock = lifecycleScope.launch { while (true) { delay(60_000); Guide.load(applicationContext); adapter.items.forEach(adapter::refresh) } }
    }

    override fun onStop() {
        super.onStop()
        clock?.cancel()
        guide?.cancel()
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString("menu", menu.key)
    }

    private fun pickTopic(t: String) {
        val before = topic ?: ALL
        topic = t.takeIf { it != ALL }
        topicsAdapter.refresh(before)
        topicsAdapter.refresh(t)
        adapter.items = shownChannels()
        grid.scrollToPosition(0)
    }

    private fun open(m: Menu) {
        menu = m
        topic = null
        show(focusId = store.lastId)
    }

    private fun shownChannels(): List<Channel> =
        menu.channels(store).let { list -> topic?.let { t -> list.filter { t in it.groups } } ?: list }

    private fun count(n: Int) = when (n) { 0 -> "ריק"; 1 -> "ערוץ אחד"; else -> "$n ערוצים" }

    private fun show(focusId: String?) {
        val all = store.channels
        // The last channel of a country was removed, and its menu with it
        if (menu.isCountry && all.none { it.menu == menu }) { menu = Menu.LIVE; topic = null }
        val whole = menu.channels(store)
        val groups = whole.flatMap { it.groups }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
        topics.isVisible = menu.isCountry && whole.size > 10 && groups.size > 1
        if (topic !in groups || !topics.isVisible) topic = null
        (listOf(ALL) + groups).let { if (topics.isVisible && it != topicsAdapter.items) topicsAdapter.items = it }
        val list = shownChannels()
        adapter.items = list
        guide?.cancel()
        guide = lifecycleScope.launch {
            Guide.load(applicationContext)
            list.forEach(adapter::refresh)
        }
        val live = menu == Menu.LIVE
        findViewById<TextView>(R.id.title).text = menu.title(this)
        findViewById<TextView>(R.id.hint).text = when {
            list.isEmpty() && menu == Menu.FAVOURITES -> "אין עדיין מועדפים. מוסיפים בלחיצה ארוכה על ערוץ."
            list.isEmpty() -> "אין כאן ערוצים עדיין. אפשר להוסיף ב״הוספת ערוצים״."
            menu == Menu.FAVOURITES -> "חזרה: למסך הראשי  ·  לחיצה ארוכה על ערוץ: שינוי מקום או הוצאה מהמועדפים"
            live -> "לחיצה ארוכה על ערוץ: מועדפים, שינוי מקום או הסרה"
            else -> "חזרה: למסך הראשי  ·  לחיצה ארוכה על ערוץ: מועדפים, שינוי מקום או הסרה"
        }
        menus.isVisible = live
        val abroad = all.map { it.menu }.filter { it.isCountry }.groupingBy { it }.eachCount().toList()
        val compact = live && abroad.isNotEmpty()
        countriesView.isVisible = compact
        if (abroad != countries.items) countries.items = abroad
        findViewById<View>(R.id.bottom).layoutParams.height = dp(if (compact) 8 else 22)
        val cardHeight = dp(if (compact) 128 else 140)
        if (cardHeight != this.cardHeight) { this.cardHeight = cardHeight; adapter.items = list }
        for (tile in menus.children) {
            tile.findViewById<TextView>(R.id.count).text = count(all.count { it.menu == tile.tag })
            // With a row of countries below, one line per tile leaves both rows of live channels on the screen
            (tile as LinearLayout).orientation = if (compact) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            tile.updateLayoutParams<LinearLayout.LayoutParams> {
                height = dp(if (compact) 44 else 72); topMargin = dp(if (compact) 5 else 8); bottomMargin = topMargin
            }
            tile.findViewById<View>(R.id.count).updateLayoutParams<LinearLayout.LayoutParams> {
                topMargin = dp(if (compact) 0 else 3); marginStart = dp(if (compact) 8 else 0)
            }
        }
        if (list.isEmpty()) findViewById<View>(if (menu == Menu.FAVOURITES) R.id.favourites else R.id.add).requestFocus()
        else grid.focusItem(list.indexOfFirst { it.id == focusId }.coerceAtLeast(0))
    }

    private var cardHeight = 0
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()

    private fun bindCard(v: View, c: Channel) {
        if (v.layoutParams.height != cardHeight) v.updateLayoutParams { height = cardHeight }
        bindLogo(v, c)
        v.findViewById<TextView>(R.id.name).text = c.label
        v.findViewById<TextView>(R.id.number).text = if (store.isFavourite(c.id)) "★ ${c.number}" else c.number.toString()
        val now = Guide.now(c)
        v.findViewById<TextView>(R.id.now).apply { text = now?.title; isVisible = now != null }
        v.setOnFocusChangeListener { view, on ->
            val s = if (on) 1.06f else 1f
            view.animate().scaleX(s).scaleY(s).setDuration(120).start()
        }
    }

    private fun watch(id: String) =
        startActivity(Intent(this, PlayerActivity::class.java).putExtra(PlayerActivity.ID, id).putExtra(PlayerActivity.FAVOURITES, menu == Menu.FAVOURITES))

    private fun channelMenu(c: Channel) {
        val inFavourites = menu == Menu.FAVOURITES
        val list = shownChannels()
        val at = list.indexOfFirst { it.id == c.id }
        val neighbour = list.getOrNull(at + 1) ?: list.getOrNull(at - 1)
        fun move(to: Int) { if (inFavourites) store.moveFavourite(c.id, to) else store.move(c.id, to); show(c.id) }
        val items = mutableListOf(Item("צפייה") { watch(c.id) })
        if (Guide.covers(c)) items += Item("לוח השידורים להיום") {
            startActivity(Intent(this, GuideActivity::class.java).putExtra(PlayerActivity.ID, c.id))
        }
        items += Item(if (store.isFavourite(c.id)) "להוציא מהמועדפים" else "להוסיף למועדפים") {
            store.toggleFavourite(c.id)
            show(if (inFavourites) neighbour?.id else c.id)
        }
        // Within one topic the neighbours on the screen are not the neighbours in the list
        if (at > 0 && topic == null) {
            items += Item("להעביר למקום הראשון") { move(0) }
            items += Item("להזיז מקום אחד קדימה") { move(at - 1) }
        }
        if (at < list.lastIndex && topic == null) items += Item("להזיז מקום אחד אחורה") { move(at + 1) }
        val abroad = c.abroad
        if (!inFavourites) {
            items += when {
                abroad == null -> Item("להעביר לתפריט אחר") {
                    showMenu(this, "לאיזה תפריט?", (Section.entries - c.section).map { s ->
                        Item(s.title) { store.moveToSection(c.id, s); show(neighbour?.id) }
                    })
                }
                c.section == Section.LIVE -> Item("להחזיר לתפריט ${Menu.country(abroad).title(this)}") {
                    store.moveToSection(c.id, Section.of(c)); show(neighbour?.id)
                }
                else -> Item("להעביר לשידורים החיים") { store.moveToSection(c.id, Section.LIVE); show(neighbour?.id) }
            }
            items += Item("להסיר מהרשימה") { store.remove(c.id); show(neighbour?.id) }
        }
        showMenu(this, c.label, items)
    }

    private fun settings() {
        val on = store.startOnLast
        showMenu(this, "הגדרות", listOf(
            Item("בפתיחה, ישר לערוץ האחרון: " + if (on) "פעיל" else "כבוי") { store.startOnLast = !on; settings() },
            Item("לפתוח את האפליקציה במועדפים: " + if (store.startOnFavourites) "פעיל" else "כבוי") {
                store.startOnFavourites = !store.startOnFavourites; settings()
            },
            Item("עדכון קישורי הערוצים") { refresh(force = true) },
            Item("בדיקה אם יש גרסה חדשה") { checkForUpdate(asked = true) },
            Item("חזרה לרשימת הערוצים המקורית") {
                showMenu(this, "למחוק את הרשימה ולהתחיל מחדש?", listOf(
                    Item("לא, להשאיר") {},
                    Item("כן, להתחיל מחדש") { store.reset(); refresh(force = false); open(Menu.LIVE) },
                ))
            },
            Item("גרסה ${BuildConfig.VERSION_NAME} · סגירה") {},
        ))
    }

    private fun checkForUpdate(asked: Boolean) {
        lifecycleScope.launch {
            val update = try {
                Updater.check()
            } catch (e: IOException) {
                if (asked) toast("לא הצלחנו לבדוק. כדאי לנסות שוב מאוחר יותר.")
                return@launch
            }
            store.updateCheckedAt = System.currentTimeMillis()
            when {
                update == null -> if (asked) toast("זו הגרסה החדשה ביותר")
                // Never pop up over the player
                lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) -> offer(update)
                else -> store.updateCheckedAt = 0
            }
        }
    }

    private fun offer(u: Updater.Update) = showMenu(this, "יש גרסה חדשה: ${u.name}", listOf(
        Item("לעדכן עכשיו") { update(u) },
        Item("לא עכשיו") {},
    ), u.notes)

    private fun update(u: Updater.Update) {
        val dialog = showMenu(this, "מוריד את העדכון…", emptyList())
        val title = dialog.findViewById<TextView>(R.id.title)!!
        val job = lifecycleScope.launch {
            try {
                val apk = Updater.download(applicationContext, u) { title.text = "מוריד את העדכון… $it%" }
                if (!Updater.install(this@HomeActivity, apk)) toast("הטלוויזיה הזו לא מאפשרת להתקין מכאן")
            } catch (e: IOException) {
                toast("ההורדה לא הצליחה. כדאי לנסות שוב.")
            } finally {
                dialog.dismiss()
            }
        }
        dialog.setOnCancelListener { job.cancel() }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private fun refresh(force: Boolean) {
        lifecycleScope.launch {
            var failed = false
            val latest = store.channels.map { it.country }.filter { it.isNotEmpty() }.distinct().flatMap { code ->
                try {
                    Repo.country(applicationContext, code, force)
                } catch (e: IOException) {
                    failed = true
                    emptyList()
                }
            }
            store.refresh(latest)
            if (force) Toast.makeText(
                this@HomeActivity, if (failed) "אין חיבור לאינטרנט. הקישורים לא עודכנו." else "הקישורים עודכנו", Toast.LENGTH_LONG,
            ).show()
        }
    }

    private companion object { const val ALL = "*" }
}
