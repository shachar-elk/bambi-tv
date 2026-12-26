package tv.bambi.app

import android.os.Bundle
import android.widget.TextView
import android.widget.Toast
import androidx.activity.addCallback
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import kotlinx.coroutines.launch
import java.io.IOException

/** Chooses the countries whose channels make up the main screen: at the first opening, and later from the settings. */
open class CountriesActivity : Screen() {
    private lateinit var store: Store
    private lateinit var countries: ColumnView
    private lateinit var message: TextView
    private val first get() = store.welcome == "new"
    private var chosen = listOf<String>()

    private val adapter = ListAdapter<Country>(R.layout.text_row, { it.code }, { v, c ->
        (v as TextView).text = "${c.flag}  ${c.name}" + if (c.code in chosen) "  ✓" else ""
        v.isSelected = c.code in chosen
    }, onClick = ::toggle)

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        store = Store(this)
        setContentView(R.layout.countries)
        message = findViewById(R.id.message)
        findViewById<TextView>(R.id.title).text = tr("ערוצים מאיזו מדינה להציג במסך הראשי?", "Which country's channels should the main screen show?", "قنوات أي بلد تريدون عرضها في الشاشة الرئيسية؟")
        findViewById<TextView>(R.id.hint).text = tr("אפשר לבחור כמה מדינות, ולשנות בכל זמן בהגדרות.", "You can choose several countries, and change this any time in the settings.", "يمكن اختيار عدة بلدان، وتغيير ذلك في أي وقت من الإعدادات.")
        chosen = state?.getStringArrayList(CHOSEN) ?: if (first) emptyList() else store.homeCountries
        countries = findViewById(R.id.countries)
        countries.layoutManager = GridLayoutManager(this, 4)
        countries.itemAnimator = null
        countries.adapter = adapter
        // Those already chosen come first, so that they are easy to take off
        adapter.items = Repo.countries(this).sortedBy { it.code !in chosen }
        countries.focusItem(0)
        onBackPressedDispatcher.addCallback(this) { back() }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putStringArrayList(CHOSEN, ArrayList(chosen))
    }

    private fun toggle(c: Country) {
        val on = c.code !in chosen
        chosen = if (on) chosen + c.code else chosen - c.code
        adapter.refresh(c)
        if (chosen.isEmpty()) return toast(tr("צריך לבחור לפחות מדינה אחת", "Choose at least one country", "يجب اختيار بلد واحد على الأقل"))
        // Asked right here: a button at the top would be far away from the bottom of a long list
        val names = chosen.joinToString(" · ") { Repo.countryName(this, it) }
        showMenu(this, names, listOf(
            Item(tr("סיום, להציג במסך הראשי", "Done, show on the main screen", "تم، العرض في الشاشة الرئيسية")) { apply() },
            Item(tr("לבחור עוד מדינות", "Choose more countries", "اختيار بلدان أخرى")) {},
        ))
    }

    private fun apply() {
        val fresh = first
        val before = if (fresh) emptyList() else store.homeCountries
        if (chosen.toSet() == before.toSet()) return leave()
        waiting(true)
        lifecycleScope.launch {
            try {
                val lists = Repo.forHome(applicationContext, chosen - before.toSet())
                val empty = lists.filterValues { it.isEmpty() }.keys
                if (empty.isNotEmpty()) {
                    waiting(false)
                    chosen = chosen - empty
                    adapter.items.filter { it.code in empty }.forEach(adapter::refresh)
                    val names = empty.joinToString(", ") { Repo.countryName(this@CountriesActivity, it) }
                    return@launch toast(tr("אין כרגע ערוצים זמינים: $names", "No channels available right now: $names", "لا توجد قنوات متاحة حاليًا: $names"))
                }
                store.chooseHome(chosen, lists, fresh)
                store.welcome = ""
                leave()
            } catch (e: IOException) {
                waiting(false)
                toast(tr("לא הצלחנו לטעון את הערוצים. כדאי לבדוק את החיבור לאינטרנט ולנסות שוב.", "Could not load the channels. Check the internet connection and try again.", "تعذّر تحميل القنوات. تحققوا من الاتصال بالإنترنت وحاولوا مرة أخرى."))
            }
        }
    }

    private fun waiting(on: Boolean) {
        message.text = tr("מכין את המסך הראשי…", "Preparing the main screen…", "جارٍ إعداد الشاشة الرئيسية…")
        message.isVisible = on
        countries.isVisible = !on
        if (!on) countries.focusItem(adapter.items.indexOfFirst { it.code == chosen.lastOrNull() }.coerceAtLeast(0))
    }

    /** The main screen is below, or, over the picture, has to be opened again. */
    private fun leave() {
        if (over) go(HomeActivity::class.java, HomeOver::class.java) { putExtra(HomeActivity.MENU, Menu.LIVE.key) } else finish()
    }

    /** Without an answer there is no main screen yet, so "back" leaves the app and the question returns next time. */
    private fun back() = if (first) finishAffinity() else finish()

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private companion object { const val CHOSEN = "chosen" }
}
