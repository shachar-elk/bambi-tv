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
    @Before fun remoteControl() { InstrumentationRegistry.getInstrumentation().setInTouchMode(false); Store(ctx).welcome = ""; HomeActivity.SPLASH_MS = 0; HomeActivity.skipOpening = false; Access.url = ""; PlayerActivity.HOUR_MS = 3_600_000 }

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

    /** A topic or country on the home page, when it is on the screen. */
    private fun tile(grid: RecyclerView, name: String): View? = (0 until grid.childCount).map(grid::getChildAt)
        .firstOrNull { it.findViewById<View>(R.id.count) != null && it.findViewById<TextView>(R.id.name).text.toString() == name }

    private fun focusedName(grid: RecyclerView) = grid.focusedChild?.findViewById<TextView>(R.id.name)?.text?.toString()

    private fun menuItem(text: String) {
        val rows = org.robolectric.shadows.ShadowDialog.getLatestDialog().findViewById<android.view.ViewGroup>(R.id.menu)
        (0 until rows.childCount).map { rows.getChildAt(it) as TextView }.first { text in it.text }.performClick()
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
            tile(grid, "ילדים")!!.performClick()
            waitFor("kids menu") { grid.focusedChild != null && a.findViewById<TextView>(R.id.title).text == "ילדים" }
            shot(a.window.decorView, "kids")
            a.onBackPressedDispatcher.onBackPressed()
            waitFor("back to menu tile") { tile(grid, "ילדים")?.isFocused == true }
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
            val title = { a.findViewById<TextView>(R.id.title).text.toString() }
            waitFor("home") { grid.focusedChild != null && tile(grid, "ילדים") != null }
            waitFor("guide on card") { grid.getChildAt(0).findViewById<TextView>(R.id.now).text == "חדשות הערב" }
            shot(a.window.decorView, "home_countries")
            assertEquals("adding countries does not shrink the channels", (140 * a.resources.displayMetrics.density).toInt(), grid.getChildAt(0).height)
            // Down goes channels, channels, topics, countries, more countries; never sideways off the screen
            repeat(3) { press(a, View.FOCUS_DOWN) }
            assertEquals("צרפת", focusedName(grid))
            press(a, View.FOCUS_DOWN)
            assertNotNull("second row of countries", focusedName(grid))
            assertNotEquals("צרפת", focusedName(grid))
            shot(a.window.decorView, "home_scrolled")
            repeat(4) { press(a, View.FOCUS_UP) }
            assertEquals("back on the first channel", 0, grid.getChildAdapterPosition(grid.focusedChild))
            repeat(3) { press(a, View.FOCUS_DOWN) }
            grid.focusedChild.performClick()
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
            waitFor("back on the country") { focusedName(grid) == "צרפת" && title() == "שידורים חיים" }
            grid.scrollToPosition(0)
            waitFor("top") { grid.findViewHolderForAdapterPosition(1) != null }

            grid.findViewHolderForAdapterPosition(1)!!.itemView.performLongClick()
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
            grid.scrollToPosition(grid.adapter!!.itemCount - 1)
            waitFor("country tile") { tile(grid, "צרפת") != null }
            tile(grid, "צרפת")!!.performClick()
            waitFor("one left") { title() == "צרפת" && grid.childCount == 1 }
            grid.getChildAt(0).performLongClick(); menuItem("להסיר מהרשימה")
            waitFor("home again") { title() == "שידורים חיים" && (0 until grid.adapter!!.itemCount).count() == Menu.LIVE.channels(Store(ctx)).size + 6 && grid.focusedChild != null }
        }
    }

    @Test fun searchesChannelsAndProgrammes() {
        ActivityScenario.launch(SearchActivity::class.java).onActivity { a ->
            val keys = a.findViewById<RecyclerView>(R.id.keys)
            val results = a.findViewById<RecyclerView>(R.id.results)
            fun type(k: String) = (0 until keys.childCount).map { keys.getChildAt(it) as TextView }.first { it.text.toString() == k }.performClick()
            fun text(row: View, id: Int) = row.findViewById<TextView>(id).text.toString().removePrefix("\u200F")
            waitFor("keyboard") { keys.focusedChild != null && Guide.known(Store(ctx).channels.first()).isNotEmpty() }
            "קשת".forEach { type(it.toString()) }
            waitFor("channel") { results.childCount > 0 && text(results.getChildAt(0), R.id.name) == "קשת 12" }
            repeat(3) { type("מחיקה") }
            "נהדרת".forEach { type(it.toString()) }
            waitFor("programmes") { results.childCount > 2 && "נהדרת" in text(results.getChildAt(2), R.id.name) }
            shot(a.window.decorView, "search_all")
            press(a, View.FOCUS_LEFT); repeat(8) { if (results.focusedChild == null) press(a, View.FOCUS_LEFT) }
            assertNotNull("the remote reaches the results", results.focusedChild)
            val i = (0 until results.childCount).first { "·" in text(results.getChildAt(it), R.id.sub) && "עד " !in text(results.getChildAt(it), R.id.sub) }
            results.getChildAt(i).performClick()
            menuItem("להזכיר לי")
            waitFor("marked") { text(results.getChildAt(i), R.id.mark) == "תזכורת" }
            assertEquals(1, Reminders.all(ctx).size)
            type("ABC"); waitFor("latin") { (keys.getChildAt(0) as TextView).text == "a" }
        }
        assertEquals("שלומ גוניור", Search.fold("שלום ג'וניור"))
    }

    @Test fun remindsAndSwitchesChannel() {
        val now = System.currentTimeMillis()
        val c = Store(ctx).channels.first { it.id == "Keshet12.il@SD" }
        Reminders.toggle(ctx, c, Programme(now + 3_600_000, now + 7_200_000, "מאוחר יותר", ""))
        ActivityScenario.launch(HomeActivity::class.java).onActivity { a ->
            fun dialog() = org.robolectric.shadows.ShadowDialog.getLatestDialog()
            repeat(5) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5)) }
            assertNull("too early", dialog())
            Reminders.toggle(ctx, c, Programme(now + 150_000, now + 3_600_000, "ארץ נהדרת", ""))
            waitFor("reminder") { dialog()?.isShowing == true }
            assertEquals("ארץ נהדרת", dialog().findViewById<TextView>(R.id.title).text)
            waitFor("laid out") { dialog().findViewById<View>(R.id.menu).height > 0 }
            shot(dialog().findViewById(R.id.menu), "reminder")
            assertEquals("shown once", 1, Reminders.all(ctx).size)
            menuItem("לעבור לערוץ")
            assertEquals("Keshet12.il@SD", shadowOf(a).nextStartedActivity.getStringExtra(PlayerActivity.ID))
        }
    }

    @Test fun openingAnimation() {
        HomeActivity.SPLASH_MS = 3_000
        fun find(v: View): SplashView? = v as? SplashView ?: (v as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { find(g.getChildAt(it)) } }
        ActivityScenario.launch(HomeActivity::class.java).onActivity { a ->
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))
            val splash = find(a.window.decorView)!!
            for (t in listOf(0.4f, 0.9f, 1.4f, 2.4f, 3.2f)) {
                val b = Bitmap.createBitmap(splash.width, splash.height, Bitmap.Config.ARGB_8888)
                splash.drawAt(Canvas(b), t)
                File("build/shots").mkdirs(); File("build/shots/splash_$t.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
            }
            waitFor("ends by itself") { find(a.window.decorView) == null && a.findViewById<RecyclerView>(R.id.grid).focusedChild != null }
        }
        ActivityScenario.launch(HomeActivity::class.java).onActivity { a ->
            Store(ctx).lastId = null
            assertNotNull(find(a.window.decorView))
            val menu = a.findViewById<TextView>(R.id.title).text.toString()
            for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) a.dispatchKeyEvent(KeyEvent(action, KeyEvent.KEYCODE_DPAD_CENTER))
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
            assertNull("a key skips it", find(a.window.decorView))
            assertNull("and does nothing else", shadowOf(a).nextStartedActivity)
            assertEquals(menu, a.findViewById<TextView>(R.id.title).text.toString())
        }
    }

    @Test fun asksWhetherSomeoneIsStillWatching() {
        PlayerActivity.HOUR_MS = 1_000 // so the default 4 hours are 4 seconds
        ActivityScenario.launch<PlayerActivity>(android.content.Intent(ctx, PlayerActivity::class.java).putExtra(PlayerActivity.ID, "Kan11.il@SD")).onActivity { a ->
            fun dialog() = org.robolectric.shadows.ShadowDialog.getLatestDialog()
            fun wait(s: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(s))
            fun key(k: Int) { a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, k)); a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, k)) }
            fun keepsScreenOn() = a.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0
            wait(3); key(KeyEvent.KEYCODE_INFO); wait(3)
            assertNull("a key press starts the count again", dialog())
            wait(2)
            assertEquals("עדיין צופה?", dialog().findViewById<TextView>(R.id.title).text)
            menuItem("כן")
            wait(1); assertFalse(dialog().isShowing); assertTrue(keepsScreenOn())
            wait(4); assertTrue("asks again", dialog().isShowing)
            wait(121)
            assertFalse(dialog().isShowing)
            assertNull(a.findViewById<androidx.media3.ui.PlayerView>(R.id.video).player)
            assertFalse("the TV may sleep", keepsScreenOn())
            wait(60)
            assertTrue("stays stopped", "עצרנו" in a.findViewById<TextView>(R.id.statusText).text)
            shot(a.window.decorView, "asleep")
            key(KeyEvent.KEYCODE_DPAD_UP)
            assertEquals("the key only wakes, it does not change the channel", "Kan11.il@SD", Store(ctx).lastId)
            assertTrue(keepsScreenOn())
            assertFalse("עצרנו" in a.findViewById<TextView>(R.id.statusText).text)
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
            key(KeyEvent.KEYCODE_CHANNEL_UP); assertEquals("Baby.il@SD", id())
            key(KeyEvent.KEYCODE_CHANNEL_UP); assertEquals("Kan11.il@SD", id())
            key(KeyEvent.KEYCODE_CHANNEL_UP); assertEquals("Now14.il@SD", id())
            a.findViewById<View>(R.id.favourite).performClick()
            assertFalse(Store(ctx).isFavourite("Now14.il@SD"))
            key(KeyEvent.KEYCODE_DPAD_DOWN); key(KeyEvent.KEYCODE_CHANNEL_DOWN) // the first one closes the buttons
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
            key(KeyEvent.KEYCODE_CHANNEL_UP); assertEquals("קשת 12", name())
            key(KeyEvent.KEYCODE_CHANNEL_DOWN); key(KeyEvent.KEYCODE_CHANNEL_DOWN); assertEquals("ערוץ 9 (רוסית)", name())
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

    @Test fun comesBackToTheCountryThatIsShown() {
        for (screen in listOf(AddActivity::class.java, AddOver::class.java)) ActivityScenario.launch(screen).onActivity { a ->
            val list = a.findViewById<RecyclerView>(R.id.countries); val channels = a.findViewById<RecyclerView>(R.id.channels)
            fun at() = list.focusedChild?.let(list::getChildAdapterPosition)
            waitFor("israel") { channels.childCount > 0 && list.focusedChild != null }
            repeat(2) { press(a, View.FOCUS_DOWN) }; assertEquals(2, at())
            list.focusedChild.performClick() // Britain
            waitFor("britain") { channels.focusedChild != null }
            press(a, View.FOCUS_LEFT); repeat(4) { press(a, View.FOCUS_DOWN) }
            repeat(2) { press(a, View.FOCUS_RIGHT) }
            assertEquals("from the channels", 2, at())
            // From the topics too
            a.findViewById<FlowLayout>(R.id.categories).getChildAt(0).requestFocus(); press(a, View.FOCUS_RIGHT)
            assertEquals("from the topics", 2, at())
            // And when the countries were scrolled on without choosing another
            repeat(25) { press(a, View.FOCUS_DOWN) }; assertEquals(27, at())
            press(a, View.FOCUS_LEFT); assertNotNull(channels.focusedChild)
            repeat(2) { press(a, View.FOCUS_RIGHT) }
            assertEquals("after scrolling away", 2, at())
        }
    }

    /** On a real TV every step of the scrolling stayed on the screen: whatever is there must be replaced, not painted over. */
    @Test fun nothingIsLeftOfAnEarlierFrame() {
        fun check(a: Screen, alpha: Int) {
            val list = a.findViewById<RecyclerView>(R.id.countries); waitFor("countries") { list.focusedChild != null }
            val v = a.window.decorView; var wiped = 0
            val content = a.findViewById<View>(android.R.id.content)
            repeat(12) { press(a, View.FOCUS_DOWN) }
            // An earlier frame, as bright as can be; without the window's own background, as on that TV
            val b = android.graphics.Bitmap.createBitmap(v.width, v.height, android.graphics.Bitmap.Config.ARGB_8888); b.eraseColor(android.graphics.Color.MAGENTA)
            content.draw(android.graphics.Canvas(b))
            for (x in 0 until b.width step 7) for (y in 0 until b.height step 7) b.getPixel(x, y).let { p ->
                if (android.graphics.Color.red(p) > 180 && android.graphics.Color.blue(p) > 180 && android.graphics.Color.green(p) < 90) wiped++ }
            assertEquals("pixels left over", 0, wiped)
            assertEquals(alpha, android.graphics.Color.alpha(b.getPixel(5, 5)))
        }
        ActivityScenario.launch(AddActivity::class.java).onActivity { check(it, 255) }
        ActivityScenario.launch(AddOver::class.java).onActivity { check(it, 166) }
    }

    @Test fun screensOverThePicture() {
        val app = shadowOf(ctx)
        for (c in listOf(HomeOver::class, GuideOver::class, SearchOver::class, AddOver::class)) {
            val info = ctx.packageManager.getActivityInfo(android.content.ComponentName(ctx, c.java), 0)
            val a = ctx.resources.newTheme().apply { applyStyle(info.theme, true) }.obtainStyledAttributes(intArrayOf(android.R.attr.windowIsTranslucent))
            assertTrue("${c.simpleName} keeps the player below on", a.getBoolean(0, false)); a.recycle()
            assertEquals("Android 8.0 crashes otherwise", android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, info.screenOrientation)
        }
        fun toPlayer(i: android.content.Intent?, id: String) {
            assertEquals(".PlayerActivity", i!!.component!!.shortClassName); assertEquals(id, i.getStringExtra(PlayerActivity.ID))
            val f = android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP
            assertEquals("reaches the player that is already open", f, i.flags and f)
        }
        Store(ctx).lastId = "Channel13.il@SD"
        // Back while watching, then the marked channel, another one, and back again
        ActivityScenario.launch<HomeOver>(android.content.Intent(ctx, HomeOver::class.java).putExtra(HomeActivity.MENU, Menu.LIVE.key).putExtra(HomeActivity.LEAVING, true)).onActivity { a ->
            val grid = a.findViewById<RecyclerView>(R.id.grid)
            waitFor("the playing channel is marked") { grid.focusedChild?.findViewById<TextView>(R.id.name)?.text?.contains("13") == true }
            shot(a.window.decorView, "home_over")
            grid.focusedChild.performClick(); toPlayer(app.nextStartedActivity, "Channel13.il@SD")
            a.findViewById<View>(R.id.guide).performClick()
            assertEquals(".GuideOver", app.nextStartedActivity.component!!.shortClassName); assertTrue("one screen over the picture at a time", a.isFinishing)
        }
        ActivityScenario.launch<HomeOver>(android.content.Intent(ctx, HomeOver::class.java).putExtra(HomeActivity.MENU, Menu.of(Section.KIDS).key).putExtra(HomeActivity.LEAVING, true)).onActivity { a ->
            a.onBackPressedDispatcher.onBackPressed(); assertFalse("first to the live channels", a.isFinishing)
            assertEquals("שידורים חיים", a.findViewById<TextView>(R.id.title).text)
            a.onBackPressedDispatcher.onBackPressed(); assertTrue(a.isFinishing)
        }
        ActivityScenario.launch<HomeOver>(android.content.Intent(ctx, HomeOver::class.java).putExtra(HomeActivity.MENU, Menu.FAVOURITES.key)).onActivity { a ->
            a.onBackPressedDispatcher.onBackPressed(); assertTrue("from the menu, back leads to the picture", a.isFinishing)
        }
        ActivityScenario.launch<GuideOver>(android.content.Intent(ctx, GuideOver::class.java).putExtra(PlayerActivity.ID, "Channel13.il@SD")).onActivity { a ->
            val list = a.findViewById<RecyclerView>(R.id.channels); waitFor("guide") { list.focusedChild != null && a.findViewById<RecyclerView>(R.id.programmes).childCount > 0 }
            shot(a.window.decorView, "guide_over"); list.focusedChild.performClick(); toPlayer(app.nextStartedActivity, "Channel13.il@SD")
        }
        ActivityScenario.launch(SearchOver::class.java).onActivity { a -> shadowOf(Looper.getMainLooper()).idle(); shot(a.window.decorView, "search_over") }
        ActivityScenario.launch(AddOver::class.java).onActivity { a ->
            val list = a.findViewById<RecyclerView>(R.id.channels); waitFor("channels") { list.childCount > 2 }
            shot(a.window.decorView, "add_over")
            assertEquals(listOf("כאן 11", "קשת 12", "רשת 13"), (0..2).map { list.getChildAt(it).findViewById<TextView>(R.id.name).text.toString().removePrefix("\u200F") })
            val topics = a.findViewById<android.view.ViewGroup>(R.id.categories)
            assertEquals("הכול", (topics.getChildAt(0) as TextView).text)
            for (i in 0 until topics.childCount) topics.getChildAt(i).let { v -> assertTrue("$i is whole", v.left >= 0 && v.right <= topics.width && v.bottom <= topics.height && (v as TextView).layout.getEllipsisCount(0) == 0) }
            val movies = (0 until topics.childCount).map { topics.getChildAt(it) as TextView }.first { it.text == "סרטים" }
            movies.performClick(); assertTrue(movies.isSelected); assertFalse(topics.getChildAt(0).isSelected)
            movies.requestFocus(); press(a, View.FOCUS_DOWN); repeat(3) { if (list.focusedChild == null) press(a, View.FOCUS_DOWN) }; assertNotNull("down reaches the channels", list.focusedChild)
        }
    }

    @Test fun iconsOverThePicture() {
        ActivityScenario.launch<PlayerActivity>(
            android.content.Intent(ctx, PlayerActivity::class.java).putExtra(PlayerActivity.ID, "Channel13.il@SD")
        ).onActivity { a ->
            fun key(k: Int) { a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, k)); a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, k)); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)) }
            val icons = a.findViewById<RecyclerView>(R.id.icons)
            fun open() = icons.visibility == View.VISIBLE
            fun at() = icons.focusedChild?.findViewById<TextView>(R.id.name)?.text?.toString()?.removePrefix("\u200F")
            fun labels() = (0 until icons.childCount).count { icons.getChildAt(it).findViewById<View>(R.id.label).visibility == View.VISIBLE }
            shadowOf(Looper.getMainLooper()).idle()
            key(KeyEvent.KEYCODE_DPAD_DOWN); assertTrue(open())
            waitFor("next channel") { at() == "עכשיו 14" }
            assertEquals("nothing changes before OK", "Channel13.il@SD", Store(ctx).lastId)
            assertEquals("only the focused one is named", 1, labels())
            assertEquals("the watched one is marked", "רשת 13", (0 until icons.childCount).map { icons.getChildAt(it) }.single { it.isSelected }.findViewById<TextView>(R.id.name).text.toString().removePrefix("\u200F"))
            shot(a.window.decorView, "icons")
            press(a, View.FOCUS_UP); press(a, View.FOCUS_UP); assertEquals("קשת 12", at()); assertEquals(1, labels())
            repeat(3) { key(KeyEvent.KEYCODE_DPAD_UP); press(a, View.FOCUS_UP) }; assertEquals("stays on the first", "כאן 11", at())
            repeat(30) { key(KeyEvent.KEYCODE_DPAD_DOWN); press(a, View.FOCUS_DOWN); assertNotNull("down $it", at()) }
            assertEquals("stays on the last", icons.adapter!!.itemCount - 1, icons.getChildAdapterPosition(icons.focusedChild))
            assertEquals("Channel13.il@SD", Store(ctx).lastId)
            a.onBackPressedDispatcher.onBackPressed(); assertFalse("back closes", open()); assertFalse(a.isFinishing)
            key(KeyEvent.KEYCODE_DPAD_DOWN); key(KeyEvent.KEYCODE_DPAD_LEFT); assertFalse("a sideways key closes", open())
            assertEquals(View.GONE, a.findViewById<View>(R.id.schedule).visibility)
            key(KeyEvent.KEYCODE_DPAD_DOWN); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(11)); assertFalse("closes by itself", open())
            key(KeyEvent.KEYCODE_DPAD_DOWN); waitFor("again") { at() == "עכשיו 14" }
            key(KeyEvent.KEYCODE_DPAD_CENTER); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))
            assertFalse(open()); assertEquals("down and OK move one on", "Now14.il@SD", Store(ctx).lastId)
            assertEquals("the OK does not open the list", View.GONE, a.findViewById<View>(R.id.list).visibility)
        }
    }

    @Test fun menuOverThePicture() {
        ActivityScenario.launch<PlayerActivity>(
            android.content.Intent(ctx, PlayerActivity::class.java).putExtra(PlayerActivity.ID, "Kan11.il@SD")
        ).onActivity { a ->
            fun key(k: Int) { a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, k)); a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, k)); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)) }
            fun started() = shadowOf(a).nextStartedActivity
            val top = a.findViewById<View>(R.id.top)
            fun open() = top.visibility == View.VISIBLE
            fun focused() = (a.window.decorView.findFocus() as? TextView)?.text?.toString()
            shadowOf(Looper.getMainLooper()).idle()
            key(KeyEvent.KEYCODE_DPAD_UP)
            assertTrue(open()); assertEquals("the channel stays", "Kan11.il@SD", Store(ctx).lastId)
            assertEquals("חיפוש", focused())
            shot(a.window.decorView, "top_menu")
            val seen = mutableListOf(focused()); repeat(6) { press(a, View.FOCUS_LEFT); seen += focused() }
            assertEquals(listOf("חיפוש", "★ מועדפים", "לוח שידורים", "רדיו", "הוספת ערוצים", "הגדרות", "הגדרות"), seen)
            key(KeyEvent.KEYCODE_DPAD_DOWN); assertFalse("down closes", open()); assertEquals("Kan11.il@SD", Store(ctx).lastId)
            key(KeyEvent.KEYCODE_DPAD_UP); a.onBackPressedDispatcher.onBackPressed(); assertFalse("back closes", open()); assertFalse(a.isFinishing)
            key(KeyEvent.KEYCODE_DPAD_UP); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(11)); assertFalse("closes by itself", open())
            key(KeyEvent.KEYCODE_DPAD_UP); key(KeyEvent.KEYCODE_CHANNEL_UP); assertFalse(open()); assertEquals("Keshet12.il@SD", Store(ctx).lastId)

            fun choose(id: Int) { key(KeyEvent.KEYCODE_DPAD_UP); a.findViewById<View>(id).performClick(); assertFalse(open()) }
            choose(R.id.search); assertEquals(".SearchOver", started().component!!.shortClassName)
            choose(R.id.radio); assertEquals("not over the picture, so that the channel stops", ".RadioActivity", started().component!!.shortClassName)
            choose(R.id.add); assertEquals(".AddOver", started().component!!.shortClassName)
            choose(R.id.guide); started().let { assertEquals(".GuideOver", it.component!!.shortClassName); assertEquals("Keshet12.il@SD", it.getStringExtra(PlayerActivity.ID)) }
            choose(R.id.favourites); started().let { assertEquals(".HomeOver", it.component!!.shortClassName); assertEquals(Menu.FAVOURITES.key, it.getStringExtra(HomeActivity.MENU)) }
            choose(R.id.settings); assertEquals("הגדרות", org.robolectric.shadows.ShadowDialog.getLatestDialog().findViewById<TextView>(R.id.title).text)
            assertNull("settings open over the picture", started())
            menuItem("במועדפים"); assertTrue(Store(ctx).startOnFavourites)
        }
        // Where the favourites button leads
        ActivityScenario.launch<HomeActivity>(android.content.Intent(ctx, HomeActivity::class.java).putExtra(HomeActivity.MENU, Menu.FAVOURITES.key)).onActivity { a ->
            waitFor("favourites") { a.findViewById<TextView>(R.id.title).text.toString() == Menu.FAVOURITES.title(a) }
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
