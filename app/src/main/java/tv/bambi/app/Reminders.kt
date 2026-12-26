package tv.bambi.app

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.appcompat.app.AppCompatDialog
import org.json.JSONArray
import org.json.JSONObject

data class Reminder(val channelId: String, val start: Long, val end: Long, val title: String)

/** Reminders appear over whichever screen of the app is open; Android does not let a closed app open one. */
object Reminders : Application.ActivityLifecycleCallbacks {
    const val AHEAD_MS = 3 * 60_000L
    private const val CHECK_MS = 10_000L
    private const val SHOWN_MS = 2 * 60_000L

    private val handler = Handler(Looper.getMainLooper())
    private var screen: Activity? = null
    private var dialog: AppCompatDialog? = null
    private val check = object : Runnable {
        override fun run() { screen?.let(::remindOn); handler.postDelayed(this, CHECK_MS) }
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("bambi", Context.MODE_PRIVATE)

    /** Those that are still ahead or on air, in order. */
    fun all(ctx: Context, now: Long = System.currentTimeMillis()): List<Reminder> {
        val a = JSONArray(prefs(ctx).getString("reminders", "[]"))
        return (0 until a.length()).map { a.getJSONObject(it) }
            .map { Reminder(it.getString("ch"), it.getLong("start"), it.getLong("end"), it.getString("title")) }
            .filter { it.end > now }.sortedBy { it.start }
    }

    private fun save(ctx: Context, list: List<Reminder>) {
        val a = JSONArray(list.map { JSONObject().put("ch", it.channelId).put("start", it.start).put("end", it.end).put("title", it.title) })
        prefs(ctx).edit().putString("reminders", a.toString()).apply()
    }

    fun has(ctx: Context, c: Channel, p: Programme) = all(ctx).any { it.channelId == c.id && it.start == p.start }

    /** Returns whether there is a reminder now. */
    fun toggle(ctx: Context, c: Channel, p: Programme): Boolean {
        val on = !has(ctx, c, p)
        save(ctx, all(ctx).filterNot { it.channelId == c.id && it.start == p.start } +
            if (on) listOf(Reminder(c.id, p.start, p.end, p.title)) else emptyList())
        return on
    }

    fun remove(ctx: Context, r: Reminder) = save(ctx, all(ctx) - r)

    /** "מחר 21:15" */
    fun moment(t: Long): String {
        val days = Days(System.currentTimeMillis())
        return if (t >= days.split) "${days.second} ${Programme.clock(t)}" else Programme.clock(t)
    }

    /** What OK does on a programme that has not started yet. */
    fun offer(ctx: Context, c: Channel, p: Programme, watch: (() -> Unit)?, changed: () -> Unit) {
        val on = has(ctx, c, p)
        val items = mutableListOf(Item(if (on) tr("לבטל את התזכורת", "Cancel the reminder", "إلغاء التذكير") else tr("להזכיר לי 3 דקות לפני", "Remind me 3 minutes before", "ذكّرني قبل 3 دقائق")) {
            val set = toggle(ctx, c, p)
            Toast.makeText(ctx, if (set) tr("נזכיר כשהאפליקציה פתוחה", "You will be reminded while the app is open", "سنذكّركم ما دام التطبيق مفتوحًا") else tr("התזכורת בוטלה", "Reminder canceled", "أُلغي التذكير"), Toast.LENGTH_LONG).show()
            changed()
        })
        if (watch != null) items += Item(tr("לעבור עכשיו לערוץ", "Go to the channel now", "الانتقال إلى القناة الآن"), watch)
        items += Item(tr("סגירה", "Close", "إغلاق")) {}
        showMenu(ctx, p.title, items, "${c.label.inLine}  ·  ${moment(p.start)}")
    }

    private fun remindOn(a: Activity) {
        if (dialog?.isShowing == true || a.isFinishing || a is LockActivity || a is HomeActivity && a.isOpening) return
        val now = System.currentTimeMillis()
        val r = all(a, now).firstOrNull { it.start - AHEAD_MS <= now } ?: return
        remove(a, r)
        val c = Store(a).channels.firstOrNull { it.id == r.channelId } ?: return
        // Already there: nothing to remind of
        if (a is PlayerActivity && a.isWatching(c)) return
        val minutes = (r.start - now + 59_999) / 60_000
        val time = when {
            minutes <= 0 -> tr("התחיל ב־${Programme.clock(r.start)}", "started at ${Programme.clock(r.start)}", "بدأ في ${Programme.clock(r.start)}")
            minutes == 1L -> tr("מתחיל בעוד דקה", "starts in a minute", "يبدأ بعد دقيقة")
            else -> tr("מתחיל בעוד $minutes דקות", "starts in $minutes minutes", if (minutes == 2L) "يبدأ بعد دقيقتين" else "يبدأ بعد $minutes دقائق")
        }
        dialog = showMenu(a, r.title, listOf(
            Item(tr("לעבור לערוץ", "Go to the channel", "الانتقال إلى القناة")) {
                a.startActivity(Intent(a, PlayerActivity::class.java).putExtra(PlayerActivity.ID, c.id).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
            },
            Item(tr("לא עכשיו", "Not now", "ليس الآن")) {},
        ), "${c.label.inLine}  ·  $time").also { d -> handler.postDelayed({ if (d === dialog) close() }, SHOWN_MS) }
    }

    private fun close() {
        dialog?.let { if (it.isShowing) it.dismiss() }
        dialog = null
    }

    override fun onActivityResumed(a: Activity) {
        screen = a
        handler.removeCallbacks(check)
        handler.postDelayed(check, 1_000)
    }

    override fun onActivityPaused(a: Activity) {
        if (screen !== a) return
        screen = null
        handler.removeCallbacks(check)
    }

    // A dialog must not outlive the screen it is on
    override fun onActivityStopped(a: Activity) { if (dialog?.context.belongsTo(a)) close() }
    private fun Context?.belongsTo(a: Activity): Boolean {
        var c = this
        while (c is android.content.ContextWrapper) { if (c === a) return true; c = c.baseContext }
        return false
    }

    override fun onActivityCreated(a: Activity, state: Bundle?) {}
    override fun onActivityStarted(a: Activity) {}
    override fun onActivitySaveInstanceState(a: Activity, out: Bundle) {}
    override fun onActivityDestroyed(a: Activity) {}
}
