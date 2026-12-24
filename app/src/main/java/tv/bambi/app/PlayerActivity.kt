package tv.bambi.app

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import androidx.activity.addCallback
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONObject

@OptIn(UnstableApi::class)
class PlayerActivity : AppCompatActivity() {
    /** One way of playing the channel: an address, and the format to assume (null = detect). */
    private class Attempt(val channel: Channel, val mime: String?)

    private lateinit var store: Store
    private lateinit var video: PlayerView
    private lateinit var list: RecyclerView
    private lateinit var banner: View
    private lateinit var digits: TextView
    private lateinit var channels: List<Channel>
    /** The channels of the current menu: what up/down and the side list go through. */
    private val menu get() = channels.filter { it.section == current.section }
    private lateinit var current: Channel

    private var player: ExoPlayer? = null
    private var attempts = ArrayDeque<Attempt>()
    private var lookedForAlternatives = false
    private var search: Job? = null
    private val handler = Handler(Looper.getMainLooper())
    private val hideBanner = Runnable { banner.isVisible = false }
    private val stalled = Runnable { nextAttempt() }
    private val retry = Runnable { tune(current, quiet = true) }
    private val commitDigits = Runnable { jumpToNumber() }

    private val adapter = ListAdapter<Channel>(R.layout.row, { it.id }, { v, c ->
        bindLogo(v, c)
        v.findViewById<TextView>(R.id.name).apply { text = c.label; isSelected = c.id == current.id }
        v.findViewById<TextView>(R.id.sub).text = c.groups.joinToString(" · ", transform = Hebrew::category)
        v.findViewById<TextView>(R.id.mark).text = c.number.toString()
    }) { closeList(); if (it.id != current.id) tune(it) else showBanner() }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.player)
        store = Store(this)
        video = findViewById(R.id.video)
        list = findViewById(R.id.list)
        banner = findViewById(R.id.banner)
        digits = findViewById(R.id.digits)
        list.layoutManager = LinearLayoutManager(this)
        list.itemAnimator = null
        list.adapter = adapter
        findViewById<View>(R.id.root).setOnClickListener { openList() }

        val preview = intent.getStringExtra(PREVIEW)
        channels = if (preview != null) listOf(Channel.fromJson(JSONObject(preview))) else store.channels
        val id = state?.getString(ID) ?: intent.getStringExtra(ID)
        current = channels.firstOrNull { it.id == id } ?: channels.firstOrNull() ?: return finish()
        if (preview != null) findViewById<TextView>(R.id.bannerHint).text = "צפייה לניסיון  ·  חזרה: לרשימת הערוצים להוספה"

        onBackPressedDispatcher.addCallback(this) { if (list.isVisible) closeList() else finish() }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        if (::current.isInitialized) out.putString(ID, current.id)
    }

    override fun onStart() {
        super.onStart()
        if (!isFinishing) tune(current)
    }

    override fun onStop() {
        super.onStop()
        handler.removeCallbacksAndMessages(null)
        search?.cancel()
        releasePlayer()
    }

    // ---- playback ----

    private fun tune(c: Channel, quiet: Boolean = false) {
        handler.removeCallbacks(stalled)
        handler.removeCallbacks(retry)
        search?.cancel()
        current = c
        if (!intent.hasExtra(PREVIEW)) store.lastId = c.id
        attempts = ArrayDeque(attemptsFor(c))
        lookedForAlternatives = false
        if (!quiet) { showStatus("טוען…", spinner = true); showBanner() }
        nextAttempt()
    }

    private fun attemptsFor(c: Channel): List<Attempt> {
        val path = c.url.substringBefore('?').substringBefore('#').lowercase()
        return when {
            path.endsWith(".mpd") -> listOf(Attempt(c, MimeTypes.APPLICATION_MPD))
            ".m3u8" in path -> listOf(Attempt(c, MimeTypes.APPLICATION_M3U8))
            // Addresses without a telling extension are usually HLS behind a redirect
            else -> listOf(Attempt(c, MimeTypes.APPLICATION_M3U8), Attempt(c, null))
        }
    }

    private fun nextAttempt() {
        handler.removeCallbacks(stalled)
        val a = attempts.removeFirstOrNull()
        if (a != null) return play(a)
        if (!lookedForAlternatives) {
            lookedForAlternatives = true
            releasePlayer()
            search = lifecycleScope.launch {
                Repo.alternatives(current).forEach { attempts.addAll(attemptsFor(it)) }
                nextAttempt()
            }
            return
        }
        releasePlayer()
        val advice = if (menu.size > 1) "\nאפשר לעבור ערוץ עם החצים למעלה ולמטה." else ""
        showStatus("${current.label} לא זמין כרגע.$advice", spinner = false)
        handler.postDelayed(retry, RETRY_MS)
    }

    private fun play(a: Attempt) {
        releasePlayer()
        val headers = if (a.channel.referrer.isEmpty()) emptyMap() else mapOf("Referer" to a.channel.referrer)
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(a.channel.userAgent.ifEmpty { USER_AGENT })
            .setDefaultRequestProperties(headers)
            .setAllowCrossProtocolRedirects(true)
        val audio = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build()
        val p = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(http))
            .setAudioAttributes(audio, true)
            .build()
        player = p
        video.player = p
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (p !== player) return
                handler.removeCallbacks(stalled)
                when (state) {
                    Player.STATE_READY -> showStatus(null, false)
                    Player.STATE_BUFFERING -> {
                        showStatus("טוען…", spinner = true)
                        handler.postDelayed(stalled, STALL_MS)
                    }
                    Player.STATE_ENDED -> nextAttempt()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (p !== player) return
                if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    p.seekToDefaultPosition()
                    p.prepare()
                } else nextAttempt()
            }
        })
        p.setMediaItem(MediaItem.Builder().setUri(a.channel.url).setMimeType(a.mime).build())
        p.playWhenReady = true
        p.prepare()
    }

    private fun releasePlayer() {
        handler.removeCallbacks(stalled)
        val p = player
        player = null
        video.player = null
        p?.release()
    }

    // ---- overlays ----

    private fun showStatus(text: String?, spinner: Boolean) {
        findViewById<View>(R.id.status).isVisible = text != null
        findViewById<View>(R.id.spinner).isVisible = spinner
        findViewById<TextView>(R.id.statusText).text = text
    }

    private fun showBanner() {
        findViewById<TextView>(R.id.bannerNumber).apply { text = current.number.toString(); isVisible = current.number > 0 }
        findViewById<TextView>(R.id.bannerName).text = current.label
        banner.isVisible = true
        handler.removeCallbacks(hideBanner)
        handler.postDelayed(hideBanner, 5_000)
    }

    private fun openList() {
        if (menu.size < 2) return showBanner()
        banner.isVisible = false
        adapter.items = menu
        list.isVisible = true
        list.focusItem(menu.indexOfFirst { it.id == current.id })
    }

    private fun closeList() { list.isVisible = false }

    // ---- remote control ----

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (e.action != KeyEvent.ACTION_DOWN) return super.dispatchKeyEvent(e)
        when (e.keyCode) {
            KeyEvent.KEYCODE_CHANNEL_UP -> { step(1); return true }
            KeyEvent.KEYCODE_CHANNEL_DOWN -> { step(-1); return true }
            in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> { digit(e.keyCode - KeyEvent.KEYCODE_0); return true }
            in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> { digit(e.keyCode - KeyEvent.KEYCODE_NUMPAD_0); return true }
        }
        if (list.isVisible) return super.dispatchKeyEvent(e)
        when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> step(1)
            KeyEvent.KEYCODE_DPAD_DOWN -> step(-1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_MENU ->
                if (e.repeatCount == 0) { if (digits.isVisible) jumpToNumber() else openList() }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_INFO -> showBanner()
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> player?.let { it.playWhenReady = !it.playWhenReady; showBanner() }
            else -> return super.dispatchKeyEvent(e)
        }
        return true
    }

    private fun step(by: Int) {
        val menu = menu
        if (menu.size < 2) return showBanner()
        closeList()
        tune(menu[(menu.indexOfFirst { it.id == current.id } + by).mod(menu.size)])
    }

    private fun digit(d: Int) {
        if (channels.size < 2) return
        digits.text = (if (digits.isVisible) digits.text.toString() else "").plus(d).takeLast(3)
        digits.isVisible = true
        handler.removeCallbacks(commitDigits)
        handler.postDelayed(commitDigits, 1_800)
    }

    private fun jumpToNumber() {
        handler.removeCallbacks(commitDigits)
        val n = digits.text.toString().toIntOrNull()
        digits.isVisible = false
        val c = channels.firstOrNull { it.number == n } ?: return
        closeList()
        if (c.id != current.id) tune(c) else showBanner()
    }

    companion object {
        const val ID = "id"
        const val PREVIEW = "preview"
        private const val STALL_MS = 20_000L
        private const val RETRY_MS = 15_000L
        private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36"
    }
}
