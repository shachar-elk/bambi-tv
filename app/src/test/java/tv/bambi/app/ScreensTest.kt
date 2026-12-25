package tv.bambi.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

/** Opens the real screens at TV size. Needs network: reads the live playlists. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "en-w960dp-h540dp-land-television-xhdpi-dpad")
class ScreensTest {
    private val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()

    /** Hourly programmes around now. */
    @Before fun guide() {
        Guide.forget()
        val hour = 3_600_000L
        val from = System.currentTimeMillis() / hour * hour
        val titles = listOf("חדשות הערב", "ארץ נהדרת - פרק 7", "הכוכב הבא", "סרט: אבא גנוב", "חדשות לילה")
        val rows = List(48) { titles[it % titles.size] }.mapIndexed { i, t ->
            """[${(from + i * hour) / 1000},${(from + (i + 1) * hour) / 1000},"$t","תקציר התוכנית: שני שוטרים בתל אביב מגלים שהתיק הישן ביותר בתחנה קשור למשפחה שלהם."]"""
        }
        val ids = Hebrew.live + "KanEducational.il"
        Guide.fetch = { """{"channels":{${ids.joinToString(",") { "\"$it\":$rows" }}}}""" }
    }

    // Remote control, not touch: otherwise nothing can take focus
    @Before fun remoteControl() = InstrumentationRegistry.getInstrumentation().setInTouchMode(false)

    private fun waitFor(what: String, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + 40_000
        while (System.currentTimeMillis() < end) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
            if (ok()) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500)); return }
            Thread.sleep(50)
        }
        fail("timed out: $what")
    }

    private fun shot(v: View, name: String) {
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        val f = File("build/shots/$name.png"); f.parentFile!!.mkdirs()
        f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    @Test fun storeKeepsNumbersAndOrder() {
        val s = Store(ctx)
        fun menu(x: Section) = s.channels.filter { it.section == x }
        val total = s.channels.size
        assertEquals(listOf(11, 12, 13, 14, 15), menu(Section.LIVE).take(5).map { it.number })
        Section.entries.forEach { x -> println("${x.title}: " + menu(x).joinToString { "${it.number} ${it.displayName}" }); assertTrue(menu(x).isNotEmpty()) }
        assertEquals("numbers are unique", total, s.channels.map { it.number }.toSet().size)
        val x = Channel("X.fr@SD", "X", "http://x", groups = listOf("Sports"))
        s.add(x); s.add(x)
        assertEquals(total + 1, s.channels.size)
        val france = Menu.country("fr")
        assertTrue("not among the Israeli sports channels", Menu.of(Section.SPORTS).channels(s).none { it.id == x.id })
        s.add(Channel("Y.fr@SD", "Y", "http://y"))
        s.move("Y.fr@SD", 0)
        assertEquals(listOf("Y.fr@SD", "X.fr@SD"), france.channels(s).map { it.id })
        s.remove("Y.fr@SD")
        val number = france.channels(s)[0].number
        s.refresh(listOf(x.copy(url = "http://new")))
        assertEquals("http://new", france.channels(s)[0].url)
        assertEquals(number, france.channels(s)[0].number)
        s.moveToSection("X.fr@SD", Section.LIVE)
        assertEquals("X.fr@SD", menu(Section.LIVE).last().id)
        assertEquals(Menu.LIVE, s.channels.first { it.id == x.id }.menu)
        assertTrue(s.toggleFavourite(x.id)); assertTrue(s.toggleFavourite("Kan11.il@SD"))
        s.moveFavourite("Kan11.il@SD", 0)
        assertEquals(listOf("Kan11.il@SD", x.id), s.favourites.map { it.id })
        assertTrue("a favourite stays in its menu", menu(Section.LIVE).any { it.id == "Kan11.il@SD" })
        // Added from Lebanon's list although it is registered in the Emirates
        val z = Channel("Z.ae@SD", "Z", "http://z", addedFrom = "lb")
        assertEquals("לבנון", Channel.fromJson(z.toJson()).menu.title(ctx))
        assertEquals(Menu.country("ae"), z.copy(addedFrom = "").menu)
        s.remove("X.fr@SD")
        assertEquals(listOf("Kan11.il@SD"), s.favourites.map { it.id })
        assertEquals(total, s.channels.size)
        s.channels = emptyList()
        assertEquals(0, s.channels.size)
    }

    @Test fun home() {
        ActivityScenario.launch(HomeActivity::class.java).onActivity { a ->
            val grid = a.findViewById<RecyclerView>(R.id.grid)
            waitFor("card focus") { grid.focusedChild != null }
            assertEquals(0, grid.getChildAdapterPosition(grid.focusedChild))
            waitFor("guide on card") { grid.getChildAt(0).findViewById<TextView>(R.id.now).text == "חדשות הערב" }
            assertEquals(View.LAYOUT_DIRECTION_RTL, grid.layoutDirection)
            // First channel must be on the right
            assertTrue(grid.getChildAt(0).left > grid.getChildAt(1).left)
            shot(a.window.decorView, "home")
            grid.focusedChild.performLongClick()
            waitFor("menu") { org.robolectric.shadows.ShadowDialog.getLatestDialog()?.isShowing == true }
            shot(org.robolectric.shadows.ShadowDialog.getLatestDialog().findViewById(R.id.menu), "menu")
            org.robolectric.shadows.ShadowDialog.getLatestDialog().dismiss()
            val kids = a.findViewById<android.view.ViewGroup>(R.id.menus).getChildAt(1)
            kids.performClick()
            waitFor("kids menu") { grid.focusedChild != null && a.findViewById<TextView>(R.id.title).text == "ילדים" }
            shot(a.window.decorView, "kids")
            a.onBackPressedDispatcher.onBackPressed()
            waitFor("back to menu tile") { kids.isFocused }
            shot(a.window.decorView, "home_menus")
        }
    }

    @Test fun countriesAndFavourites() {
        val s = Store(ctx)
        for (i in 1..12) s.add(Channel("F$i.fr@SD", "Chaîne $i", "http://f$i", groups = listOf(if (i % 3 == 0) "Sports" else "News")))
        for (i in 1..2) s.add(Channel("L$i.lb@SD", "Lebanon $i", "http://l$i", groups = listOf("News")))
        for (c in listOf("us", "uk", "de", "gr", "ae")) s.add(Channel("Q.$c@SD", "Q", "http://$c"))
        ActivityScenario.launch(HomeActivity::class.java).onActivity { a ->
            val grid = a.findViewById<RecyclerView>(R.id.grid)
            val countries = a.findViewById<RecyclerView>(R.id.countries)
            val title = { a.findViewById<TextView>(R.id.title).text.toString() }
            fun menuItem(text: String) {
                val d = org.robolectric.shadows.ShadowDialog.getLatestDialog()
                val rows = d.findViewById<android.view.ViewGroup>(R.id.menu)
                (0 until rows.childCount).map { rows.getChildAt(it) as TextView }.first { text in it.text }.performClick()
            }
            waitFor("home") { grid.focusedChild != null && countries.childCount > 1 }
            waitFor("guide on card") { grid.getChildAt(0).findViewById<TextView>(R.id.now).text == "חדשות הערב" }
            shot(a.window.decorView, "home_countries")
            assertTrue("both rows of live channels fit", grid.getChildAt(9).bottom <= grid.height)
            assertEquals("צרפת", countries.getChildAt(0).findViewById<TextView>(R.id.name).text)
            // The remote reaches the countries and goes along them
            repeat(3) { press(a, View.FOCUS_DOWN) }
            assertNotNull("down reaches the countries", countries.focusedChild)
            repeat(8) { press(a, View.FOCUS_LEFT) }
            assertEquals(6, countries.getChildAdapterPosition(countries.focusedChild))
            repeat(8) { press(a, View.FOCUS_RIGHT) }

            countries.findViewHolderForAdapterPosition(0)!!.itemView.performClick()
            waitFor("france") { title() == "צרפת" && grid.focusedChild != null }
            assertEquals(12, grid.adapter!!.itemCount)
            val topics = a.findViewById<RecyclerView>(R.id.topics)
            waitFor("topics") { topics.childCount == 3 }
            topics.getChildAt(2).performClick()
            waitFor("sports only") { grid.adapter!!.itemCount == 4 && grid.childCount == 4 }
            shot(a.window.decorView, "country")
            grid.getChildAt(0).performLongClick(); menuItem("להוסיף למועדפים")
            waitFor("star") { "★" in grid.getChildAt(0).findViewById<TextView>(R.id.number).text }
            a.onBackPressedDispatcher.onBackPressed()
            waitFor("back on the country") { countries.focusedChild != null && title() == "שידורים חיים" }

            grid.getChildAt(1).performLongClick()
            waitFor("menu laid out") { org.robolectric.shadows.ShadowDialog.getLatestDialog().findViewById<View>(R.id.menu).height > 0 }
            shot(org.robolectric.shadows.ShadowDialog.getLatestDialog().findViewById(R.id.menu), "menu_long")
            menuItem("להוסיף למועדפים")
            a.findViewById<View>(R.id.favourites).performClick()
            waitFor("favourites") { title() == "מועדפים" && grid.childCount == 2 && grid.focusedChild != null }
            grid.getChildAt(1).performLongClick(); menuItem("למקום הראשון")
            waitFor("order") { "קשת 12" in grid.getChildAt(0).findViewById<TextView>(R.id.name).text }
            shot(a.window.decorView, "favourites")
            a.onBackPressedDispatcher.onBackPressed()
            waitFor("back on the button") { a.findViewById<View>(R.id.favourites).isFocused }

            // Removing a country's last channel removes its tile
            Store(ctx).channels.filter { it.menu.isCountry }.drop(1).forEach { Store(ctx).remove(it.id) }
            countries.findViewHolderForAdapterPosition(0)!!.itemView.performClick()
            waitFor("one left") { title() == "צרפת" && grid.childCount == 1 }
            grid.getChildAt(0).performLongClick(); menuItem("להסיר מהרשימה")
            waitFor("home again") { title() == "שידורים חיים" && countries.visibility == View.GONE && grid.focusedChild != null }
        }
    }

    @Test fun zappingStaysInFavourites() {
        val s = Store(ctx)
        for (id in listOf("Now14.il@SD", "Baby.il@SD", "Kan11.il@SD")) { assertTrue(id, s.contains(id)); s.toggleFavourite(id) }
        ActivityScenario.launch<PlayerActivity>(
            android.content.Intent(ctx, PlayerActivity::class.java).putExtra(PlayerActivity.ID, "Now14.il@SD").putExtra(PlayerActivity.FAVOURITES, true)
        ).onActivity { a ->
            fun key(k: Int) { a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, k)); a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, k)) }
            fun id() = Store(ctx).lastId
            shadowOf(Looper.getMainLooper()).idle()
            key(KeyEvent.KEYCODE_DPAD_UP); assertEquals("Baby.il@SD", id())
            key(KeyEvent.KEYCODE_DPAD_UP); assertEquals("Kan11.il@SD", id())
            key(KeyEvent.KEYCODE_DPAD_UP); assertEquals("Now14.il@SD", id())
            a.findViewById<View>(R.id.favourite).performClick()
            assertFalse(Store(ctx).isFavourite("Now14.il@SD"))
            key(KeyEvent.KEYCODE_DPAD_DOWN); key(KeyEvent.KEYCODE_DPAD_DOWN); // the first one closes the buttons
            assertEquals("off the favourites, back to the usual menu", "Channel13.il@SD", id())
        }
    }

    @Test fun addFromAnotherCountryAndSearch() {
        ActivityScenario.launch(AddActivity::class.java).onActivity { a ->
            val list = a.findViewById<RecyclerView>(R.id.channels)
            val countries = a.findViewById<RecyclerView>(R.id.countries)
            waitFor("israel") { list.childCount > 0 }
            shot(a.window.decorView, "add_il")
            Store(ctx).channels.let { l -> Store(ctx).channels = l.take(3) }
            countries.getChildAt(3).performClick() // France
            waitFor("france") { list.focusedChild != null }
            val before = Store(ctx).channels.size
            list.focusedChild.performClick()
            waitFor("added") { list.focusedChild?.findViewById<TextView>(R.id.mark)?.text?.contains("ברשימה") == true }
            assertEquals(before + 1, Store(ctx).channels.size)
            shot(a.window.decorView, "add_fr")
            val search = a.findViewById<EditText>(R.id.search)
            search.requestFocus()
            search.setText("BBC News")
            waitFor("search") { (list.adapter!!.itemCount > 0) && list.childCount > 0 }
            shot(a.window.decorView, "search")
            search.setText("קשת")
            waitFor("hebrew search") { list.childCount > 0 && list.getChildAt(0).findViewById<TextView>(R.id.name).text.toString() == "\u200Fקשת 12" }
        }
    }

    @Test fun player() {
        ActivityScenario.launch<PlayerActivity>(
            android.content.Intent(ctx, PlayerActivity::class.java).putExtra(PlayerActivity.ID, "Kan11.il@SD")
        ).onActivity { a ->
            fun key(k: Int) { a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, k)); a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, k)) }
            fun name() = a.findViewById<TextView>(R.id.bannerName).text.toString().removePrefix("\u200F")
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("כאן 11", name())
            waitFor("banner guide") { a.findViewById<View>(R.id.bannerGuide).visibility == View.VISIBLE }
            assertTrue("ארץ נהדרת" in a.findViewById<TextView>(R.id.bannerNext).text)
            shot(a.window.decorView, "player")
            key(KeyEvent.KEYCODE_DPAD_UP); assertEquals("קשת 12", name())
            key(KeyEvent.KEYCODE_DPAD_DOWN); key(KeyEvent.KEYCODE_DPAD_DOWN); assertEquals("ערוץ 9 (רוסית)", name())
            key(KeyEvent.KEYCODE_1); key(KeyEvent.KEYCODE_4)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            shot(a.window.decorView, "digits")
            key(KeyEvent.KEYCODE_DPAD_CENTER); assertEquals("עכשיו 14", name())
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            val list = a.findViewById<RecyclerView>(R.id.list)
            waitFor("list") { list.focusedChild != null }
            assertEquals(3, list.getChildAdapterPosition(list.focusedChild))
            shot(a.window.decorView, "list")
            a.onBackPressedDispatcher.onBackPressed()
            assertEquals(View.GONE, list.visibility)
            assertFalse(a.isFinishing)
            key(KeyEvent.KEYCODE_DPAD_RIGHT); assertEquals("ערוץ 9 (רוסית)", name())
            key(KeyEvent.KEYCODE_DPAD_RIGHT); assertEquals("עכשיו 14", name())
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            val schedule = a.findViewById<RecyclerView>(R.id.programmes)
            waitFor("schedule") { schedule.focusedChild != null }
            shot(a.window.decorView, "schedule")
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            assertEquals(View.GONE, a.findViewById<View>(R.id.schedule).visibility)
            assertEquals("עכשיו 14", name())
        }
    }

    @Test fun guideScreen() {
        ActivityScenario.launch(GuideActivity::class.java).onActivity { a ->
            val rows = a.findViewById<RecyclerView>(R.id.programmes)
            val channels = a.findViewById<RecyclerView>(R.id.channels)
            waitFor("programmes") { rows.childCount > 0 && channels.focusedChild != null }
            assertTrue("עכשיו" in rows.getChildAt(0).findViewById<TextView>(R.id.name).text)
            shot(a.window.decorView, "guide")
            channels.getChildAt(1).requestFocus()
            waitFor("next channel") { a.findViewById<TextView>(R.id.title).text.contains("קשת 12") && rows.childCount > 0 }
        }
    }

    /** Presses an arrow the way Android does: the focused view looks for the next one. */
    private fun press(a: android.app.Activity, direction: Int) {
        a.window.decorView.findFocus()?.focusSearch(direction)?.requestFocus(direction)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
    }

    @Test fun scrollingTheGuideStaysOnTheChannel() {
        ActivityScenario.launch(GuideActivity::class.java).onActivity { a ->
            val rows = a.findViewById<RecyclerView>(R.id.programmes)
            val channels = a.findViewById<RecyclerView>(R.id.channels)
            val title = a.findViewById<TextView>(R.id.title)
            waitFor("programmes") { rows.childCount > 0 && channels.focusedChild != null }
            press(a, View.FOCUS_DOWN); press(a, View.FOCUS_DOWN)
            waitFor("channel 13") { "רשת 13" in title.text && rows.childCount > 0 }
            press(a, View.FOCUS_LEFT)
            assertNotNull(rows.focusedChild)
            repeat(80) { press(a, View.FOCUS_DOWN); assertTrue("down $it: ${title.text}", "רשת 13" in title.text && rows.focusedChild != null) }
            assertEquals(rows.adapter!!.itemCount - 1, rows.getChildAdapterPosition(rows.focusedChild))
            repeat(rows.adapter!!.itemCount - 1) { press(a, View.FOCUS_UP); assertTrue("up $it: ${title.text}", "רשת 13" in title.text && rows.focusedChild != null) }
            press(a, View.FOCUS_UP)
            val tomorrow = a.findViewById<TextView>(R.id.tomorrow)
            assertTrue("up from the first row reaches the day buttons", tomorrow.isFocused || a.findViewById<View>(R.id.today).isFocused)
            tomorrow.requestFocus(); tomorrow.performClick()
            waitFor("jump to tomorrow") { rows.focusedChild?.findViewById<TextView>(R.id.time)?.text == "5:00" }
            val day = rows.focusedChild.findViewById<TextView>(R.id.day)
            assertEquals(View.VISIBLE, day.visibility); assertEquals(tomorrow.text, day.text)
            shot(a.window.decorView, "tomorrow")
            repeat(3) { press(a, View.FOCUS_DOWN) }
            press(a, View.FOCUS_RIGHT)
            assertTrue("back on the same channel: ${title.text}", "רשת 13" in title.text)
            assertNotNull("right goes back to the channels", channels.focusedChild)
        }
    }

    @Test fun scrollingChannelsToAddStaysInTheList() {
        ActivityScenario.launch(AddActivity::class.java).onActivity { a ->
            val list = a.findViewById<RecyclerView>(R.id.channels)
            waitFor("israel") { list.childCount > 0 }
            list.focusItem(0)
            waitFor("focus") { list.focusedChild != null }
            repeat(60) { press(a, View.FOCUS_DOWN); assertNotNull("down $it", list.focusedChild) }
            repeat(60) { press(a, View.FOCUS_UP) }
            assertNull("up from the first row leaves the list", list.focusedChild)
        }
    }

    @Test fun guideExplainsFailureAndRecoversSavedCopy() {
        val good = Guide.fetch
        Guide.fetch = { throw java.io.IOException("HTTP 503") }
        ActivityScenario.launch(GuideActivity::class.java).onActivity { a ->
            waitFor("explanation") { "HTTP 503" in a.findViewById<TextView>(R.id.message).text }
        }
        Guide.forget(); Guide.fetch = good
        kotlinx.coroutines.runBlocking { Guide.load(ctx) }
        val saved = File(ctx.filesDir, "guide.json"); saved.setLastModified(0)
        Guide.forget(); Guide.fetch = { throw java.io.IOException("offline") }
        kotlinx.coroutines.runBlocking { Guide.load(ctx) }
        assertNotNull(Guide.now(Store(ctx).channels.first()))
    }
}
