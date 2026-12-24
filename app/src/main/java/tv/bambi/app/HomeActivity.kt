package tv.bambi.app

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.addCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.children
import androidx.core.view.doOnNextLayout
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException

class HomeActivity : AppCompatActivity() {
    private lateinit var store: Store
    private lateinit var grid: RecyclerView
    private lateinit var menus: ViewGroup
    private var section = Section.LIVE
    private var guide: Job? = null
    private var clock: Job? = null

    private val adapter = ListAdapter<Channel>(
        R.layout.card, { it.id }, ::bindCard, onLongClick = ::channelMenu,
    ) { watch(it.id) }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        store = Store(this)
        setContentView(R.layout.home)
        grid = findViewById(R.id.grid)
        grid.layoutManager = GridLayoutManager(this, 5)
        grid.itemAnimator = null
        grid.adapter = adapter
        findViewById<View>(R.id.guide).setOnClickListener { startActivity(Intent(this, GuideActivity::class.java)) }
        findViewById<View>(R.id.add).setOnClickListener { startActivity(Intent(this, AddActivity::class.java)) }
        findViewById<View>(R.id.settings).setOnClickListener { settings() }

        menus = findViewById(R.id.menus)
        for (s in Section.entries - Section.LIVE) {
            val tile = layoutInflater.inflate(R.layout.menu_tile, menus, false)
            tile.tag = s
            tile.findViewById<TextView>(R.id.name).text = s.title
            tile.setOnClickListener { open(s) }
            menus.addView(tile)
        }
        state?.getString("section")?.let { section = Section.valueOf(it) }
        onBackPressedDispatcher.addCallback(this) {
            val from = section
            if (from == Section.LIVE) finish() else {
                section = Section.LIVE
                show(focusId = null)
                // Back where the remote was: on the menu that was just closed
                menus.children.first { it.tag == from }.let { tile -> grid.doOnNextLayout { grid.post { tile.requestFocus() } } }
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
        out.putString("section", section.name)
    }

    private fun open(s: Section) {
        section = s
        show(focusId = store.lastId)
    }

    private fun show(focusId: String?) {
        val all = store.channels
        val list = all.filter { it.section == section }
        adapter.items = list
        guide?.cancel()
        guide = lifecycleScope.launch {
            Guide.load(applicationContext)
            list.forEach(adapter::refresh)
        }
        val live = section == Section.LIVE
        findViewById<TextView>(R.id.title).text = section.title
        findViewById<TextView>(R.id.hint).text = when {
            list.isEmpty() -> "אין כאן ערוצים עדיין. אפשר להוסיף ב״הוספת ערוצים״."
            live -> "לחיצה ארוכה על ערוץ: שינוי מקום או הסרה"
            else -> "חזרה: למסך הראשי  ·  לחיצה ארוכה על ערוץ: שינוי מקום או הסרה"
        }
        menus.isVisible = live
        for (tile in menus.children) {
            val s = tile.tag as Section
            tile.findViewById<TextView>(R.id.count).text = when (val n = all.count { it.section == s }) {
                0 -> "ריק"
                1 -> "ערוץ אחד"
                else -> "$n ערוצים"
            }
        }
        if (list.isEmpty()) findViewById<View>(R.id.add).requestFocus()
        else grid.focusItem(list.indexOfFirst { it.id == focusId }.coerceAtLeast(0))
    }

    private fun bindCard(v: View, c: Channel) {
        bindLogo(v, c)
        v.findViewById<TextView>(R.id.name).text = c.label
        v.findViewById<TextView>(R.id.number).text = c.number.toString()
        val now = Guide.now(c)
        v.findViewById<TextView>(R.id.now).apply { text = now?.title; isVisible = now != null }
        v.setOnFocusChangeListener { view, on ->
            val s = if (on) 1.06f else 1f
            view.animate().scaleX(s).scaleY(s).setDuration(120).start()
        }
    }

    private fun watch(id: String) =
        startActivity(Intent(this, PlayerActivity::class.java).putExtra(PlayerActivity.ID, id))

    private fun channelMenu(c: Channel) {
        val menu = store.channels.filter { it.section == c.section }
        val at = menu.indexOfFirst { it.id == c.id }
        val neighbour = menu.getOrNull(at + 1) ?: menu.getOrNull(at - 1)
        fun move(to: Int) { store.move(c.id, to); show(c.id) }
        val items = mutableListOf(Item("צפייה") { watch(c.id) })
        if (Guide.covers(c)) items += Item("לוח השידורים להיום") {
            startActivity(Intent(this, GuideActivity::class.java).putExtra(PlayerActivity.ID, c.id))
        }
        if (at > 0) {
            items += Item("להעביר למקום הראשון") { move(0) }
            items += Item("להזיז מקום אחד קדימה") { move(at - 1) }
        }
        if (at < menu.lastIndex) items += Item("להזיז מקום אחד אחורה") { move(at + 1) }
        items += Item("להעביר לתפריט אחר") {
            showMenu(this, "לאיזה תפריט?", (Section.entries - c.section).map { s ->
                Item(s.title) { store.moveToSection(c.id, s); show(neighbour?.id) }
            })
        }
        items += Item("להסיר מהרשימה") { store.remove(c.id); show(neighbour?.id) }
        showMenu(this, c.label, items)
    }

    private fun settings() {
        val on = store.startOnLast
        showMenu(this, "הגדרות", listOf(
            Item("בפתיחה, ישר לערוץ האחרון: " + if (on) "פעיל" else "כבוי") { store.startOnLast = !on; settings() },
            Item("עדכון קישורי הערוצים") { refresh(force = true) },
            Item("בדיקה אם יש גרסה חדשה") { checkForUpdate(asked = true) },
            Item("חזרה לרשימת הערוצים המקורית") {
                showMenu(this, "למחוק את הרשימה ולהתחיל מחדש?", listOf(
                    Item("לא, להשאיר") {},
                    Item("כן, להתחיל מחדש") { store.reset(); refresh(force = false); open(Section.LIVE) },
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
}
