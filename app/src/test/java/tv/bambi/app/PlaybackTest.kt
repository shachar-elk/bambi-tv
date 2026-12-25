package tv.bambi.app

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.TextView
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.media3.ui.PlayerView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

/** Plays a real HLS stream from BAMBI_TEST_STREAM (decoding itself is simulated); skipped when it is not set. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class PlaybackTest {
    @get:Rule val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.forAllSupportedMimeTypes()
    private val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()

    @Before fun noCode() { Access.url = "" }

    private fun open(url: String, check: (PlayerActivity, (String, () -> Boolean) -> Unit) -> Unit) =
        open(Intent(ctx, PlayerActivity::class.java).putExtra(PlayerActivity.PREVIEW, Channel("t", "Test", url).toJson().toString()), check)

    private fun open(intent: Intent, check: (PlayerActivity, (String, () -> Boolean) -> Unit) -> Unit) {
        ActivityScenario.launch<PlayerActivity>(intent).onActivity { a ->
            check(a) { what, ok ->
                val end = System.currentTimeMillis() + 15_000
                while (!ok()) {
                    val p = a.findViewById<PlayerView>(R.id.video).player
                    if (System.currentTimeMillis() > end) fail("$what; audio=${(p as? ExoPlayer)?.audioDecoderCounters?.renderedOutputBufferCount} playing=${p?.isPlaying} state=${p?.playbackState} error=${p?.playerError}")
                    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20)); Thread.sleep(20)
                }
            }
        }
    }

    @Test fun playsLiveStream() {
        val stream = System.getenv("BAMBI_TEST_STREAM"); assumeTrue(stream != null)
        open(stream!!) { a, waitFor ->
            val video = a.findViewById<PlayerView>(R.id.video)
            waitFor("ready") { video.player?.playbackState == Player.STATE_READY }
            // Audio buffers, because there is no screen surface here for video frames to land on, and
            // not currentPosition, which in a live stream is relative to a window that moves along
            fun audio() = (video.player as ExoPlayer).audioDecoderCounters?.let { it.ensureUpdated(); it.renderedOutputBufferCount } ?: 0
            val start = audio()
            waitFor("keeps playing") { audio() > start + 200 }
            assertTrue(video.player!!.isPlaying)
            println("audio buffers played: ${audio()}")
            assertEquals(View.GONE, a.findViewById<View>(R.id.status).visibility)
            assertTrue(video.player!!.isCurrentMediaItemLive)
            println("tracks: " + video.player!!.currentTracks.groups.map { it.getTrackFormat(0).sampleMimeType })
        }
    }

    private fun PlayerActivity.press(k: Int, repeats: Int = 0) {
        for (r in 0..repeats) dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, k, r))
        dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, k))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)) // lets a newly shown button get its place
    }

    private fun PlayerActivity.shot(name: String) {
        val v = window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        File("build/shots").mkdirs()
        File("build/shots/$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    private fun PlayerActivity.text(id: Int) = findViewById<TextView>(id).text.toString()

    @Test fun pausesAndGoesBack() {
        val stream = System.getenv("BAMBI_TEST_STREAM"); assumeTrue(stream != null)
        val now = System.currentTimeMillis() / 1000
        Guide.forget()
        Guide.fetch = { """{"channels":{"t":[[${now - 1800},${now - 150},"חדשות הבוקר","מה קרה הלילה."],[${now - 150},${now + 3000},"ארץ נהדרת - פרק 7","מערכונים על מה שקרה השבוע."]]}}""" }
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        open(stream!!) { a, waitFor ->
            val p = { a.findViewById<PlayerView>(R.id.video).player!! }
            waitFor("ready") { p().isPlaying }
            assertTrue("reach ${TimeShift.reach(p())}", TimeShift.reach(p()) in 240_000..300_000)
            assertEquals(0, TimeShift.behind(p()) / TimeShift.LIVE_MS)

            a.press(KeyEvent.KEYCODE_DPAD_CENTER, repeats = 3)
            assertEquals(View.VISIBLE, a.findViewById<View>(R.id.controls).visibility)
            assertTrue("the long press itself must not pause", p().playWhenReady)
            assertTrue(a.findViewById<View>(R.id.playPause).isFocused)
            assertTrue(a.text(R.id.shiftReach), "4 דקות" in a.text(R.id.shiftReach))
            a.press(KeyEvent.KEYCODE_DPAD_CENTER)
            waitFor("paused") { !p().playWhenReady && a.text(R.id.playPause) == "המשך" }
            a.press(KeyEvent.KEYCODE_DPAD_CENTER)
            waitFor("resumed") { p().isPlaying }

            a.findViewById<View>(R.id.skipBack).performClick()
            a.findViewById<View>(R.id.skipBack).performClick()
            waitFor("a minute back") { p().isPlaying && TimeShift.behind(p()) in 50_000..75_000 && a.text(R.id.shiftNow).contains("-1:") }
            val end = System.currentTimeMillis() + 5_000
            while (System.currentTimeMillis() < end) waitFor("stays a minute back") { TimeShift.behind(p()) in 50_000..75_000 }

            a.shot("shift")
            val row = a.findViewById<View>(R.id.picture)
            assertTrue("all buttons fit", row.right <= (row.parent as View).width && a.findViewById<View>(R.id.toStart).left >= 0)
            fun pick(text: String) {
                val rows = org.robolectric.shadows.ShadowDialog.getLatestDialog().findViewById<android.view.ViewGroup>(R.id.menu)
                (0 until rows.childCount).map { rows.getChildAt(it) as TextView }.first { text in it.text }.performClick()
            }
            row.performClick(); pick("גודל"); pick("הגדלה")
            assertEquals(androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM, a.findViewById<PlayerView>(R.id.video).resizeMode)
            row.performClick(); pick("איכות"); pick("עד 180")
            assertEquals(180, p().trackSelectionParameters.maxVideoHeight)
            waitFor("still plays") { p().isPlaying }
            a.findViewById<View>(R.id.toStart).performClick()
            waitFor("start of the programme") { p().isPlaying && TimeShift.behind(p()) in 140_000..175_000 }

            repeat(20) { a.findViewById<View>(R.id.skipBack).performClick() }
            waitFor("stops at the oldest part") { p().isPlaying && TimeShift.behind(p()) in 230_000..300_000 }
            a.press(KeyEvent.KEYCODE_DPAD_UP)
            waitFor("lag stays on screen") { a.findViewById<View>(R.id.shift).visibility == View.VISIBLE && "-4:" in a.text(R.id.shift) }
            assertNull("the start of the earlier programme is not kept", a.findViewById<View>(R.id.toStart).takeIf { it.alpha == 1f })
            a.shot("shift_hidden")
            a.press(KeyEvent.KEYCODE_DPAD_CENTER)
            assertEquals("OK while behind opens the controls", View.VISIBLE, a.findViewById<View>(R.id.controls).visibility)
            a.findViewById<View>(R.id.toLive).performClick()
            waitFor("live again") { p().isPlaying && a.text(R.id.shiftNow) == "שידור חי" }
        }
    }

    /** Choosing the channel that is on, on a screen over the picture, must not interrupt it. */
    @Test fun keepsPlayingUnderOtherScreens() {
        val stream = System.getenv("BAMBI_TEST_STREAM"); assumeTrue(stream != null)
        Store(ctx).let { it.channels = it.channels.take(3).mapIndexed { n, c -> if (n == 0) c.copy(url = stream!!) else c } }
        open(Intent(ctx, PlayerActivity::class.java).putExtra(PlayerActivity.ID, Store(ctx).channels.first().id)) { a, waitFor ->
            val p = { a.findViewById<PlayerView>(R.id.video).player }
            waitFor("plays") { p()?.isPlaying == true }
            val before = p()
            val id = Store(a).channels.first { a.isWatching(it) }.id
            a.onBackPressedDispatcher.onBackPressed()
            assertFalse("back leaves the channel on", a.isFinishing)
            val i = org.robolectric.Shadows.shadowOf(a).nextStartedActivity
            assertEquals(".HomeOver", i.component!!.shortClassName)
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().callActivityOnPause(a)
            waitFor("still plays while another screen is on top") { p()?.isPlaying == true }
            fun choose(id: String) = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(a, android.content.Intent(a, PlayerActivity::class.java).putExtra(PlayerActivity.ID, id))
            choose(id)
            assertSame("the same channel goes on without a break", before, p())
            choose(Store(a).channels.first { it.id != id }.id)
            assertNotSame("another one replaces it", before, p()); assertFalse(a.isWatching(Store(a).channels.first { it.id == id }))
        }
    }

    /** A pause longer than what the channel keeps continues from the live broadcast. */
    @Test fun pauseThatIsTooLongReturnsToLive() {
        val stream = System.getenv("BAMBI_TEST_STREAM"); assumeTrue(stream != null)
        open(stream!!.replace("long", "short")) { a, waitFor ->
            val p = { a.findViewById<PlayerView>(R.id.video).player!! }
            waitFor("ready") { p().isPlaying }
            a.press(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            assertFalse(p().playWhenReady)
            assertTrue(a.text(R.id.shiftReach), "לא שומר" in a.text(R.id.shiftReach))
            // Skipping loading for a while is what a pause beyond the buffer amounts to
            Thread.sleep(35_000)
            a.press(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            waitFor("plays near live") { p().isPlaying && TimeShift.behind(p()) < TimeShift.LIVE_MS }
            assertEquals(View.GONE, a.findViewById<View>(R.id.status).visibility)
        }
    }

    @Test fun deadChannelShowsHebrewMessage() {
        val stream = System.getenv("BAMBI_TEST_STREAM"); assumeTrue(stream != null)
        open(stream!!.replace("live", "missing")) { a, waitFor ->
            waitFor("message") { "לא זמין כרגע" in a.findViewById<TextView>(R.id.statusText).text }
            assertEquals(View.GONE, a.findViewById<View>(R.id.spinner).visibility)
        }
    }
}
