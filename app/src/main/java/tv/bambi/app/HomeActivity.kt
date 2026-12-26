package tv.bambi.app

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.addCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException

open class HomeActivity : Screen() {
    private lateinit var store: Store
    private lateinit var grid: RecyclerView
    private lateinit var topics: RecyclerView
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
        (v as TextView).text = if (t == ALL) tr("הכול", "All", "الكل") else Hebrew.category(t)
        v.isSelected = t == (topic ?: ALL)
    }) { pickTopic(it) }

    // The home screen is one page: live channels, topics, then countries, five in a row and scrolling down
    private fun tiles() = ListAdapter<Pair<Menu, Int>>(R.layout.menu_tile, { it.first }, { v, (m, n) ->
        v.findViewById<TextView>(R.id.name).text = m.title(this)
        v.findViewById<TextView>(R.id.count).text = count(n)
    }) { open(it.first) }
    private val sections = tiles()
    private val countries = tiles()
    private val gap = ListAdapter<String>(R.layout.gap, { it }, { _, _ -> }) {}
    private val countriesTitle = ListAdapter<String>(R.layout.section_header, { it }, { v, t -> (v as TextView).text = t }) {}
    private val page = ConcatAdapter(
        ConcatAdapter.Config.Builder().setStableIdMode(ConcatAdapter.Config.StableIdMode.ISOLATED_STABLE_IDS).build(),
        adapter, gap, sections, countriesTitle, countries,
    )

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        store = Store(this)
        setContentView(R.layout.home)
        grid = findViewById(R.id.grid)
        grid.layoutManager = GridLayoutManager(this, COLUMNS).apply {
            spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int) = page.getWrappedAdapterAndPosition(position).first.let {
                    if (it === gap || it === countriesTitle) COLUMNS else 1
                }
            }
        }
        grid.itemAnimator = null
        grid.adapter = page
        topics = findViewById(R.id.topics)
        topics.layoutManager = LinearLayoutManager(this, RecyclerView.HORIZONTAL, false)
        topics.itemAnimator = null
        topics.adapter = topicsAdapter
        findViewById<View>(R.id.search).setOnClickListener { go(SearchActivity::class.java, SearchOver::class.java) }
        findViewById<View>(R.id.favourites).setOnClickListener { open(Menu.FAVOURITES) }
        findViewById<View>(R.id.guide).setOnClickListener { go(GuideActivity::class.java, GuideOver::class.java) }
        // It has its own sound, so it covers the picture instead of opening over it
        findViewById<View>(R.id.radio).setOnClickListener { go(RadioActivity::class.java, RadioActivity::class.java) }
        findViewById<View>(R.id.add).setOnClickListener { go(AddActivity::class.java, AddOver::class.java) }
        findViewById<View>(R.id.settings).setOnClickListener { settings { open(Menu.LIVE) } }

        (state?.getString("menu") ?: intent.getStringExtra(MENU))?.let { menu = Menu(it) }
        if (state == null && !intent.hasExtra(MENU) && store.startOnFavourites && store.favourites.isNotEmpty()) menu = Menu.FAVOURITES
        onBackPressedDispatcher.addCallback(this) {
            val from = menu
            // Opened from the menu over the picture: back to the picture
            if (over && !intent.getBooleanExtra(LEAVING, false) && (from == Menu.LIVE || from.key == intent.getStringExtra(MENU))) finish()
            else if (from == Menu.LIVE) { if (over) finishAffinity() else finish() } else {
                menu = Menu.LIVE
                topic = null
                show(focusId = null, closed = from) // back where the remote was
            }
        }

        refreshChannels(force = false)
        val opening = state == null && !intent.hasExtra(MENU) && SPLASH_MS > 0 && !skipOpening
        skipOpening = false
        if (opening) {
            splash = SplashView(this).also { addContentView(it, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)) }
            window.decorView.postDelayed(endSplash, SPLASH_MS)
        } else if (state == null && !intent.hasExtra(MENU)) opened()
    }

    /** The opening animation, while it is on; the home screen loads behind it. */
    private var splash: View? = null
    val isOpening get() = splash != null
    private val endSplash = Runnable {
        val v = splash ?: return@Runnable
        if (!Access.allow(this)) return@Runnable // the animation stays until the code screen covers it
        splash = null
        v.animate().alpha(0f).setDuration(350).withEndAction { (v.parent as? ViewGroup)?.removeView(v) }.start()
        if (!isFinishing && !isDestroyed) opened()
    }

    private fun opened() {
        if (Access.state(this) != Access.State.OPEN) return
        val last = store.lastId
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.CREATED) && store.startOnLast && last != null && store.contains(last)) watch(last)
        else if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) greet()
    }

    /** Any key skips the opening, without also acting on the screen behind it. */
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (splash == null) return super.dispatchKeyEvent(e)
        if (e.action == KeyEvent.ACTION_UP) { window.decorView.removeCallbacks(endSplash); endSplash.run() }
        return true
    }

    override fun onDestroy() {
        super.onDestroy()
        window.decorView.removeCallbacks(endSplash)
    }

    /** A new viewer first chooses countries; one who had an earlier version hears once that this is possible. */
    private fun greet() {
        if (Access.state(this) != Access.State.OPEN) return
        when (store.welcome) {
            "new" -> startActivity(Intent(this, CountriesActivity::class.java))
            "update" -> {
                store.welcome = ""
                showMenu(this, tr("חדש: ערוצים מכל מדינה במסך הראשי", "New: any country's channels on the main screen", "جديد: قنوات أي بلد في الشاشة الرئيسية"), listOf(
                    Item(tr("לבחור מדינות עכשיו", "Choose countries now", "اختيار البلدان الآن")) { go(CountriesActivity::class.java, CountriesOver::class.java) },
                    Item(tr("להשאיר כמו שזה", "Keep it as it is", "إبقاؤها كما هي")) {},
                ), tr("אפשר לבחור מאילו מדינות יוצגו ערוצים במסך הראשי. תמיד אפשר לשנות את זה בהגדרות.", "You can choose which countries' channels the main screen shows. You can always change this in the settings.", "يمكنكم اختيار البلدان التي تظهر قنواتها في الشاشة الرئيسية. ويمكن تغيير ذلك دائمًا من الإعدادات."))
            }
            else -> checkForUpdateNowAndThen()
        }
    }

    private fun checkForUpdateNowAndThen() {
        if (System.currentTimeMillis() - store.updateCheckedAt > 12 * 60 * 60 * 1000L) checkForUpdate(asked = false)
    }

    /** From the menu over the picture. */
    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        i.getStringExtra(MENU)?.let { refreshChannels(force = false); open(Menu(it)) }
    }

    override fun onStart() {
        super.onStart()
        show(focusId = store.lastId)
        if (splash == null) greet()
        showClockThere()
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

    /** Where a menu's tile is on the home page. */
    private fun positionOf(m: Menu): Int {
        for (tiles in listOf(sections, countries)) {
            val at = tiles.items.indexOfFirst { it.first == m }
            if (at >= 0) return page.adapters.takeWhile { it !== tiles }.sumOf { it.itemCount } + at
        }
        return -1
    }

    private fun shownChannels(): List<Channel> =
        menu.channels(store).let { list -> topic?.let { t -> list.filter { t in it.groups } } ?: list }

    private fun count(n: Int) = when (n) { 0 -> tr("ריק", "Empty", "فارغ"); 1 -> tr("ערוץ אחד", "1 channel", "قناة واحدة"); else -> tr("$n ערוצים", "$n channels", "عدد القنوات: $n") }

    private fun show(focusId: String?, closed: Menu? = null) {
        val all = store.channels
        // The last channel of a country was removed, and its menu with it
        if (menu.isCountry && all.none { it.menu == menu }) { menu = Menu.LIVE; topic = null }
        val whole = menu.channels(store)
        val groups = whole.flatMap { it.groups }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
        topics.isVisible = menu.isCountry && whole.size > 10 && groups.size > 1
        if (topic !in groups || !topics.isVisible) topic = null
        (listOf(ALL) + groups).let { if (topics.isVisible && it != topicsAdapter.items) { topicsAdapter.items = it; topics.scrollToPosition(0) } }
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
            list.isEmpty() && menu == Menu.FAVOURITES -> tr("אין עדיין מועדפים. מוסיפים בלחיצה ארוכה על ערוץ.", "No favorites yet. Hold OK on a channel to add it.", "لا توجد مفضلة بعد. اضغطوا مطولًا على قناة لإضافتها.")
            list.isEmpty() -> tr("אין כאן ערוצים עדיין. אפשר להוסיף ב״הוספת ערוצים״.", "No channels here yet. Add some in “Add channels”.", "لا توجد قنوات هنا بعد. يمكن إضافتها من «إضافة قنوات».")
            menu == Menu.FAVOURITES -> tr("חזרה: למסך הראשי  ·  לחיצה ארוכה על ערוץ: שינוי מקום או הוצאה מהמועדפים", "Back: home  ·  Hold OK on a channel: move or remove from favorites", "رجوع: الشاشة الرئيسية  ·  ضغطة طويلة على قناة: نقلها أو إزالتها من المفضلة")
            live && over -> tr("אישור על הערוץ המסומן: חזרה לצפייה  ·  חזרה: יציאה", "OK on the marked channel: keep watching  ·  Back: exit", "موافق على القناة المحددة: متابعة المشاهدة  ·  رجوع: خروج")
            live -> tr("לחיצה ארוכה על ערוץ: מועדפים, שינוי מקום או הסרה", "Hold OK on a channel: favorite, move or remove", "ضغطة طويلة على قناة: المفضلة أو النقل أو الإزالة")
            else -> tr("חזרה: למסך הראשי  ·  לחיצה ארוכה על ערוץ: מועדפים, שינוי מקום או הסרה", "Back: home  ·  Hold OK on a channel: favorite, move or remove", "رجوع: الشاشة الرئيسية  ·  ضغطة طويلة على قناة: المفضلة أو النقل أو الإزالة")
        }
        val abroad = if (live) all.map { it.menu }.filter { it.isCountry }.groupingBy { it }.eachCount().toList() else emptyList()
        gap.items = if (live) listOf("") else emptyList()
        sections.items = if (live) (Section.entries - Section.LIVE).map { x -> Menu.of(x).let { m -> m to all.count { it.menu == m } } }.filter { it.second > 0 || "il" in store.homeCountries } else emptyList()
        countriesTitle.items = if (abroad.isEmpty()) emptyList() else listOf(tr("ערוצים לפי מדינה", "Channels by country", "القنوات حسب البلد"))
        countries.items = abroad
        val tile = closed?.let(::positionOf) ?: -1
        when {
            tile >= 0 -> grid.focusItem(tile)
            closed == Menu.FAVOURITES || list.isEmpty() && menu == Menu.FAVOURITES -> findViewById<View>(R.id.favourites).requestFocus()
            list.isEmpty() -> findViewById<View>(R.id.add).requestFocus()
            else -> grid.focusItem(list.indexOfFirst { it.id == focusId }.coerceAtLeast(0))
        }
    }

    private fun bindCard(v: View, c: Channel) {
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

    private fun watch(id: String) = watch(id, favourites = menu == Menu.FAVOURITES)

    private fun channelMenu(c: Channel) {
        val inFavourites = menu == Menu.FAVOURITES
        val list = shownChannels()
        val at = list.indexOfFirst { it.id == c.id }
        val neighbour = list.getOrNull(at + 1) ?: list.getOrNull(at - 1)
        fun move(to: Int) { if (inFavourites) store.moveFavourite(c.id, to) else store.move(c.id, to); show(c.id) }
        val items = mutableListOf(Item(tr("צפייה", "Watch", "مشاهدة")) { watch(c.id) })
        if (Guide.covers(c)) items += Item(tr("לוח השידורים להיום", "Today's TV guide", "دليل برامج اليوم")) {
            go(GuideActivity::class.java, GuideOver::class.java) { putExtra(PlayerActivity.ID, c.id) }
        }
        items += Item(if (store.isFavourite(c.id)) tr("להוציא מהמועדפים", "Remove from favorites", "إزالة من المفضلة") else tr("להוסיף למועדפים", "Add to favorites", "إضافة إلى المفضلة")) {
            store.toggleFavourite(c.id)
            show(if (inFavourites) neighbour?.id else c.id)
        }
        // Within one topic the neighbours on the screen are not the neighbours in the list
        if (at > 0 && topic == null) {
            items += Item(tr("להעביר למקום הראשון", "Move to first place", "نقل إلى المكان الأول")) { move(0) }
            items += Item(tr("להזיז מקום אחד קדימה", "Move one place forward", "نقل مكانًا واحدًا إلى الأمام")) { move(at - 1) }
        }
        if (at < list.lastIndex && topic == null) items += Item(tr("להזיז מקום אחד אחורה", "Move one place back", "نقل مكانًا واحدًا إلى الخلف")) { move(at + 1) }
        val abroad = c.abroad
        if (!inFavourites) {
            items += when {
                abroad == null -> Item(tr("להעביר לתפריט אחר", "Move to another menu", "نقل إلى قائمة أخرى")) {
                    showMenu(this, tr("לאיזה תפריט?", "Which menu?", "إلى أي قائمة؟"), (Section.entries - c.section).map { s ->
                        Item(s.title) { store.moveToSection(c.id, s); show(neighbour?.id) }
                    })
                }
                c.section == Section.LIVE -> Item(tr("להחזיר לתפריט ${Menu.country(abroad).title(this)}", "Move back to ${Menu.country(abroad).title(this)}", "إعادة إلى قائمة ${Menu.country(abroad).title(this)}")) {
                    store.moveToSection(c.id, Section.of(c)); show(neighbour?.id)
                }
                else -> Item(tr("להעביר לשידורים החיים", "Move to Live TV", "نقل إلى البث المباشر")) { store.moveToSection(c.id, Section.LIVE); show(neighbour?.id) }
            }
            items += Item(tr("להסיר מהרשימה", "Remove from the list", "إزالة من القائمة")) { store.remove(c.id); show(neighbour?.id) }
        }
        showMenu(this, c.label, items)
    }

    internal companion object {
        /** How long the opening stays on; tests turn it off. */
        var SPLASH_MS = 3_300L
        /** Coming from the code screen, right after the animation. */
        var skipOpening = false
        /** Which menu to open, by its key. */
        const val MENU = "menu"
        /** Back was pressed while watching, so another one at the live channels leaves the app. */
        const val LEAVING = "leaving"
        private const val ALL = "*"
        private const val COLUMNS = 5
    }
}
