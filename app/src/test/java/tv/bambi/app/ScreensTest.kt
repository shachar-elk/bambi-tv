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
        s.move("X.fr@SD", 0)
        val number = menu(Section.SPORTS)[0].also { assertEquals("X.fr@SD", it.id) }.number
        s.refresh(listOf(x.copy(url = "http://new")))
        assertEquals("http://new", menu(Section.SPORTS)[0].url)
        assertEquals(number, menu(Section.SPORTS)[0].number)
        s.moveToSection("X.fr@SD", Section.LIVE)
        assertEquals("X.fr@SD", menu(Section.LIVE).last().id)
        s.remove("X.fr@SD")
        assertEquals(total, s.channels.size)
        s.channels = emptyList()
        assertEquals(0, s.channels.size)
    }

    @Test fun home() {
        ActivityScenario.launch(HomeActivity::class.java).onActivity { a ->
            val grid = a.findViewById<RecyclerView>(R.id.grid)
            waitFor("card focus") { grid.focusedChild != null }
            assertEquals(0, grid.getChildAdapterPosition(grid.focusedChild))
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
            fun key(k: Int) = a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, k))
            fun name() = a.findViewById<TextView>(R.id.bannerName).text.toString().removePrefix("\u200F")
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("כאן 11", name())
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
        }
    }
}
