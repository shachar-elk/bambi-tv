package tv.bambi.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.IOException
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "iw-w960dp-h540dp-land-television-xhdpi-dpad")
class RadioTest {
    private val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val store = Store(ctx)
    private val base = System.getenv("BAMBI_TEST_STREAM")?.substringBefore("/long") ?: "http://127.0.0.1:9"
    private val real = Radio.fetch

    private fun rows(c: String, vararg names: String) = "\"$c\":[" + names.mapIndexed { i, n -> """["$c$i","$n","$base/${if (n == "שבורה") "broken" else "radio"}","","pop,news",""]""" }.joinToString(",") + "]"

    @Before fun setUp() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        HomeActivity.SPLASH_MS = 0; HomeActivity.skipOpening = false; Access.url = ""; store.welcome = ""
        PlayerActivity.HOUR_MS = 3_600_000
        Guide.forget(); Guide.fetch = { throw IOException("offline") }
        Radio.forget()
        Radio.fetch = { """{"updated":1,"countries":{${rows("sy", "صوت الشباب")},${rows("il", "גלגלצ", "כאן 88", "שבורה")},${rows("de", *Array(40) { "Radio $it" })}}}""" }
    }
    @After fun back() { Lang.choose(ctx, Lang.HEBREW); Radio.fetch = real; Radio.forget() }

    private fun idle(ms: Long = 300) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    private fun waitFor(what: String, ok: () -> Boolean) { repeat(400) { idle(50); if (ok()) return; Thread.sleep(30) }; fail("timed out: $what") }
    private fun shot(v: View, name: String) {
        idle()
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b)); File("build/shots").mkdirs(); File("build/shots/$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun RadioActivity.press(k: Int) { dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, k)); dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, k)); idle(100) }
    private fun RadioActivity.names(id: Int) = findViewById<RecyclerView>(id).let { l -> (0 until l.childCount).map { i -> l.getChildAt(i).let { it as? TextView ?: it.findViewById(R.id.name) }.text.toString().replace("\u200F", "") } }
    private fun RadioActivity.focused() = window.decorView.findFocus()?.let { it as? TextView ?: it.findViewById(R.id.name) }?.text?.toString().orEmpty()
    private fun RadioActivity.says() = findViewById<TextView>(R.id.playing).text.toString()
    private fun RadioActivity.keepsOn() = window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0
    private fun open(test: (RadioActivity) -> Unit) { ActivityScenario.launch(RadioActivity::class.java).use { s -> s.onActivity { a -> waitFor("stations") { a.names(R.id.stations).isNotEmpty() }; idle(); test(a) } } }

    @Test fun stationsByCountryAndFavourites() = open { a ->
        assertEquals(listOf("גלגלצ", "כאן 88", "שבורה"), a.names(R.id.stations))
        val places = a.names(R.id.countries)
        assertEquals("favourites, the viewer's country, then only those that have stations", listOf("מועדפים", "ישראל", "גרמניה", "סוריה"), places.map { it.substringAfter("  ") })
        assertTrue(a.focused(), "גלגלצ" in a.focused())
        assertEquals("פופ · חדשות", a.findViewById<RecyclerView>(R.id.stations).getChildAt(0).findViewById<TextView>(R.id.sub).text.toString())
        shot(a.window.decorView, "radio")
        a.findViewById<RecyclerView>(R.id.countries).getChildAt(2).performClick(); idle()
        assertTrue(a.names(R.id.stations).size > 5 && a.focused() == "Radio 0")
        a.findViewById<RecyclerView>(R.id.stations).getChildAt(1).performLongClick(); idle()
        assertEquals(listOf("Radio 1"), store.radioFavourites.map { it.name })
        assertEquals("de", store.radioFavourites[0].country)
        a.window.decorView.findFocus().let { it.focusSearch(View.FOCUS_RIGHT)?.requestFocus() }; idle()
        assertTrue("back on the open country: ${a.focused()}", "גרמניה" in a.focused())
        // Search is over all countries
        a.findViewById<EditText>(R.id.search).apply { requestFocus(); setText("כאן") }; idle()
        assertEquals(listOf("כאן 88"), a.names(R.id.stations))
        a.onBackPressedDispatcher.onBackPressed(); idle()
        assertFalse(a.isFinishing); assertEquals("Radio 0", a.names(R.id.stations)[0])
        a.findViewById<RecyclerView>(R.id.countries).getChildAt(0).performClick(); idle()
        a.findViewById<RecyclerView>(R.id.stations).getChildAt(0).performLongClick(); idle()
        assertTrue(store.radioFavourites.isEmpty()); assertTrue("מועדפים" in a.focused())
        assertTrue("לחיצה ארוכה" in a.findViewById<TextView>(R.id.message).text)
    }

    @Test fun playsAndGoesDark() {
        assumeTrue(System.getenv("BAMBI_TEST_STREAM") != null)
        open { a ->
            val list = a.findViewById<RecyclerView>(R.id.stations)
            assertFalse(a.keepsOn())
            list.getChildAt(0).performClick()
            waitFor("the song: ${a.says()}") { "Jerusalem of Gold" in a.says() }
            assertTrue(a.says(), "גלגלצ" in a.says()); assertTrue(a.keepsOn())
            shot(a.window.decorView, "radio-playing")
            val dark = a.findViewById<View>(R.id.dark)
            idle(RadioActivity.DARK_MS)
            assertTrue(dark.isShown); shot(a.window.decorView, "radio-dark")
            a.press(KeyEvent.KEYCODE_DPAD_CENTER)
            assertFalse(dark.isShown); assertTrue("the key only lights up", "גלגלצ" in a.says())
            a.press(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE); idle()
            assertTrue(a.says(), "מושהה" in a.says())
            a.press(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            waitFor("plays again: ${a.says()}") { "Jerusalem" in a.says() || "מתנגן" in a.says() }
            list.getChildAt(0).performClick(); idle()
            assertTrue("a second press stops", "אישור על תחנה" in a.says()); assertFalse(a.keepsOn())
            list.getChildAt(2).performClick()
            waitFor("says that it is not available: ${a.says()}") { "לא זמינה" in a.says() }
        }
    }

    @Test fun stopsWhenNobodyListens() = open { a ->
        assumeTrue(System.getenv("BAMBI_TEST_STREAM") != null)
        PlayerActivity.HOUR_MS = 30_000; store.askAfterHours = 4
        a.findViewById<RecyclerView>(R.id.stations).getChildAt(0).performClick()
        idle(125_000)
        assertTrue(a.says(), "עצרנו את הרדיו" in a.says()); assertFalse(a.keepsOn()); assertFalse(a.findViewById<View>(R.id.dark).isShown)
    }

    @Test fun savedCopyServesOffline() = kotlinx.coroutines.runBlocking {
        assertEquals(setOf("sy", "il", "de"), Radio.load(ctx).keys)
        Radio.forget(); Radio.fetch = { throw IOException("offline") }
        File(ctx.filesDir, "radio.json").setLastModified(1)
        assertEquals("כאן 88", Radio.load(ctx).getValue("il")[1].name)
        assertNull(Radio.read("<html>"))
    }

    /** The stations actually published for the app; needs network. */
    @Test fun publishedStations() {
        val all = Radio.read(real())!!
        println("published: ${all.size} countries, ${all.values.sumOf { it.size }} stations; il: " + all["il"]!!.take(20).map { it.name })
        assertTrue(all.size > 100 && all["il"]!!.size > 10)
    }

    /** The menu has one more button now; all of it must fit in every language. */
    @Test fun topMenuFits() {
        for (l in Lang.names.keys) {
            Lang.choose(ctx, l)
            ActivityScenario.launch(HomeActivity::class.java).use { s -> s.onActivity { a ->
                idle(500)
                val row = a.findViewById<View>(R.id.settings).parent as View
                for (id in listOf(R.id.search, R.id.favourites, R.id.guide, R.id.radio, R.id.add, R.id.settings)) a.findViewById<TextView>(id).let {
                    assertTrue("$l ${it.text} ${it.left}..${it.right} of ${row.width}", it.left >= 96 && it.right <= row.width - 96 && it.layout.lineCount == 1 && it.layout.getLineWidth(0) <= it.width - it.paddingLeft - it.paddingRight + 1)
                }
                shot(a.window.decorView, "top-$l")
            } }
        }
    }
}
