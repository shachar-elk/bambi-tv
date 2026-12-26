package tv.bambi.app

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.addCallback
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat.getSystemService
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.launch
import java.io.IOException

/** Radio stations by country. The station plays for as long as this screen is open; without a key press the screen goes dark. */
@OptIn(UnstableApi::class)
class RadioActivity : Screen() {
    private lateinit var store: Store
    private lateinit var countriesView: ColumnView
    private lateinit var stationsView: ColumnView
    private lateinit var message: TextView
    private lateinit var search: EditText
    private lateinit var dark: View

    private var all: Map<String, List<Station>> = emptyMap()
    /** [FAVOURITES] or the code of a country. */
    private var place = ""

    private var player: ExoPlayer? = null
    private var playing: Station? = null
    private var song = ""
    private var failures = 0
    private var trouble = ""
    /** The key that lit the screen up must not also press something when it is released. */
    private var swallow = 0
    private val handler = Handler(Looper.getMainLooper())
    private val reconnect = Runnable { playing?.let(::start) }
    private val stalled = Runnable { failed() }
    private val darken = Runnable { showDark() }
    private val nobodyListens = Runnable { stop(); say(tr("עצרנו את הרדיו כי עבר זמן רב בלי לחיצה בשלט.", "The radio was stopped after a long time without a key press.", "أوقفنا الراديو لمرور وقت طويل دون الضغط على أي زر.")) }
    private val wander = object : Runnable {
        override fun run() { moveDark(); handler.postDelayed(this, WANDER_MS) }
    }

    private val countries = ListAdapter<String>(R.layout.text_row, { it }, { v, c ->
        (v as TextView).text = if (c == FAVOURITES) tr("★  מועדפים", "★  Favorites", "★  المفضلة") else Repo.about(this, c)?.let { "${it.flag}  ${it.name}" } ?: c.uppercase()
        v.isSelected = c == place
    }) { search.text.clear(); open(it); if (stations.items.isNotEmpty()) stationsView.focusItem(0) }

    private val stations = ListAdapter<Station>(R.layout.row, { it.id }, { v, s ->
        bindLogo(v, s.asChannel)
        v.findViewById<TextView>(R.id.name).apply { text = s.asChannel.label; isSelected = s.id == playing?.id }
        v.findViewById<TextView>(R.id.sub).text = (listOfNotNull(if (search.text.isNotBlank() || place == FAVOURITES) Repo.countryName(this, s.country) else null) + Genres.line(s.tags)).joinToString(" · ")
        v.findViewById<TextView>(R.id.mark).apply { text = listOfNotNull("★".takeIf { store.isRadioFavourite(s.id) }, "♪".takeIf { s.id == playing?.id }).joinToString(" "); isSelected = s.id == playing?.id }
    }, onLongClick = ::toggleFavourite) { if (it.id == playing?.id) stop() else play(it) }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        store = Store(this)
        setContentView(R.layout.radio)
        message = findViewById(R.id.message)
        search = findViewById(R.id.search)
        dark = findViewById(R.id.dark)
        stationsView = findViewById(R.id.stations)
        stationsView.layoutManager = GridLayoutManager(this, 2)
        countriesView = findViewById(R.id.countries)
        countriesView.layoutManager = LinearLayoutManager(this)
        for ((v, a) in listOf(stationsView to stations, countriesView to countries)) { v.itemAnimator = null; v.adapter = a; v.leaveUpwards = true }
        stationsView.sideways = ::backToCountry
        search.doAfterTextChanged { if (search.isFocused) onSearch() }
        search.setOnEditorActionListener { _, _, _ ->
            getSystemService(this, InputMethodManager::class.java)?.hideSoftInputFromWindow(search.windowToken, 0)
            if (stations.items.isNotEmpty()) stationsView.focusItem(0)
            true
        }
        onBackPressedDispatcher.addCallback(this) {
            if (search.text.isNotEmpty()) { search.text.clear(); open(place); backToPlace() } else finish()
        }
        showPlaying()
        load(state?.getString(PLACE))
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString(PLACE, place)
    }

    /** Leaving the screen, in whatever way, ends the listening. */
    override fun onStop() {
        super.onStop()
        stop()
        handler.removeCallbacksAndMessages(null)
        hideDark()
    }

    private fun load(before: String?) {
        message.text = tr("טוען תחנות…", "Loading stations…", "جارٍ تحميل المحطات…")
        lifecycleScope.launch {
            all = try {
                Radio.load(applicationContext)
            } catch (e: IOException) {
                message.text = tr("לא הצלחנו לטעון את התחנות.\nכדאי לבדוק את החיבור לאינטרנט ולנסות שוב.", "Could not load the stations.\nCheck the internet connection and try again.", "تعذّر تحميل المحطات.\nتحققوا من الاتصال بالإنترنت وحاولوا مرة أخرى.")
                return@launch
            }
            val mine = store.homeCountries
            countries.items = listOf(FAVOURITES) + Repo.countries(this@RadioActivity).map { it.code }.filter { it in all }
                .sortedBy { c -> mine.indexOf(c).let { if (it < 0) mine.size else it } }
            open(before?.takeIf { it in countries.items } ?: if (store.radioFavourites.isNotEmpty()) FAVOURITES else countries.items.getOrElse(1) { FAVOURITES })
            if (stations.items.isNotEmpty()) stationsView.focusItem(0) else countriesView.focusItem(countries.items.indexOf(place))
        }
    }

    private fun open(p: String) {
        val before = place
        place = p
        countries.refresh(before)
        countries.refresh(p)
        show(if (p == FAVOURITES) store.radioFavourites else all[p].orEmpty(),
            tr("אין עדיין תחנות מועדפות.\nמוסיפים בלחיצה ארוכה על תחנה.", "No favorite stations yet.\nHold OK on a station to add it.", "لا توجد محطات مفضلة بعد.\nاضغطوا مطولًا على محطة لإضافتها."))
    }

    private fun show(list: List<Station>, ifEmpty: String) {
        stations.items = list
        stationsView.scrollToPosition(0)
        message.text = if (list.isEmpty()) ifEmpty else ""
    }

    private fun onSearch() {
        val q = search.text.toString().trim()
        when {
            q.isEmpty() -> if (place.isNotEmpty()) open(place)
            q.length > 1 && all.isNotEmpty() -> show(Radio.find(q, all), tr("לא נמצאה תחנה בשם ״$q״.", "No station called “$q” was found.", "لم يتم العثور على محطة باسم «$q»."))
        }
    }

    private fun backToCountry(direction: Int): View? {
        if (direction != if (Lang.english) View.FOCUS_LEFT else View.FOCUS_RIGHT) return null
        countriesView.findViewHolderForAdapterPosition(countries.items.indexOf(place))?.let { return it.itemView }
        backToPlace()
        return currentFocus
    }

    private fun backToPlace() = countriesView.focusItem(countries.items.indexOf(place))

    private fun toggleFavourite(s: Station) {
        val at = stations.items.indexOf(s)
        store.toggleRadioFavourite(s)
        if (place != FAVOURITES || search.text.isNotBlank()) return stations.refresh(s)
        open(FAVOURITES)
        if (stations.items.isEmpty()) backToPlace() else stationsView.focusItem(at.coerceAtMost(stations.items.lastIndex))
    }

    // ---- playing ----

    private fun play(s: Station) {
        val before = playing
        playing = s
        failures = 0
        start(s)
        before?.let(::refreshStation)
        refreshStation(s)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        keyPressed()
    }

    private fun refreshStation(s: Station) { stations.items.firstOrNull { it.id == s.id }?.let(stations::refresh) }

    private fun start(s: Station) {
        release()
        song = ""
        trouble = ""
        val http = DefaultHttpDataSource.Factory().setUserAgent("Mozilla/5.0 (Linux; Android 10)").setAllowCrossProtocolRedirects(true)
        val p = ExoPlayer.Builder(this).setMediaSourceFactory(DefaultMediaSourceFactory(http))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true).build()
        player = p
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (p !== player) return
                handler.removeCallbacks(stalled)
                when (state) {
                    Player.STATE_READY -> { failures = 0; trouble = "" }
                    Player.STATE_BUFFERING -> handler.postDelayed(stalled, STALL_MS)
                    Player.STATE_ENDED -> return failed()
                }
                showPlaying()
            }
            override fun onIsPlayingChanged(on: Boolean) { if (p === player) showPlaying() }
            override fun onPlayWhenReadyChanged(on: Boolean, reason: Int) { if (p === player) showPlaying() }
            override fun onMediaMetadataChanged(m: MediaMetadata) {
                if (p !== player) return
                song = m.title?.toString()?.trim().orEmpty().takeIf { t -> t.any(Char::isLetter) && t != s.name }.orEmpty()
                showPlaying()
            }
            override fun onPlayerError(error: PlaybackException) { if (p === player) failed() }
        })
        // A few stations are marked wrongly, so every second try takes the other way
        val hls = (s.hls || ".m3u8" in s.url.lowercase()) != (failures % 2 == 1)
        p.setMediaItem(MediaItem.Builder().setUri(s.url).setMimeType(if (hls) MimeTypes.APPLICATION_M3U8 else null).build())
        p.playWhenReady = true
        p.prepare()
        showPlaying()
    }

    private fun failed() {
        release()
        failures++
        if (failures >= TRIES) {
            trouble = tr("לא זמינה כרגע. ננסה שוב בעוד רגע.", "Not available right now. Trying again soon.", "غير متاحة حاليًا. سنحاول مرة أخرى بعد قليل.")
            handler.postDelayed(reconnect, RETRY_MS)
        } else handler.postDelayed(reconnect, 1_500)
        showPlaying()
    }

    private fun release() {
        handler.removeCallbacks(stalled)
        handler.removeCallbacks(reconnect)
        val p = player
        player = null
        p?.release()
    }

    private fun stop() {
        release()
        val s = playing
        playing = null
        s?.let(::refreshStation)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        handler.removeCallbacks(nobodyListens)
        hideDark()
        showPlaying()
    }

    private fun showPlaying() {
        val s = playing
        val text = when {
            s == null -> ""
            trouble.isNotEmpty() -> trouble
            player?.isPlaying == true -> song.ifEmpty { tr("מתנגן עכשיו", "Playing now", "يُبث الآن") }
            player?.playWhenReady == false -> tr("מושהה", "Paused", "متوقف مؤقتًا")
            else -> tr("טוען…", "Loading…", "جارٍ التحميل…")
        }
        say(if (s == null) tr("אישור על תחנה: האזנה  ·  לחיצה ארוכה: הוספה למועדפים", "OK on a station: listen  ·  Hold OK: add to favorites", "موافق على محطة: استماع  ·  ضغطة طويلة: إضافة إلى المفضلة") else "♪  ${s.asChannel.label}  ·  $text")
        findViewById<TextView>(R.id.darkName).text = s?.asChannel?.label
        findViewById<TextView>(R.id.darkSong).text = if (text == song || trouble.isNotEmpty()) text else ""
    }

    private fun say(text: String) { findViewById<TextView>(R.id.playing).text = text }

    // ---- the dark screen ----

    private fun keyPressed() {
        for (r in listOf(darken, nobodyListens)) handler.removeCallbacks(r)
        if (playing == null) return
        handler.postDelayed(darken, DARK_MS)
        val hours = store.askAfterHours
        if (hours > 0) handler.postDelayed(nobodyListens, hours * PlayerActivity.HOUR_MS)
    }

    private fun showDark() {
        if (playing == null) return
        dark.isVisible = true
        wander.run()
    }

    private fun hideDark() {
        handler.removeCallbacks(wander)
        handler.removeCallbacks(darken)
        dark.isVisible = false
    }

    /** Another place every time, so that nothing burns into the screen. */
    private fun moveDark() {
        val v = findViewById<View>(R.id.darkText)
        val lp = v.layoutParams as FrameLayout.LayoutParams
        lp.topMargin = (Math.random() * (dark.height - v.height).coerceAtLeast(0)).toInt()
        lp.leftMargin = (Math.random() * (dark.width - v.width).coerceAtLeast(0)).toInt()
        v.layoutParams = lp
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (e.action == KeyEvent.ACTION_UP && e.keyCode == swallow) { swallow = 0; return true }
        if (e.action == KeyEvent.ACTION_DOWN && e.keyCode == swallow) return true
        if (e.action == KeyEvent.ACTION_DOWN) {
            val wasDark = dark.isVisible
            if (wasDark) hideDark()
            keyPressed()
            when (e.keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                    if (e.repeatCount == 0) player?.let {
                        it.playWhenReady = when (e.keyCode) { KeyEvent.KEYCODE_MEDIA_PLAY -> true; KeyEvent.KEYCODE_MEDIA_PAUSE -> false; else -> !it.playWhenReady }
                        if (it.playWhenReady) it.seekToDefaultPosition() // what is on now, not what was when it was paused
                    }
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_STOP -> { stop(); return true }
            }
            if (wasDark) { swallow = e.keyCode; return true }
        }
        return super.dispatchKeyEvent(e)
    }

    internal companion object {
        const val FAVOURITES = "*"
        private const val PLACE = "place"
        private const val STALL_MS = 20_000L
        private const val RETRY_MS = 20_000L
        private const val TRIES = 3
        const val DARK_MS = 60_000L
        private const val WANDER_MS = 30_000L
    }
}
