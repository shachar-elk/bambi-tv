package tv.bambi.app

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

/**
 * The access code. It is typed once; the site answers with a token that this TV keeps, also through updates.
 * The site is asked again at every opening, and once a day while the app stays open, so a code that was turned off stops working.
 */
object Access : Application.ActivityLifecycleCallbacks {
    enum class State { NEW, OPEN, BLOCKED, STALE }
    /** [status] is the site's own word: ok, wrong, full, blocked, unknown, wait… */
    class Answer(val status: String, val seconds: Int = 0)

    /** How long the app keeps working when the site cannot be reached. */
    const val GRACE_MS = 7 * 24 * 3_600_000L
    private const val DAY_MS = 24 * 3_600_000L
    /** After no answer. */
    private const val RETRY_MS = 3_600_000L
    /** Closing and opening within this time counts as one opening. */
    private const val AGAIN_MS = 5 * 60_000L
    /** How often to look at the clock; this alone does not use the network. */
    private const val LOOK_MS = 15 * 60_000L

    /** Comes from access.properties, which is not in the repository. Without it the app needs no code. */
    internal var url = BuildConfig.ACCESS_URL
    /** Tests replace this. */
    internal var send: (Map<String, String>) -> JSONObject = ::post

    private val scope: CoroutineScope = MainScope()
    private val handler = Handler(Looper.getMainLooper())
    private var screen: Activity? = null
    private var asking: Job? = null
    /** When to ask next, in time since the TV started; 0 = now. */
    private var askAt = 0L
    private var askedAt = 0L
    private var screens = 0
    private val tick = object : Runnable {
        override fun run() { screen?.let(::ask); handler.postDelayed(this, LOOK_MS) }
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("access", Context.MODE_PRIVATE)

    fun state(ctx: Context, now: Long = System.currentTimeMillis()): State {
        val p = prefs(ctx)
        return when {
            url.isEmpty() -> State.OPEN
            p.getBoolean("blocked", false) -> State.BLOCKED
            p.getString("token", null) == null -> State.NEW
            now - p.getLong("okAt", 0) > GRACE_MS -> State.STALE
            else -> State.OPEN
        }
    }

    /** False when the code screen has to come first; it is then already on its way. */
    fun allow(a: Activity): Boolean {
        if (state(a) == State.OPEN) return true
        a.startActivity(Intent(a, LockActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        @Suppress("DEPRECATION") a.overridePendingTransition(0, 0)
        return false
    }

    /** Sends a typed code. Throws [IOException] when there is no proper answer. */
    suspend fun activate(ctx: Context, code: String): Answer {
        val app = ctx.applicationContext
        val o = request(mapOf(
            "code" to code, "device" to device(app), "model" to model(), "version" to BuildConfig.VERSION_NAME,
        ))
        val answer = answer(o)
        if (answer.status == "ok") {
            val token = o.optString("token").ifEmpty { throw IOException("no token") }
            prefs(app).edit().putString("token", token).putLong("okAt", System.currentTimeMillis()).remove("blocked").apply()
            asked()
        }
        return answer
    }

    /** Asks whether this TV may go on, and remembers the answer. Throws [IOException] when there is no proper answer. */
    suspend fun check(ctx: Context) {
        val app = ctx.applicationContext
        val token = prefs(app).getString("token", null) ?: return
        val answer = answer(request(mapOf("token" to token, "version" to BuildConfig.VERSION_NAME)))
        // A new code was typed while this was on its way
        if (prefs(app).getString("token", null) != token) return
        when (answer.status) {
            "ok" -> prefs(app).edit().putLong("okAt", System.currentTimeMillis()).remove("blocked").apply()
            "blocked" -> prefs(app).edit().putBoolean("blocked", true).apply()
            "unknown" -> prefs(app).edit().remove("token").remove("okAt").remove("blocked").apply()
        }
    }

    /** Opens the update files. Throws [IOException] when the site does not give it. */
    suspend fun filesKey(ctx: Context): ByteArray {
        val token = prefs(ctx).getString("token", null) ?: throw IOException("no access")
        val o = request(mapOf("token" to token, "version" to BuildConfig.VERSION_NAME, "files" to "1"))
        val key = o.optString("key")
        if (answer(o).status != "ok" || !key.matches(Regex("[0-9a-f]{64}"))) throw IOException("no key")
        return key.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }

    private fun answer(o: JSONObject): Answer {
        val status = o.optString("status")
        if (o.optString("app") != "bambi" || status in listOf("", "error", "setup")) throw IOException(status.ifEmpty { "?" })
        return Answer(status, o.optInt("seconds"))
    }

    private suspend fun request(fields: Map<String, String>): JSONObject = withContext(Dispatchers.IO) { send(fields) }

    private fun post(fields: Map<String, String>): JSONObject {
        val body = fields.entries.joinToString("&") { it.key + "=" + URLEncoder.encode(it.value, "UTF-8") }.toByteArray()
        var at = URL(url)
        repeat(4) {
            val c = at.openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 15_000
                c.readTimeout = 15_000
                c.instanceFollowRedirects = false // it would turn the POST into a GET
                c.requestMethod = "POST"
                c.doOutput = true
                c.setRequestProperty("User-Agent", "BAMBI.TV")
                c.setFixedLengthStreamingMode(body.size)
                c.outputStream.use { it.write(body) }
                val code = c.responseCode
                if (code in 300..399) {
                    val next = URL(at, c.getHeaderField("Location") ?: throw IOException("HTTP $code"))
                    // The code may move between "www" and without it, but never to another site or to an open connection
                    if (next.protocol != at.protocol || next.host.removePrefix("www.") != at.host.removePrefix("www.")) throw IOException("HTTP $code")
                    at = next
                    return@repeat
                }
                val text = (if (code < 400) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
                return try { JSONObject(text) } catch (e: JSONException) { throw IOException("HTTP $code") }
            } finally {
                c.disconnect()
            }
        }
        throw IOException("redirects")
    }

    /** The same for this app on this TV, also after installing it again; the site never sees the TV's own number. */
    @SuppressLint("HardwareIds")
    private fun device(ctx: Context): String {
        val id = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ANDROID_ID)
            ?: prefs(ctx).getString("device", null) ?: java.util.UUID.randomUUID().toString().also { prefs(ctx).edit().putString("device", it).apply() }
        return MessageDigest.getInstance("SHA-256").digest("bambi:$id".toByteArray()).take(16).joinToString("") { "%02x".format(it) }
    }

    private fun model(): String = Build.MODEL.orEmpty().let {
        if (it.startsWith(Build.MANUFACTURER.orEmpty(), ignoreCase = true)) it else "${Build.MANUFACTURER} $it"
    }.take(60)

    // ---- while the app is open ----

    private fun asked(next: Long = DAY_MS) {
        askedAt = SystemClock.elapsedRealtime()
        askAt = askedAt + next
    }

    private fun ask(a: Activity) {
        if (a is LockActivity || url.isEmpty() || asking?.isActive == true) return
        if (SystemClock.elapsedRealtime() < askAt) return
        asked()
        asking = scope.launch {
            try { check(a) } catch (e: IOException) { asked(RETRY_MS); return@launch } // the days of grace go on
            val now = screen ?: return@launch
            if (now !is LockActivity && !(now is HomeActivity && now.isOpening)) allow(now)
        }
    }

    override fun onActivityStarted(a: Activity) {
        // From none to one: the app was just opened, or came back
        if (screens++ == 0 && SystemClock.elapsedRealtime() - askedAt > AGAIN_MS) askAt = 0
        // The opening animation asks by itself when it ends
        if (a !is LockActivity && !(a is HomeActivity && a.isOpening)) allow(a)
    }

    override fun onActivityResumed(a: Activity) {
        screen = a
        handler.removeCallbacks(tick)
        tick.run()
    }

    override fun onActivityPaused(a: Activity) {
        if (screen !== a) return
        screen = null
        handler.removeCallbacks(tick)
    }

    internal fun forget() { screens = 0; askAt = 0; askedAt = 0; asking?.cancel(); screen = null; handler.removeCallbacks(tick) }

    override fun onActivityCreated(a: Activity, state: Bundle?) {}
    override fun onActivityStopped(a: Activity) { screens = (screens - 1).coerceAtLeast(0) }
    override fun onActivitySaveInstanceState(a: Activity, out: Bundle) {}
    override fun onActivityDestroyed(a: Activity) {}
}
