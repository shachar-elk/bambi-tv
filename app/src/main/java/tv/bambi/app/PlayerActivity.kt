package tv.bambi.app

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.addCallback
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDialog
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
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
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONObject
import kotlin.math.abs

@OptIn(UnstableApi::class)
class PlayerActivity : Screen() {
    /** One way of playing the channel: an address, and the format to assume (null = detect). */
    private class Attempt(val channel: Channel, val mime: String?)

    private lateinit var store: Store
    private lateinit var video: PlayerView
    private lateinit var list: RecyclerView
    private lateinit var icons: RecyclerView
    private lateinit var banner: View
    private lateinit var schedule: View
    private lateinit var digits: TextView
    private lateinit var controls: View
    private lateinit var playPause: TextView
    private lateinit var channels: List<Channel>
    /** The channels of the current menu: what CH+/CH- and the side lists go through. */
    private val menu: List<Channel>
        get() = favourites.takeIf { list -> list.any { it.id == current.id } } ?: channels.filter { it.menu == current.menu }
    /** Filled when the channel was opened from the favourites. */
    private var favourites = emptyList<Channel>()
    private lateinit var current: Channel

    private var player: ExoPlayer? = null
    private var attempts = ArrayDeque<Attempt>()
    private var lookedForAlternatives = false
    private var search: Job? = null
    private var guide: Job? = null
    private val handler = Handler(Looper.getMainLooper())
    private val hideBanner = Runnable { closeBanner() }
    private val tick = object : Runnable {
        override fun run() { updateShift(); handler.postDelayed(this, 1_000) }
    }
    /** Behind-live time as displayed: follows the real one only on real changes, because that one jitters. */
    private var shownBehind = 0L
    private var rescuedAt = 0L
    /** OK went down and it is not known yet whether this is a long press. */
    private var okDown = false
    /** The rest of a long press, which must not reach the buttons it opened. */
    private var ignoreOk = false
    private lateinit var topMenu: View
    private val hideTop = Runnable { closeTop() }
    private val hideIcons = Runnable { closeIcons() }
    private val stalled = Runnable { nextAttempt() }
    private val retry = Runnable { tune(current, quiet = true) }
    /** Nobody answered "still watching?", so the broadcast was stopped. */
    private var asleep = false
    private var question: AppCompatDialog? = null
    private val askIfWatching = Runnable { askIfWatching() }
    private val fallAsleep = Runnable { fallAsleep() }
    private val commitDigits = Runnable { jumpToNumber() }

    private val adapter = ListAdapter<Channel>(R.layout.row, { it.id }, { v, c ->
        bindLogo(v, c)
        v.findViewById<TextView>(R.id.name).apply { text = c.label; isSelected = c.id == current.id }
        v.findViewById<TextView>(R.id.sub).text = Guide.now(c)?.title ?: c.groups.joinToString(" · ", transform = Hebrew::category)
        v.findViewById<TextView>(R.id.mark).text = if (store.isFavourite(c.id)) "★ ${c.number}" else c.number.toString()
    }) { closePanels(); if (it.id != current.id) tune(it) else showBanner() }

    private val iconAdapter = ListAdapter<Channel>(R.layout.channel_icon, { it.id }, { v, c ->
        bindLogo(v, c)
        v.isSelected = c.id == current.id
        v.findViewById<TextView>(R.id.name).text = c.label
        v.findViewById<TextView>(R.id.sub).apply { text = Guide.now(c)?.title; isVisible = !text.isNullOrEmpty() }
        val label = v.findViewById<View>(R.id.label)
        label.isInvisible = !v.isFocused
        v.setOnFocusChangeListener { _, focused -> label.isInvisible = !focused }
    }) { closePanels(); if (it.id != current.id) tune(it) else showBanner() }

    private val programmes = ListAdapter<Programme>(R.layout.programme, { it.start }, { v, p ->
        bindProgramme(v, p, current.country, reminder = Reminders.has(this, current, p))
    }) { if (it.start <= System.currentTimeMillis()) closePanels() else remind(it) }

    private fun remind(p: Programme) { Reminders.offer(this, current, p, watch = null) { programmes.refresh(p) } }

    fun isWatching(c: Channel) = ::current.isInitialized && current.id == c.id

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
        icons = findViewById(R.id.icons)
        icons.layoutManager = LinearLayoutManager(this)
        icons.itemAnimator = null
        icons.adapter = iconAdapter
        schedule = findViewById(R.id.schedule)
        findViewById<RecyclerView>(R.id.programmes).apply {
            layoutManager = LinearLayoutManager(context); itemAnimator = null; adapter = programmes
        }
        findViewById<View>(R.id.root).setOnClickListener { openList() }
        controls = findViewById(R.id.controls)
        playPause = findViewById(R.id.playPause)
        playPause.setOnClickListener { togglePause() }
        findViewById<View>(R.id.skipBack).setOnClickListener { skip(-TimeShift.STEP_MS) }
        findViewById<View>(R.id.skipForward).setOnClickListener { skip(TimeShift.STEP_MS) }
        findViewById<View>(R.id.picture).setOnClickListener { pictureMenu() }
        findViewById<View>(R.id.toStart).setOnClickListener { toProgrammeStart() }
        findViewById<View>(R.id.toLive).setOnClickListener { player?.let { TimeShift.toLive(it); it.playWhenReady = true }; openControls(focus = false) }

        topMenu = findViewById(R.id.top)
        fun choose(id: Int, action: () -> Unit) = findViewById<View>(id).setOnClickListener { closeTop(); action() }
        choose(R.id.search) { startActivity(Intent(this, SearchOver::class.java)) }
        choose(R.id.favourites) { startActivity(Intent(this, HomeOver::class.java).putExtra(HomeActivity.MENU, Menu.FAVOURITES.key)) }
        choose(R.id.guide) { startActivity(Intent(this, GuideOver::class.java).putExtra(ID, current.id)) }
        choose(R.id.radio) { startActivity(Intent(this, RadioActivity::class.java)) }
        choose(R.id.add) { startActivity(Intent(this, AddOver::class.java)) }
        choose(R.id.settings) { settings { goHome(Menu.LIVE) } }

        val preview = intent.getStringExtra(PREVIEW)
        channels = if (preview != null) listOf(Channel.fromJson(JSONObject(preview))) else store.channels
        if (intent.getBooleanExtra(FAVOURITES, false)) favourites = store.favourites
        findViewById<View>(R.id.favourite).apply { isVisible = preview == null; setOnClickListener { toggleFavourite() } }
        val id = state?.getString(ID) ?: intent.getStringExtra(ID)
        current = channels.firstOrNull { it.id == id } ?: channels.firstOrNull() ?: return finish()
        if (preview != null) findViewById<TextView>(R.id.bannerHint).text = tr("צפייה לניסיון  ·  חזרה: לרשימת הערוצים להוספה", "Trying it out  ·  Back: to the list of channels to add", "مشاهدة تجريبية  ·  رجوع: إلى قائمة القنوات للإضافة")

        onBackPressedDispatcher.addCallback(this) { when {
                list.isVisible || icons.isVisible || schedule.isVisible || topMenu.isVisible -> closePanels()
                controls.isVisible -> closeBanner()
                intent.hasExtra(PREVIEW) -> finish()
                // The channel goes on playing behind the home screen until another one is chosen
                else -> startActivity(Intent(this@PlayerActivity, HomeOver::class.java).putExtra(HomeActivity.LEAVING, true)
                    .putExtra(HomeActivity.MENU, (if (menu === favourites) Menu.FAVOURITES else current.menu).key))
            }
        }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        if (::current.isInitialized) out.putString(ID, current.id)
    }

    /** A channel was chosen on a screen over the picture. */
    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        setIntent(i)
        reload()
        val c = channels.firstOrNull { it.id == i.getStringExtra(ID) } ?: current
        when {
            !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) -> current = c // onStart plays it
            asleep -> { current = c; wake() }
            c.id != current.id -> tune(c)
            else -> showBanner()
        }
    }

    override fun onResume() {
        super.onResume()
        reload()
        if (!asleep) someoneIsWatching()
    }

    /** The lists may have been changed on a screen over the picture. */
    private fun reload() {
        if (intent.hasExtra(PREVIEW)) return
        channels = store.channels.ifEmpty { channels }
        favourites = if (intent.getBooleanExtra(FAVOURITES, false)) store.favourites else emptyList()
        channels.firstOrNull { it.id == current.id }?.let { current = it }
    }

    override fun onStart() {
        super.onStart()
        if (isFinishing) return
        wake()
        tick.run()
    }

    override fun onStop() {
        super.onStop()
        closePanels()
        handler.removeCallbacksAndMessages(null)
        question?.dismiss()
        search?.cancel()
        guide?.cancel()
        releasePlayer()
    }

    // ---- the menu at the top ----

    private fun openTop() {
        // Trying a channel out before adding it: nowhere else to go
        if (intent.hasExtra(PREVIEW)) return if (controls.isVisible) closeBanner() else showBanner()
        closeBanner()
        topMenu.isVisible = true
        showClockThere()
        updateShift()
        keepTop()
        findViewById<View>(R.id.search).requestFocus()
    }

    private fun keepTop() {
        handler.removeCallbacks(hideTop)
        handler.postDelayed(hideTop, 10_000)
    }

    private fun closeTop() {
        handler.removeCallbacks(hideTop)
        if (!topMenu.isVisible) return
        topMenu.isVisible = false
        updateShift()
    }

    /** The home screen is below this one, and closes it. */
    private fun goHome(m: Menu) = startActivity(Intent(this, HomeActivity::class.java).putExtra(HomeActivity.MENU, m.key).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))

    // ---- "still watching?" ----

    private fun someoneIsWatching() {
        handler.removeCallbacks(askIfWatching)
        handler.removeCallbacks(fallAsleep)
        val hours = store.askAfterHours
        if (hours > 0) handler.postDelayed(askIfWatching, hours * HOUR_MS)
    }

    private fun askIfWatching() {
        question = showMenu(this, tr("עדיין צופה?", "Still watching?", "هل ما زلتم تشاهدون؟"), listOf(Item(tr("כן, להמשיך", "Yes, continue", "نعم، متابعة")) {}), tr("בלי תשובה, השידור ייעצר בעוד 2 דקות.", "Without an answer, the broadcast stops in 2 minutes.", "بدون إجابة سيتوقف البث بعد دقيقتين.")).apply {
            // Any answer counts, "back" included
            setOnDismissListener { question = null; if (!asleep) someoneIsWatching() }
        }
        handler.postDelayed(fallAsleep, ANSWER_MS)
    }

    /** Stops the stream and lets the TV turn its screen off. */
    private fun fallAsleep() {
        asleep = true
        question?.dismiss()
        closePanels()
        closeBanner()
        search?.cancel()
        handler.removeCallbacks(retry)
        releasePlayer()
        updateShift()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        showStatus(tr("עצרנו את השידור כי לא היה אף אחד מול הטלוויזיה.\nלחיצה על כל מקש ממשיכה את הצפייה.", "The broadcast was stopped because nobody seemed to be watching.\nPress any key to continue.", "أوقفنا البث لأنه لم يكن أحد أمام التلفاز.\nاضغطوا أي زر لمتابعة المشاهدة."), spinner = false)
    }

    private fun wake() {
        asleep = false
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        someoneIsWatching()
        tune(current)
    }

    // ---- playback ----

    private fun tune(c: Channel, quiet: Boolean = false) {
        handler.removeCallbacks(stalled)
        handler.removeCallbacks(retry)
        search?.cancel()
        current = c
        shownBehind = 0
        controls.isVisible = false
        applyPictureSize()
        if (!intent.hasExtra(PREVIEW) && store.lastId != c.id) {
            store.previousId = store.lastId
            store.lastId = c.id
        }
        attempts = ArrayDeque(attemptsFor(c))
        lookedForAlternatives = false
        if (!quiet) { showStatus(tr("טוען…", "Loading…", "جارٍ التحميل…"), spinner = true); showBanner() }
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
        val advice = if (menu.size > 1) tr("\nאפשר לעבור ערוץ עם החץ למטה.", "\nPress down to choose another channel.", "\nيمكن الانتقال إلى قناة أخرى بالسهم السفلي.") else ""
        showStatus(tr("${current.label} לא זמין כרגע.$advice", "${current.label} is not available right now.$advice", "${current.label} غير متاحة حاليًا.$advice"), spinner = false)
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
            .setSeekParameters(SeekParameters.CLOSEST_SYNC)
            .build()
        player = p
        video.player = p
        applyQuality()
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (p !== player) return
                handler.removeCallbacks(stalled)
                when (state) {
                    Player.STATE_READY -> showStatus(null, false)
                    Player.STATE_BUFFERING -> {
                        showStatus(tr("טוען…", "Loading…", "جارٍ التحميل…"), spinner = true)
                        handler.postDelayed(stalled, STALL_MS)
                    }
                    Player.STATE_ENDED -> nextAttempt()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (p !== player) return
                // What the viewer paused at or went back to may be removed by the channel; carry on from live
                val fellOff = (!p.playWhenReady || shownBehind > 0) && System.currentTimeMillis() - rescuedAt > STALL_MS
                if (fellOff) {
                    rescuedAt = System.currentTimeMillis()
                    Toast.makeText(this@PlayerActivity, tr("הקטע הזה כבר לא שמור בערוץ. ממשיכים מהשידור החי.", "The channel no longer keeps this part. Continuing live.", "لم يعد هذا المقطع محفوظًا في القناة. نتابع البث المباشر."), Toast.LENGTH_LONG).show()
                }
                if (fellOff || error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    p.seekToDefaultPosition()
                    p.prepare()
                } else nextAttempt()
            }
        })
        p.setMediaItem(MediaItem.Builder().setUri(a.channel.url).setMimeType(a.mime)
            // Never play faster to catch up: whoever paused wants to stay behind
            .setLiveConfiguration(MediaItem.LiveConfiguration.Builder().setMinPlaybackSpeed(1f).setMaxPlaybackSpeed(1f).build())
            .build())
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
        findViewById<View>(R.id.shift).isVisible = false
        findViewById<View>(R.id.bannerHint).isVisible = !controls.isVisible
        handler.removeCallbacks(hideBanner)
        handler.postDelayed(hideBanner, if (fillGuide()) 8_000 else 5_000)
        if (Guide.now(current) == null) {
            guide?.cancel()
            val c = current
            guide = lifecycleScope.launch {
                Guide.load(applicationContext)
                if (c.id == current.id && banner.isVisible) fillGuide()
            }
        }
    }

    /** Puts the programme on air into the banner; false when the guide does not know it. */
    private fun fillGuide(): Boolean {
        val t = shownTime()
        val now = Guide.now(current, t)
        findViewById<View>(R.id.bannerGuide).isVisible = now != null
        if (now == null) return false
        findViewById<TextView>(R.id.bannerNow).text = tr("${now.title}  ·  עד ${Programme.clock(now.end)}", "${now.title.inLine}  ·  until ${Programme.clock(now.end)}", "${now.title}  ·  حتى ${Programme.clock(now.end)}")
        findViewById<ProgressBar>(R.id.bannerProgress).apply { progress = now.progress(t); isVisible = !controls.isVisible }
        findViewById<TextView>(R.id.bannerText).apply { text = now.text; isVisible = now.text.isNotEmpty() }
        val next = Guide.next(current, t)
        findViewById<TextView>(R.id.bannerNext).apply {
            text = next?.let { tr("הבא בתור, ${Programme.clock(it.start)}: ${it.title}", "Next, ${Programme.clock(it.start)}: ${it.title}", "التالي، ${Programme.clock(it.start)}: ${it.title}") }; isVisible = next != null
        }
        return true
    }

    private fun closeBanner() {
        handler.removeCallbacks(hideBanner)
        banner.isVisible = false
        controls.isVisible = false
        updateShift()
    }

    // ---- pausing and going back ----

    /** The time at which what is on the screen was broadcast. */
    private fun shownTime() = System.currentTimeMillis() - shownBehind

    private fun openControls(focus: Boolean = true) {
        if (player == null) return showBanner()
        closePanels()
        controls.isVisible = true
        showBanner()
        updateShift()
        if (focus) playPause.requestFocus()
    }

    private fun togglePause() {
        val p = player ?: return
        p.playWhenReady = !p.playWhenReady
        openControls(focus = !controls.isVisible)
    }

    private fun applyPictureSize() { video.resizeMode = store.pictureSize(current) }

    private fun applyQuality() {
        val p = player ?: return
        val max = store.maxHeight.takeIf { it > 0 } ?: Int.MAX_VALUE
        // A channel that has nothing this small still plays, in the smallest it has
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setMaxVideoSize(Int.MAX_VALUE, max).build()
    }

    /** The picture heights the channel broadcasts, best first. */
    private fun heights(): List<Int> = player?.currentTracks?.groups.orEmpty().filter { it.type == C.TRACK_TYPE_VIDEO }
        .flatMap { g -> (0 until g.length).map { g.getTrackFormat(it).height } }.filter { it > 0 }.distinct().sortedDescending()

    private fun pictureMenu() {
        val sizes = listOf(
            AspectRatioFrameLayout.RESIZE_MODE_FIT to tr("התמונה המלאה", "Whole picture", "الصورة كاملة"),
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM to tr("הגדלה למסך מלא (הקצוות נחתכים)", "Zoom to full screen (edges are cut)", "تكبير لملء الشاشة (تُقص الأطراف)"),
            AspectRatioFrameLayout.RESIZE_MODE_FILL to tr("מתיחה למסך מלא", "Stretch to full screen", "تمديد لملء الشاشة"),
        )
        fun mark(on: Boolean) = if (on) "  ✓" else ""
        val size = store.pictureSize(current)
        val max = store.maxHeight
        showMenu(this, tr("תמונה", "Picture", "الصورة"), listOf(
            Item(tr("איכות: ", "Quality: ", "الجودة: ") + if (max == 0) tr("אוטומטית", "automatic", "تلقائية") else tr("עד $max", "up to $max", "حتى $max")) {
                val options = (heights() + max).filter { it > 0 }.distinct().sortedDescending()
                showMenu(this, tr("איכות", "Quality", "الجودة"), listOf(Item(tr("אוטומטית", "Automatic", "تلقائية") + mark(max == 0)) { setQuality(0) }) +
                    options.map { h -> Item(tr("עד $h", "Up to $h", "حتى $h") + mark(h == max)) { setQuality(h) } },
                    if (heights().size < 2) tr("הערוץ הזה משדר כרגע באיכות אחת.", "This channel has only one quality right now.", "تبث هذه القناة حاليًا بجودة واحدة فقط.") else tr("איכות נמוכה עוזרת כשהשידור נתקע. ההגדרה חלה על כל הערוצים.", "A lower quality helps when the broadcast gets stuck. This applies to all channels.", "الجودة الأقل تساعد عندما يتقطع البث. ينطبق هذا على جميع القنوات."))
            },
            Item(tr("גודל: ", "Size: ", "الحجم: ") + sizes.first { it.first == size }.second) {
                showMenu(this, tr("גודל התמונה", "Picture size", "حجم الصورة"), sizes.map { (mode, name) ->
                    Item(name + mark(mode == size)) { store.setPictureSize(current, mode); applyPictureSize(); openControls(focus = false) }
                }, tr("נשמר לערוץ הזה בלבד.", "Kept for this channel only.", "يُحفظ لهذه القناة فقط."))
            },
            Item(tr("סגירה", "Close", "إغلاق")) {},
        ))
    }

    private fun setQuality(max: Int) { store.maxHeight = max; applyQuality(); openControls(focus = false) }

    private fun toggleFavourite() {
        val on = store.toggleFavourite(current.id)
        if (intent.getBooleanExtra(FAVOURITES, false)) favourites = store.favourites
        Toast.makeText(this, if (on) tr("${current.label} נוסף למועדפים", "${current.label} was added to favorites", "أُضيفت ${current.label} إلى المفضلة") else tr("${current.label} הוסר מהמועדפים", "${current.label} was removed from favorites", "أُزيلت ${current.label} من المفضلة"), Toast.LENGTH_SHORT).show()
        openControls(focus = false)
    }

    private fun skip(by: Long) {
        val p = player ?: return
        TimeShift.to(p, TimeShift.behind(p) - by)
        openControls(focus = !controls.isVisible)
    }

    /** How far behind live the programme on the screen started; null when that is unknown or no longer available. */
    private fun programmeStart(p: Player): Long? =
        Guide.now(current, shownTime())?.let { System.currentTimeMillis() - it.start }?.takeIf { it <= TimeShift.reach(p) }

    private fun toProgrammeStart() {
        val p = player ?: return
        val behind = programmeStart(p)
        if (behind == null) Toast.makeText(this, tr("תחילת התוכנית לא שמורה בערוץ הזה.", "The start of the program is not kept on this channel.", "بداية البرنامج غير محفوظة في هذه القناة."), Toast.LENGTH_SHORT).show()
        else { TimeShift.to(p, behind); p.playWhenReady = true }
        openControls(focus = false)
    }

    private fun updateShift() {
        val p = player
        val behind = p?.let(TimeShift::behind) ?: 0
        if (behind < TimeShift.LIVE_MS) shownBehind = 0
        else if (abs(behind - shownBehind) >= 8_000) shownBehind = behind
        val paused = p != null && !p.playWhenReady
        val lag = if (shownBehind > 0) "\u200E-${TimeShift.length(shownBehind)}\u200E" else ""

        findViewById<TextView>(R.id.shift).apply {
            isVisible = !banner.isVisible && !topMenu.isVisible && !icons.isVisible && !list.isVisible && !schedule.isVisible && (paused || shownBehind > 0)
            text = listOf(if (paused) tr("מושהה", "Paused", "متوقف مؤقتًا") else "", lag).filter { it.isNotEmpty() }.joinToString("  ")
        }
        if (!controls.isVisible || p == null) return
        val reach = TimeShift.reach(p)
        fun dim(id: Int, unavailable: Boolean) { findViewById<View>(id).alpha = if (unavailable) 0.4f else 1f }
        dim(R.id.skipBack, !TimeShift.canGoBack(p))
        dim(R.id.skipForward, shownBehind == 0L)
        dim(R.id.toLive, shownBehind == 0L && !paused)
        dim(R.id.toStart, programmeStart(p) == null)
        findViewById<TextView>(R.id.favourite).text = if (store.isFavourite(current.id)) tr("★ מועדף", "★ Favorite", "★ مفضلة") else tr("☆ מועדף", "☆ Favorite", "☆ مفضلة")
        playPause.text = if (paused) tr("המשך", "Resume", "متابعة") else tr("השהיה", "Pause", "إيقاف مؤقت")
        findViewById<ProgressBar>(R.id.shiftBar).progress =
            if (reach <= 0) 1000 else (1000 - 1000 * shownBehind / reach).toInt().coerceIn(0, 1000)
        findViewById<TextView>(R.id.shiftNow).text = lag.ifEmpty { tr("שידור חי", "Live", "بث مباشر") }
        findViewById<TextView>(R.id.shiftReach).text = TimeShift.describeReach(reach)
        fillGuide()
    }

    private fun openSchedule() {
        closeBanner()
        schedule.isVisible = true
        updateShift()
        findViewById<TextView>(R.id.scheduleTitle).text = current.label
        val message = findViewById<TextView>(R.id.scheduleMessage)
        programmes.items = emptyList()
        message.isVisible = true
        message.text = tr("טוען לוח שידורים…", "Loading the TV guide…", "جارٍ تحميل دليل البرامج…")
        guide?.cancel()
        val c = current
        guide = lifecycleScope.launch {
            Guide.load(applicationContext)
            programmes.items = Guide.known(c).upcoming(System.currentTimeMillis())
            message.isVisible = programmes.items.isEmpty()
            message.text = noGuideText()
            if (programmes.items.isNotEmpty()) findViewById<RecyclerView>(R.id.programmes).focusItem(0)
        }
    }

    private fun toPrevious() {
        val c = channels.firstOrNull { it.id == store.previousId && it.id != current.id } ?: return showBanner()
        closePanels()
        tune(c)
    }

    private fun openList() {
        if (menu.size < 2) return showBanner()
        closeBanner()
        adapter.items = menu
        list.isVisible = true
        updateShift()
        list.focusItem(menu.indexOfFirst { it.id == current.id })
    }

    /** The strip of logos on the right. It starts on the next channel, so that down and OK move one on. */
    private fun openIcons() {
        val menu = menu
        if (menu.size < 2) return showBanner()
        closeBanner()
        iconAdapter.items = menu
        icons.isVisible = true
        updateShift()
        keepIcons()
        val next = (menu.indexOfFirst { it.id == current.id } + 1) % menu.size
        icons.focusItem(next)
        // In the middle of the screen, with the channel being watched above it
        val middle = (resources.displayMetrics.heightPixels - 136 * resources.displayMetrics.density) / 2
        (icons.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(next, middle.toInt())
    }

    private fun keepIcons() {
        handler.removeCallbacks(hideIcons)
        handler.postDelayed(hideIcons, 10_000)
    }

    private fun closeIcons() {
        handler.removeCallbacks(hideIcons)
        if (!icons.isVisible) return
        icons.isVisible = false
        updateShift()
    }

    private fun closePanels() { list.isVisible = false; schedule.isVisible = false; closeIcons(); closeTop() }

    // ---- remote control ----

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (e.action == KeyEvent.ACTION_DOWN) {
            if (asleep && e.keyCode != KeyEvent.KEYCODE_BACK) { wake(); return true }
            if (!asleep) someoneIsWatching()
        }
        if (e.keyCode in OK) {
            val up = e.action == KeyEvent.ACTION_UP
            if (ignoreOk) { if (up) ignoreOk = false; return true }
            if (okDown && up) { okDown = false; shortOk(); return true }
            if (okDown && e.repeatCount > 0) { okDown = false; ignoreOk = true; openControls(); return true }
        }
        if (e.action != KeyEvent.ACTION_DOWN) return super.dispatchKeyEvent(e)
        when (e.keyCode) {
            KeyEvent.KEYCODE_CHANNEL_UP -> { step(1); return true }
            KeyEvent.KEYCODE_CHANNEL_DOWN -> { step(-1); return true }
            in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> { digit(e.keyCode - KeyEvent.KEYCODE_0); return true }
            in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> { digit(e.keyCode - KeyEvent.KEYCODE_NUMPAD_0); return true }
        }
        if (schedule.isVisible && e.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) { closePanels(); return true }
        if (list.isVisible || schedule.isVisible) return super.dispatchKeyEvent(e)
        if (topMenu.isVisible) when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, in OK -> { keepTop(); return super.dispatchKeyEvent(e) }
            KeyEvent.KEYCODE_DPAD_UP -> { keepTop(); return true }
            KeyEvent.KEYCODE_DPAD_DOWN -> { closeTop(); return true }
            KeyEvent.KEYCODE_BACK -> return super.dispatchKeyEvent(e)
            else -> closeTop()
        }
        if (icons.isVisible) when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, in OK -> { keepIcons(); return super.dispatchKeyEvent(e) }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> { closeIcons(); return true }
            KeyEvent.KEYCODE_BACK -> return super.dispatchKeyEvent(e)
            else -> closeIcons()
        }
        if (controls.isVisible) when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, in OK -> {
                showBanner()
                // Holding OK on a skip button keeps going, faster and faster
                val by = when (currentFocus?.id) { R.id.skipBack -> -1; R.id.skipForward -> 1; else -> 0 }
                if (e.keyCode in OK && e.repeatCount > 0) {
                    if (by != 0 && e.repeatCount % 5 == 0) skip(by * TimeShift.STEP_MS * (1 + e.repeatCount / 25))
                    return true
                }
                return super.dispatchKeyEvent(e)
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> { closeBanner(); return true }
        }
        when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> if (e.repeatCount == 0) openTop()
            KeyEvent.KEYCODE_DPAD_DOWN -> if (e.repeatCount == 0) openIcons()
            in OK -> if (e.repeatCount == 0) okDown = true
            KeyEvent.KEYCODE_MENU -> if (e.repeatCount == 0) openList()
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_GUIDE -> if (e.repeatCount == 0) openSchedule()
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_LAST_CHANNEL -> if (e.repeatCount == 0) toPrevious()
            KeyEvent.KEYCODE_INFO -> showBanner()
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> if (e.repeatCount == 0) togglePause()
            KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_STOP -> if (player?.playWhenReady == true) togglePause()
            KeyEvent.KEYCODE_MEDIA_PLAY -> if (player?.playWhenReady == false) togglePause()
            KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD -> if (e.repeatCount % 5 == 0) skip(-TimeShift.STEP_MS)
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD -> if (e.repeatCount % 5 == 0) skip(TimeShift.STEP_MS)
            else -> return super.dispatchKeyEvent(e)
        }
        return true
    }

    private fun shortOk() = when {
        digits.isVisible -> jumpToNumber()
        shownBehind > 0 || player?.playWhenReady == false -> openControls()
        else -> openList()
    }

    private fun step(by: Int) {
        val menu = menu
        if (menu.size < 2) return showBanner()
        closePanels()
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
        closePanels()
        if (c.id != current.id) tune(c) else showBanner()
    }

    companion object {
        const val ID = "id"
        const val PREVIEW = "preview"
        const val FAVOURITES = "favourites"
        private val OK = setOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER)
        internal var HOUR_MS = 3_600_000L
        private const val ANSWER_MS = 120_000L
        private const val STALL_MS = 20_000L
        private const val RETRY_MS = 15_000L
        private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36"
    }
}
