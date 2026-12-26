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

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "iw-w960dp-h540dp-land-television-xhdpi-dpad") // a TV that is itself set to Hebrew
class LanguageTest {
    private val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val hebrew = 'א'..'ת'

    @Before fun setUp() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        Store(ctx).welcome = ""; HomeActivity.SPLASH_MS = 0; HomeActivity.skipOpening = false; Access.url = ""
        guide("Evening news")
    }
    @After fun back() = Lang.choose(ctx, Lang.HEBREW)

    /** With English titles, any Hebrew left on a screen is the app's own. */
    private fun guide(title: String) {
        Guide.forget()
        val hour = 3_600_000L; val from = System.currentTimeMillis() / hour * hour
        val rows = List(48) { """[${(from + it * hour) / 1000},${(from + (it + 1) * hour) / 1000},"$title","About it."]""" }
        Guide.fetch = { """{"channels":{${Hebrew.live.joinToString(",") { "\"$it\":$rows" }}}}""" }
    }

    private fun idle(ms: Long = 300) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    private fun waitFor(what: String, ok: () -> Boolean) { repeat(100) { idle(50); if (ok()) return; Thread.sleep(20) }; fail("timed out: $what") }
    private fun texts(v: View): List<String> = when {
        v.visibility != View.VISIBLE -> emptyList()
        v is ViewGroup -> (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }
        v is TextView -> listOf(v.text.toString(), v.hint?.toString().orEmpty())
        else -> emptyList()
    }
    private fun check(v: View, name: String, vararg allowed: String) {
        idle()
        val b = Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b)); File("build/shots").mkdirs(); File("build/shots/$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertEquals(name, emptyList<String>(), texts(v).filter { t -> t.any { it in hebrew } && t !in allowed })
    }
    private fun dialog() = ShadowDialog.getLatestDialog()
    private fun pick(text: String) {
        val m = dialog().findViewById<ViewGroup>(R.id.menu)
        (0 until m.childCount).map { m.getChildAt(it) as TextView }.first { text in it.text }.performClick(); idle()
    }

    @Test fun switchesAndBack() {
        val s = ActivityScenario.launch(HomeActivity::class.java)
        val title = { var t = ""; s.onActivity { a -> idle(); t = a.findViewById<TextView>(R.id.title).text.toString(); assertEquals(if (Lang.english) View.LAYOUT_DIRECTION_LTR else View.LAYOUT_DIRECTION_RTL, a.findViewById<View>(R.id.search).layoutDirection) }; t }
        assertEquals("שידורים חיים", title())
        s.onActivity { a -> a.findViewById<View>(R.id.settings).performClick(); idle(); check(dialog().findViewById(R.id.menu), "he_settings", *texts(dialog().findViewById(R.id.menu)).toTypedArray()); pick("Language"); pick("English") }
        assertEquals("Live TV", title())
        assertTrue("kept for the next start", ctx.getSharedPreferences("bambi", 0).getString("language", "") == "en")
        // A screen that was open below the one where the language was changed
        s.moveToState(androidx.lifecycle.Lifecycle.State.CREATED); Lang.choose(ctx, Lang.HEBREW); s.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        assertEquals("שידורים חיים", title())
        assertEquals("לבנון", Menu.country("lb").title(ctx))
    }

    @Test fun everyScreenInEnglish() {
        Lang.choose(ctx, Lang.ENGLISH)
        assertEquals("Lebanon", Menu.country("lb").title(ctx))
        ActivityScenario.launch(HomeActivity::class.java).onActivity { a ->
            val grid = a.findViewById<RecyclerView>(R.id.grid)
            waitFor("cards") { grid.focusedChild != null }
            check(a.window.decorView, "en_home")
            grid.focusedChild.performLongClick(); idle(); check(dialog().findViewById(R.id.menu), "en_channel_menu"); dialog().dismiss()
            a.findViewById<View>(R.id.settings).performClick(); idle(); check(dialog().findViewById(R.id.menu), "en_settings", "שפה · اللغة · Language: English")
            pick("Still watching"); check(dialog().findViewById(R.id.menu), "en_watching"); dialog().dismiss()
        }
        ActivityScenario.launch<PlayerActivity>(Intent(ctx, PlayerActivity::class.java).putExtra(PlayerActivity.ID, "Channel13.il@SD")).onActivity { a ->
            fun key(k: Int) { a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, k)); a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, k)); idle(100) }
            waitFor("guide") { a.findViewById<View>(R.id.bannerGuide).visibility == View.VISIBLE }
            check(a.window.decorView, "en_player")
            key(KeyEvent.KEYCODE_DPAD_UP); check(a.window.decorView, "en_top"); key(KeyEvent.KEYCODE_DPAD_DOWN)
            val icons = a.findViewById<View>(R.id.icons)
            key(KeyEvent.KEYCODE_DPAD_DOWN); waitFor("icons") { (icons as RecyclerView).focusedChild != null }; check(a.window.decorView, "en_icons")
            assertEquals("still on the right", 1920, icons.right); key(KeyEvent.KEYCODE_DPAD_LEFT)
            key(KeyEvent.KEYCODE_DPAD_LEFT); val rows = a.findViewById<RecyclerView>(R.id.programmes)
            waitFor("schedule") { rows.focusedChild != null }; check(a.window.decorView, "en_schedule")
            assertEquals("still on the left", 0, a.findViewById<View>(R.id.schedule).left); key(KeyEvent.KEYCODE_DPAD_RIGHT)
            a.findViewById<View>(R.id.playPause).performClick(); check(a.window.decorView, "en_controls")
            a.findViewById<View>(R.id.picture).performClick(); check(dialog().findViewById(R.id.menu), "en_picture"); dialog().dismiss()
        }
        ActivityScenario.launch(GuideActivity::class.java).onActivity { a ->
            val rows = a.findViewById<RecyclerView>(R.id.programmes); val list = a.findViewById<RecyclerView>(R.id.channels)
            waitFor("programmes") { rows.childCount > 1 && list.focusedChild != null }
            check(a.window.decorView, "en_guide")
            fun press(d: Int) { a.window.decorView.findFocus()?.focusSearch(d)?.requestFocus(d); idle(400) }
            press(View.FOCUS_RIGHT); assertNotNull("programmes are to the right", rows.focusedChild)
            repeat(3) { press(View.FOCUS_DOWN) }; press(View.FOCUS_LEFT)
            assertEquals("back on the same channel", 0, list.getChildAdapterPosition(list.focusedChild))
            rows.getChildAt(1).performClick(); idle(); check(dialog().findViewById(R.id.menu), "en_reminder"); dialog().dismiss()
        }
        ActivityScenario.launch(SearchActivity::class.java).onActivity { a ->
            idle(); check(a.window.decorView, "en_search", "אבג")
            a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_K)); check(a.window.decorView, "en_found", "אבג")
            assertTrue(a.findViewById<RecyclerView>(R.id.results).adapter!!.itemCount > 0)
        }
        ActivityScenario.launch(AddActivity::class.java).onActivity { a ->
            waitFor("channels") { a.findViewById<RecyclerView>(R.id.channels).childCount > 0 }; check(a.window.decorView, "en_add")
        }
        val lock = ActivityScenario.launch(LockActivity::class.java)
        lock.onActivity { a -> check(a.window.decorView, "en_lock", "עברית  ·  العربية"); a.findViewById<View>(R.id.language).performClick(); idle(); pick("עברית") }
        lock.onActivity { a -> idle(); assertFalse(Lang.english); assertEquals("קוד גישה", a.findViewById<TextView>(R.id.title).text.toString()); check(a.window.decorView, "he_lock", *texts(a.window.decorView).toTypedArray()) }
    }

    @Test fun hebrewTitlesInEnglish() {
        Lang.choose(ctx, Lang.ENGLISH); guide("ארץ נהדרת")
        ActivityScenario.launch<PlayerActivity>(Intent(ctx, PlayerActivity::class.java).putExtra(PlayerActivity.ID, "Channel13.il@SD")).onActivity { a ->
            waitFor("guide") { a.findViewById<View>(R.id.bannerGuide).visibility == View.VISIBLE }
            val now = a.findViewById<TextView>(R.id.bannerNow)
            assertEquals("the line reads from the left", 1, now.layout.getParagraphDirection(0))
            check(a.window.decorView, "en_hebrew_titles", *texts(a.window.decorView).toTypedArray())
        }
    }

    @Test fun updateNotes() {
        val json = """{"versionCode":99,"versionName":"9","notes":"חדש","notesEn":"New","sha256":"x"}"""
        assertEquals("חדש", Updater.parse(json).notes)
        Lang.choose(ctx, Lang.ENGLISH); assertEquals("New", Updater.parse(json).notes)
        assertEquals("חדש", Updater.parse(json.replace(""""notesEn":"New",""", "")).notes)
    }
}
