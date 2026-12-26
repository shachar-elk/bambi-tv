package tv.bambi.app

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.time.Duration
import java.util.TimeZone

/** The countries of the main screen, the second clock, and Arabic. Needs network: reads the live playlists. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "iw-w960dp-h540dp-land-television-xhdpi-dpad")
class CountriesTest {
    private val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val store = Store(ctx)
    private val zone = TimeZone.getDefault()

    @Before fun setUp() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        HomeActivity.SPLASH_MS = 0; HomeActivity.skipOpening = false; Access.url = ""
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Jerusalem"))
        Guide.forget()
        val hour = 3_600_000L; val from = System.currentTimeMillis() / hour * hour
        val rows = List(48) { """[${(from + it * hour) / 1000},${(from + (it + 1) * hour) / 1000},"Evening news","About it."]""" }
        Guide.fetch = { """{"channels":{${Hebrew.live.joinToString(",") { "\"$it\":$rows" }}}}""" }
    }
    @After fun back() { TimeZone.setDefault(zone); Lang.choose(ctx, Lang.HEBREW) }

    private fun idle(ms: Long = 300) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    private fun waitFor(what: String, ok: () -> Boolean) { repeat(400) { idle(50); if (ok()) return; Thread.sleep(30) }; fail("timed out: $what") }
    private fun shot(v: View, name: String) {
        idle()
        val b = Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b)); File("build/shots").mkdirs(); File("build/shots/$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    /** Whether the whole text fits. */
    private fun View.layout() = (this as TextView).let { it.layout.getLineWidth(0) <= it.width - it.paddingLeft - it.paddingRight + 1 && it.layout.getEllipsisCount(0) == 0 }
    private fun dialog() = ShadowDialog.getLatestDialog()
    private fun menu() = dialog().findViewById<ViewGroup>(R.id.menu)
    private fun pick(text: String) { val m = menu(); (0 until m.childCount).map { m.getChildAt(it) as TextView }.first { text in it.text }.performClick(); idle() }
    private fun texts(v: View): List<String> = when {
        v.visibility != View.VISIBLE -> emptyList()
        v is ViewGroup -> (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }
        v is TextView -> listOf(v.text.toString(), v.hint?.toString().orEmpty())
        else -> emptyList()
    }
    private fun ch(id: String, vararg groups: String, from: String = "") = Channel("$id@SD", id, "http://$id", groups = groups.toList(), addedFrom = from)
    private fun RecyclerView.press(text: String) {
        @Suppress("UNCHECKED_CAST") val at = (adapter as ListAdapter<Country>).items.indexOfFirst { it.code == text }
        focusItem(at); idle(); findViewHolderForAdapterPosition(at)!!.itemView.performClick(); idle()
    }

    @Test fun addingAndRemovingCountries() {
        val israeli = store.channels.map { it.id }
        val sy = listOf(ch("N.sy", "News"), ch("G.sy", "General", "Sports"), ch("K.sy", "Kids", "Family"), ch("Q.ps"), ch("R.sy", "Religious"), ch("S.sy", "Sports"))
        store.add(ch("R.sy", "Religious", from = "sy")) // added by the viewer before the country was chosen
        store.move("Keshet12.il@SD", 0)
        val order = store.channels.filter { it.menu == Menu.LIVE }.map { it.id }
        store.chooseHome(listOf("il", "sy"), mapOf("sy" to sy))
        assertEquals("what was there keeps its place; then the general ones, then news", order + listOf("G.sy@SD", "N.sy@SD", "Q.ps@SD"), Menu.LIVE.channels(store).map { it.id })
        assertEquals(12, store.channels.first { it.id == "Keshet12.il@SD" }.number)
        assertTrue(Menu.of(Section.KIDS).channels(store).any { it.id == "K.sy@SD" }); assertTrue(Menu.of(Section.SPORTS).channels(store).any { it.id == "S.sy@SD" })
        assertEquals("no menu by country any more", emptyList<Channel>(), Menu.country("sy").channels(store))
        assertEquals("numbers are unique", store.channels.size, store.channels.map { it.number }.toSet().size)
        store.refresh(sy.map { it.copy(url = "http://new") })
        assertEquals("sorted the same after the links were updated", Menu.LIVE, store.channels.first { it.id == "Q.ps@SD" }.menu)
        // Taking it off: the favourite and the one the viewer added stay
        store.toggleFavourite("G.sy@SD")
        store.chooseHome(listOf("il"), emptyMap())
        assertEquals(israeli.toSet() + "R.sy@SD" + "G.sy@SD", store.channels.map { it.id }.toSet())
        assertEquals(setOf("R.sy@SD", "G.sy@SD"), Menu.country("sy").channels(store).map { it.id }.toSet())
        assertEquals(order, Menu.LIVE.channels(store).map { it.id })
        // Without Israel
        store.toggleFavourite("Kan11.il@SD")
        store.chooseHome(listOf("sy"), mapOf("sy" to sy))
        assertEquals("only the favourite", listOf("Kan11.il@SD"), store.channels.filter { it.country == "il" }.map { it.id })
        store.reset(mapOf("sy" to sy))
        assertEquals(sy.map { it.id }.toSet(), store.channels.map { it.id }.toSet())
        assertEquals("easy numbers", listOf(1, 2, 3), Menu.LIVE.channels(store).map { it.number })
        assertTrue("one added later from a country of the main screen is sorted by topic", store.add(ch("M.sy", "Movies", from = "sy")).menu == Menu.of(Section.MOVIES))
        assertEquals(store.channels, Store(ctx).channels)
    }

    @Test fun whoUpdatesKeepsEverything() {
        assertEquals("nothing saved yet", "new", store.welcome)
        // As 1.9.7 left it
        val old = store.channels.drop(3) + ch("X.fr", "News", from = "fr").copy(number = 700)
        ctx.getSharedPreferences("bambi", 0).edit().clear().putBoolean("english", false).apply()
        store.channels = old
        store.prepare()
        assertEquals("update", store.welcome)
        assertEquals(old.map { it.id to it.number }, store.channels.map { it.id to it.number })
        assertEquals(listOf("X.fr@SD"), store.channels.filter { it.own }.map { it.id })
        assertEquals(listOf("il"), store.homeCountries)
        ActivityScenario.launch(HomeActivity::class.java).onActivity { a ->
            waitFor("notice") { dialog()?.isShowing == true }
            shot(a.window.decorView, "home_update"); shot(menu(), "notice")
            pick("להשאיר כמו שזה")
            assertEquals("", store.welcome); assertNull(shadowOf(a).nextStartedActivity)
        }
        val shown = dialog()
        ActivityScenario.launch(HomeActivity::class.java).onActivity { idle(1000); assertSame("only once", shown, dialog()) }
        assertEquals(old.map { it.id }, store.channels.map { it.id })
    }

    @Test fun newViewerChoosesCountries() {
        ActivityScenario.launch(HomeActivity::class.java).onActivity { a ->
            idle(); assertEquals(CountriesActivity::class.java.name, shadowOf(a).nextStartedActivity.component!!.className)
        }
        ActivityScenario.launch(CountriesActivity::class.java).onActivity { a ->
            val list = a.findViewById<RecyclerView>(R.id.countries)
            waitFor("list") { list.focusedChild != null }; shot(a.window.decorView, "first")
            list.press("sy"); shot(menu(), "first_menu"); pick("לבחור עוד")
            list.press("lb"); assertTrue("לבנון" in (menu().getChildAt(0) as TextView).text)
            pick("סיום"); waitFor("ready") { a.isFinishing }
        }
        assertEquals("", store.welcome); assertEquals(listOf("sy", "lb"), store.homeCountries)
        assertTrue(store.channels.none { it.from == "il" })
        println("live: " + Menu.LIVE.channels(store).joinToString { "${it.number} ${it.name}" })
        ActivityScenario.launch(HomeActivity::class.java).onActivity { a ->
            waitFor("cards") { a.findViewById<RecyclerView>(R.id.grid).focusedChild != null }; shot(a.window.decorView, "home_sy")
            a.findViewById<View>(R.id.settings).performClick(); idle(); shot(menu(), "settings_he"); assertTrue(texts(menu()).any { "מדינות במסך הראשי: סוריה, לבנון" in it }); dialog().dismiss()
        }
        ActivityScenario.launch(GuideActivity::class.java).onActivity { a -> idle(1000); assertTrue("אין עדיין לוח" in a.findViewById<TextView>(R.id.message).text) }
        // Leaving without a change, and a country without channels
        ActivityScenario.launch(CountriesActivity::class.java).onActivity { a ->
            val list = a.findViewById<RecyclerView>(R.id.countries); waitFor("list") { list.focusedChild != null }
            list.press("aq"); pick("סיום"); idle(1000)
            waitFor("answer") { list.visibility == View.VISIBLE }; assertFalse(a.isFinishing); assertEquals(listOf("sy", "lb"), store.homeCountries)
            a.onBackPressedDispatcher.onBackPressed(); assertTrue(a.isFinishing)
        }
    }

    @Test fun bigCountriesFit() {
        kotlinx.coroutines.runBlocking {
            val lists = Repo.forHome(ctx, listOf("us", "de"))
            store.chooseHome(listOf("us", "de"), lists, fresh = true)
        }
        Section.entries.forEach { s -> println("${s.name}: ${Menu.of(s).channels(store).size}"); assertTrue(Menu.of(s).channels(store).size <= 60) }
        assertTrue(store.channels.size > 100)
        assertEquals(store.channels.size, store.channels.map { it.number }.toSet().size)
    }

    @Test fun guideOfEachCountry() {
        val hour = 3_600_000L; val from = System.currentTimeMillis() / hour * hour
        val asked = mutableListOf<String>()
        fun file(id: String, title: String) = """{"channels":{"$id":[[${from / 1000},${(from + hour) / 1000},"$title",""]]}}"""
        Guide.fetch = { c -> asked += c; when (c) { "sy" -> file("SyriaTV.sy", "نشرة الأخبار"); "lb" -> throw java.io.FileNotFoundException("404"); "fr" -> throw java.io.IOException("HTTP 503"); else -> file("Kan11.il", "חדשות") } }
        store.add(ch("SyriaTV.sy", "News", from = "sy")); store.add(ch("X.lb", from = "lb")); store.add(ch("Y.fr", from = "fr"))
        fun now(id: String) = Guide.now(store.channels.first { it.baseId == id })?.title
        kotlinx.coroutines.runBlocking { Guide.load(ctx); Guide.load(ctx) }
        assertEquals("each once, and only the countries on the list", listOf("il", "sy", "lb", "fr"), asked)
        assertEquals("نشرة الأخبار", now("SyriaTV.sy")); assertEquals("חדשות", now("Kan11.il")); assertNull(now("X.lb"))
        assertEquals("a country without a guide is not a fault, one that does not answer is", "HTTP 503", Guide.lastError)
        // Without a connection the saved copies serve
        Guide.forget(); Guide.fetch = { throw java.io.IOException("offline") }
        File(ctx.filesDir, "guide-sy.json").setLastModified(from - 10 * hour)
        kotlinx.coroutines.runBlocking { Guide.load(ctx) }
        assertEquals("نشرة الأخبار", now("SyriaTV.sy"))
        assertEquals("https://github.com/shachar-elk/bambi-files/releases/download/guide/guide-sy.json.gz", Guide.url("sy"))
    }

    @Test fun secondClock() {
        store.welcome = ""
        val noon = 1_768_474_800_000L // 15 January 2026, 13:00 in Israel
        assertNull("at home there is one clock", Programme.clockThere(ctx, "il", noon))
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
        assertEquals("12:00", Programme.clock(noon)); assertTrue(Programme.clockThere(ctx, "il", noon)!!.endsWith("13:00"))
        assertTrue("no summer time in Syria", Programme.clockThere(ctx, "sy", noon)!!.endsWith("14:00"))
        assertNull(Programme.clockThere(ctx, "fr", noon)); assertNull("several times", Programme.clockThere(ctx, "us", noon)); assertNull(Programme.clockThere(ctx, "", noon))
        ActivityScenario.launch(HomeActivity::class.java).onActivity { a -> idle(); assertEquals(View.VISIBLE, a.findViewById<View>(R.id.clockThere).visibility); shot(a.window.decorView, "home_berlin")
            val b = a.findViewById<View>(R.id.settings); assertTrue("nothing is pushed off the screen", b.left >= 48 && b.width > 0 && b.layout()) }
        ActivityScenario.launch(GuideActivity::class.java).onActivity { a ->
            val rows = a.findViewById<RecyclerView>(R.id.programmes); waitFor("rows") { rows.childCount > 1 }
            shot(a.window.decorView, "guide_berlin"); assertEquals(View.VISIBLE, rows.getChildAt(0).findViewById<View>(R.id.there).visibility)
        }
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Jerusalem"))
        ActivityScenario.launch(HomeActivity::class.java).onActivity { a -> idle(); assertEquals(View.GONE, a.findViewById<View>(R.id.clockThere).visibility) }
    }

    @Test fun everyScreenInArabic() {
        Lang.choose(ctx, Lang.ARABIC)
        fun check(v: View, name: String, vararg allowed: String) { shot(v, name); assertEquals(name, emptyList<String>(), texts(v).filter { t -> t.any { it in 'א'..'ת' } && t !in allowed }) }
        val language = "שפה · اللغة · Language: العربية"
        assertEquals("لبنان", Menu.country("lb").title(ctx))
        ActivityScenario.launch(CountriesActivity::class.java).onActivity { a -> val l = a.findViewById<RecyclerView>(R.id.countries); waitFor("list") { l.focusedChild != null }; check(a.window.decorView, "ar_countries"); l.press("sy"); check(menu(), "ar_countries_menu"); dialog().dismiss() }
        store.welcome = "update"
        ActivityScenario.launch(HomeActivity::class.java).onActivity { a ->
            waitFor("notice") { dialog()?.isShowing == true }; check(menu(), "ar_notice"); dialog().dismiss()
            check(a.window.decorView, "ar_home")
            a.findViewById<RecyclerView>(R.id.grid).getChildAt(0).performLongClick(); idle(); check(menu(), "ar_channel_menu"); dialog().dismiss()
            a.findViewById<View>(R.id.settings).performClick(); idle(); check(menu(), "ar_settings", language); dialog().dismiss()
        }
        ActivityScenario.launch<PlayerActivity>(Intent(ctx, PlayerActivity::class.java).putExtra(PlayerActivity.ID, "Channel13.il@SD")).onActivity { a ->
            waitFor("guide") { a.findViewById<View>(R.id.bannerGuide).visibility == View.VISIBLE }; check(a.window.decorView, "ar_player")
            a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)); check(a.window.decorView, "ar_top")
            a.findViewById<View>(R.id.playPause).performClick(); check(a.window.decorView, "ar_controls")
        }
        ActivityScenario.launch(GuideActivity::class.java).onActivity { a -> waitFor("rows") { a.findViewById<RecyclerView>(R.id.programmes).childCount > 1 }; check(a.window.decorView, "ar_guide") }
        ActivityScenario.launch(SearchActivity::class.java).onActivity { a -> idle(); check(a.window.decorView, "ar_search") }
        ActivityScenario.launch(AddActivity::class.java).onActivity { a -> waitFor("channels") { a.findViewById<RecyclerView>(R.id.channels).childCount > 0 }; check(a.window.decorView, "ar_add") }
        ActivityScenario.launch(LockActivity::class.java).onActivity { a -> check(a.window.decorView, "ar_lock", "עברית  ·  English") }
        assertEquals("the same word", Search.fold("إذاعة"), Search.fold("اذاعه"))
    }
}
