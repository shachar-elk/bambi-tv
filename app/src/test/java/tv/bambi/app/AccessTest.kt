package tv.bambi.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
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

/** The access code. The last test talks to the real site code when BAMBI_TEST_SITE and BAMBI_TEST_CODE are set. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "en-w960dp-h540dp-land-television-xhdpi-dpad")
class AccessTest {
    private val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val prefs get() = ctx.getSharedPreferences("access", Context.MODE_PRIVATE)
    private val real = Access.send
    private val updates = Updater.base
    private var reply: (Map<String, String>) -> String = { throw IOException("offline") }
    private val asked = mutableListOf<Map<String, String>>()

    @Before fun start() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        Store(ApplicationProvider.getApplicationContext()).welcome = ""; HomeActivity.SPLASH_MS = 0; HomeActivity.skipOpening = false
        Guide.forget(); Guide.fetch = { """{"channels":{}}""" }
        Access.forget()
        Access.url = "https://example.invalid/"
        Access.send = { synchronized(asked) { asked += it }; JSONObject(reply(it)) }
    }
    @After fun end() { Access.forget(); Access.url = ""; Access.send = real; Updater.base = updates }

    private fun says(status: String, more: String = "") = """{"app":"bambi","status":"$status"$more}"""
    private fun waitFor(what: String, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + 15_000
        while (!ok()) {
            if (System.currentTimeMillis() > end) fail("timed out: $what")
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50)); Thread.sleep(10)
        }
    }
    /** Jumps ahead, instead of living through every second in between. */
    private fun later(d: Duration) { org.robolectric.shadows.ShadowSystemClock.advanceBy(d); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(1)) }
    private fun started() = shadowOf(ctx).nextStartedActivity?.component?.shortClassName
    private fun shot(v: View, name: String) {
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); v.draw(Canvas(b))
        File("build/shots").mkdirs(); File("build/shots/$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }
    private fun LockActivity.text(id: Int) = findViewById<TextView>(id).text.toString()
    private fun LockActivity.type(code: String) = code.forEach { onKeyDown(KeyEvent.KEYCODE_0 + (it - '0'), KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_0 + (it - '0'))) }
    private fun allowed(okAgo: Long = 0) = prefs.edit().putString("token", "T").putLong("okAt", System.currentTimeMillis() - okAgo).commit()

    @Test fun everyScreenAsksForTheCodeFirst() {
        for (c in listOf(HomeActivity::class.java, GuideActivity::class.java, SearchActivity::class.java, AddActivity::class.java)) {
            ActivityScenario.launch(c).use { assertEquals(c.simpleName, ".LockActivity", started()) }
            while (started() != null) Unit
        }
    }

    @Test fun typesTheCodeOnce() {
        ActivityScenario.launch(LockActivity::class.java).onActivity { a ->
            waitFor("focus on the middle key") { (a.window.decorView.findFocus() as? TextView)?.text == "5" }
            a.type("123")
            shot(a.window.decorView, "lock")
            a.onKeyDown(KeyEvent.KEYCODE_DEL, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
            assertEquals("12––  ––––", a.text(R.id.code))
            // No connection: the code stays, and one button tries again
            a.type("345678"); waitFor("offline") { "אין תשובה" in a.text(R.id.message) }
            assertEquals("1234  5678", a.text(R.id.code))
            assertTrue(a.findViewById<View>(R.id.again).isFocused)
            shot(a.window.decorView, "lock_offline")
            reply = { "<html>not ours</html>".also { throw IOException("HTTP 403") } }
            a.findViewById<View>(R.id.again).performClick(); waitFor("reason shown") { "HTTP 403" in a.text(R.id.message) }
            reply = { says("wrong") }
            a.findViewById<View>(R.id.again).performClick(); waitFor("wrong") { "לא נכון" in a.text(R.id.message) }
            assertEquals("––––  ––––", a.text(R.id.code))
            reply = { says("wait", ",\"seconds\":800") }; a.type("11111111"); waitFor("wait") { "14 דקות" in a.text(R.id.message) }
            reply = { says("full") }; a.type("11111111"); waitFor("full") { "המותר" in a.text(R.id.message) }
            assertEquals(Access.State.NEW, Access.state(ctx))
            while (started() != null) Unit
            reply = { says("ok", ",\"token\":\"T1\"") }; a.type("12345678"); waitFor("in") { Access.state(ctx) == Access.State.OPEN }
            waitFor("home") { started() == ".HomeActivity" }
        }
        val sent = asked.last()
        assertEquals("12345678", sent["code"]); assertTrue(sent["device"]!!.matches(Regex("[0-9a-f]{32}"))); assertEquals(BuildConfig.VERSION_NAME, sent["version"])
        // From now on nothing is asked of the viewer
        ActivityScenario.launch(HomeActivity::class.java).use { waitFor("settled") { true }; assertNull(started()) }
    }

    @Test fun turningOffStopsTheAppAndTurningOnOpensIt() {
        allowed()
        reply = { says("blocked") }
        ActivityScenario.launch(GuideActivity::class.java).use {
            waitFor("sent to the code screen") { started() == ".LockActivity" }
        }
        assertEquals("T", asked.last()["token"])
        assertEquals(Access.State.BLOCKED, Access.state(ctx))
        while (started() != null) Unit
        ActivityScenario.launch(LockActivity::class.java).onActivity { a ->
            waitFor("explained") { a.text(R.id.title) == "הגישה בוטלה" }
            shot(a.window.decorView, "lock_blocked")
            reply = { says("ok") }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(61))
            waitFor("opens by itself") { started() == ".HomeActivity" }
        }
        assertEquals(Access.State.OPEN, Access.state(ctx))
    }

    @Test fun checksAgainWhileTheAppIsOpen() {
        allowed()
        reply = { says("ok") }
        ActivityScenario.launch(GuideActivity::class.java).onActivity {
            waitFor("first check") { asked.size == 1 }
            reply = { says("unknown") }
            later(Duration.ofHours(23))
            assertEquals("not more than once a day", 1, asked.size)
            later(Duration.ofMinutes(80))
            waitFor("code replaced or deleted") { Access.state(ctx) == Access.State.NEW }
            waitFor("code screen") { started() == ".LockActivity" }
        }
    }

    @Test fun asksAtEveryOpening() {
        allowed()
        reply = { says("ok") }
        ActivityScenario.launch(GuideActivity::class.java).use { s ->
            fun idle(d: Duration) = shadowOf(Looper.getMainLooper()).idleFor(d)
            waitFor("opened") { asked.size == 1 }
            s.moveToState(androidx.lifecycle.Lifecycle.State.CREATED); idle(Duration.ofMinutes(2))
            s.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED); idle(Duration.ofSeconds(5)); Thread.sleep(50)
            assertEquals("a short break is the same opening", 1, asked.size)
            s.moveToState(androidx.lifecycle.Lifecycle.State.CREATED); later(Duration.ofMinutes(30))
            assertEquals("nothing while closed", 1, asked.size)
            s.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
            waitFor("opened again") { asked.size == 2 }
            // No answer: tried again within the hour, not a day later
            reply = { throw IOException("offline") }
            s.moveToState(androidx.lifecycle.Lifecycle.State.CREATED); later(Duration.ofMinutes(30)); s.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
            waitFor("opened without a connection") { asked.size == 3 }
            repeat(25) { idle(Duration.ofMillis(10)); Thread.sleep(20) } // the failure has to arrive before the clock jumps
            later(Duration.ofMinutes(50)); assertEquals(3, asked.size)
            later(Duration.ofMinutes(30)); waitFor("tried again") { asked.size == 4 }
        }
    }

    @Test fun sevenDaysWithoutTheSite() {
        val day = 24 * 3_600_000L
        allowed(okAgo = 6 * day)
        for (bad in listOf<(Map<String, String>) -> String>({ throw IOException("offline") }, { says("error") }, { says("setup") }, { """{"status":"blocked"}""" })) {
            reply = bad
            val e = runBlocking { runCatching { Access.check(ctx) } }.exceptionOrNull()
            assertTrue("$e", e is IOException)
            assertEquals(Access.State.OPEN, Access.state(ctx))
        }
        allowed(okAgo = 8 * day)
        assertEquals(Access.State.STALE, Access.state(ctx))
        ActivityScenario.launch(LockActivity::class.java).onActivity { a ->
            waitFor("explained") { "שבוע" in a.text(R.id.message) }
            assertFalse(a.findViewById<View>(R.id.keys).isVisible)
            assertTrue(a.findViewById<View>(R.id.again).isFocused)
            shot(a.window.decorView, "lock_stale")
            reply = { says("ok") }
            a.findViewById<View>(R.id.again).performClick()
            waitFor("opens") { started() == ".HomeActivity" }
        }
    }

    @Test fun codeScreenComesAfterTheOpening() {
        HomeActivity.SPLASH_MS = 3_000
        ActivityScenario.launch(HomeActivity::class.java).onActivity { a ->
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
            assertNull("the animation is not cut", started())
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
            assertEquals(".LockActivity", started())
            assertTrue(a.isOpening)
        }
    }

    @Test fun talksToTheRealSite() {
        val site = System.getenv("BAMBI_TEST_SITE"); val code = System.getenv("BAMBI_TEST_CODE"); assumeTrue(site != null && code != null)
        Access.send = real
        Access.url = "$site/moved/api.php" // redirected, like "www"
        // The download reports to the main thread, so that one has to stay free
        val all = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).async {
            assertEquals("wrong", Access.activate(ctx, "00000000").status)
            assertEquals("ok", Access.activate(ctx, code!!).status)
            assertEquals(Access.State.OPEN, Access.state(ctx))
            Access.check(ctx); assertEquals(Access.State.OPEN, Access.state(ctx))
            // An update: locked by tools/release.py, opened with the key the site gives
            Updater.base = "$site/app"
            val u = Updater.check()!!
            assertEquals("99.0", u.name)
            var percent = 0
            assertEquals("pretend apk ".repeat(20_000), Updater.download(ctx, u) { percent = it }.readText())
            assertEquals(100, percent)
            prefs.edit().putString("token", "stranger").commit()
            assertTrue("no key without access", runCatching { Updater.download(ctx, u) {} }.exceptionOrNull() is IOException)
            // The real published file, through the same steps
            val opened = File("../files.key")
            if (opened.exists()) {
                Access.send = { JSONObject().put("app", "bambi").put("status", "ok").put("key", opened.readText().trim()) }
                Updater.base = updates
                val began = System.currentTimeMillis()
                val apk = Updater.download(ctx, Updater.parse(Repo.download("$updates/version.json"))) {}
                println("DBG published update: ${apk.length()} bytes in ${System.currentTimeMillis() - began} ms")
                assertTrue(apk.length() > 5_000_000)
                Access.send = real
            }
            Access.url = "$site/away"
            assertTrue(runCatching { Access.check(ctx) }.exceptionOrNull() is IOException)
        }
        waitFor("all answers") { all.isCompleted }
        runBlocking { all.await() }
    }
}
