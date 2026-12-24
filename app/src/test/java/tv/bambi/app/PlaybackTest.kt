package tv.bambi.app

import android.content.Intent
import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.media3.ui.PlayerView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** Plays a real HLS stream from BAMBI_TEST_STREAM (decoding itself is simulated); skipped when it is not set. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class PlaybackTest {
    @get:Rule val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.forAllSupportedMimeTypes()
    private val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()

    private fun open(url: String, check: (PlayerActivity, (String, () -> Boolean) -> Unit) -> Unit) {
        val c = Channel("t", "Test", url)
        ActivityScenario.launch<PlayerActivity>(
            Intent(ctx, PlayerActivity::class.java).putExtra(PlayerActivity.PREVIEW, c.toJson().toString())
        ).onActivity { a ->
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

    @Test fun deadChannelShowsHebrewMessage() {
        val stream = System.getenv("BAMBI_TEST_STREAM"); assumeTrue(stream != null)
        open(stream!!.replace("live", "missing")) { a, waitFor ->
            waitFor("message") { "לא זמין כרגע" in a.findViewById<TextView>(R.id.statusText).text }
            assertEquals(View.GONE, a.findViewById<View>(R.id.spinner).visibility)
        }
    }
}
