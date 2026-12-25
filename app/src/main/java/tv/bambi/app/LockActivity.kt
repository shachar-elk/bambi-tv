package tv.bambi.app

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.widget.GridLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.doOnLayout
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException

/** Asks for the access code; also what a TV shows whose access was turned off. */
class LockActivity : Screen() {
    private lateinit var keys: GridLayout
    private lateinit var message: TextView
    private lateinit var again: View
    private var code = ""
    private var busy = false
    private var waiting: Job? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContentView(R.layout.lock)
        keys = findViewById(R.id.keys)
        message = findViewById(R.id.message)
        again = findViewById(R.id.again)
        for (k in listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "", "0", DELETE)) {
            val key = LayoutInflater.from(this).inflate(R.layout.key, keys, false) as TextView
            key.layoutParams = GridLayout.LayoutParams().apply {
                rowSpec = GridLayout.spec(GridLayout.UNDEFINED, GridLayout.CENTER); width = dp(92); height = dp(60); setMargins(dp(5), dp(5), dp(5), dp(5))
            }
            key.text = k
            key.textSize = if (k == DELETE) 17f else 26f
            if (k.isEmpty()) { key.isInvisible = true; key.isFocusable = false }
            key.setOnClickListener { if (k == DELETE) delete() else type(k) }
            keys.addView(key)
        }
        again.setOnClickListener { if (code.length == LENGTH) send() else recheck(asked = true) }
        findViewById<View>(R.id.update).setOnClickListener { checkForUpdate(asked = true) }
        findViewById<TextView>(R.id.language).apply {
            text = tr("English", "עברית") // offered in the language it switches to
            setOnClickListener { Lang.choose(context, !Lang.english); recreate() }
        }
        show(state?.getString("code").orEmpty())
        explain()
        message.doOnLayout { it.post { if (keys.isVisible) keys.getChildAt(4).requestFocus() else again.requestFocus() } } // needs a size first
    }

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()

    override fun onStart() {
        super.onStart()
        // Opens by itself as soon as the access is turned on again
        waiting = lifecycleScope.launch {
            var times = 0
            while (true) { if (!busy && code.isEmpty()) recheck(asked = false); delay(if (times++ < 10) 60_000 else 15 * 60_000) }
        }
    }

    override fun onStop() {
        super.onStop()
        waiting?.cancel()
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString("code", code)
    }

    /** What the screen says before anything is typed. */
    private fun explain() {
        val state = Access.state(this)
        findViewById<TextView>(R.id.title).text = when (state) {
            Access.State.BLOCKED -> tr("הגישה בוטלה", "Access is off")
            Access.State.STALE -> tr("צריך חיבור לאינטרנט", "Internet needed")
            else -> tr("קוד גישה", "Access code")
        }
        keys.isVisible = state != Access.State.STALE
        findViewById<View>(R.id.code).isVisible = keys.isVisible
        again.isVisible = state == Access.State.BLOCKED || state == Access.State.STALE
        say(when (state) {
            Access.State.BLOCKED -> tr("אפשר להקליד קוד חדש. אם הגישה תוחזר, האפליקציה תיפתח לבד.", "You can type a new code. If access is turned back on, the app opens by itself.")
            Access.State.STALE -> tr("כבר שבוע לא הצלחנו לבדוק את הגישה. כשהחיבור יחזור, האפליקציה תיפתח לבד.", "Access could not be checked for a week. The app opens by itself once the connection is back.")
            else -> tr("מקלידים את 8 הספרות פעם אחת, והטלוויזיה זוכרת.", "Type the 8 digits once, and the TV remembers.")
        })
    }

    private fun say(text: String) { message.text = text }

    private fun show(typed: String) {
        code = typed
        val all = typed.padEnd(LENGTH, '–')
        findViewById<TextView>(R.id.code).text = all.take(4) + "  " + all.drop(4)
    }

    private fun type(digit: String) {
        if (busy || code.length == LENGTH) return
        show(code + digit)
        if (code.length == LENGTH) send()
    }

    private fun delete() {
        if (!busy) show(code.dropLast(1))
    }

    private fun send() {
        if (busy) return
        busy = true
        say(tr("בודק את הקוד…", "Checking the code…"))
        lifecycleScope.launch {
            try {
                val answer = Access.activate(this@LockActivity, code)
                if (answer.status == "ok") return@launch enter()
                show("")
                say(when (answer.status) {
                    "wrong" -> tr("הקוד לא נכון. כדאי לבדוק ולנסות שוב.", "Wrong code. Check it and try again.")
                    "full" -> tr("הקוד כבר פעיל במספר הטלוויזיות המותר.", "This code is already used on as many TVs as it allows.")
                    "blocked" -> tr("הקוד הזה חסום.", "This code is blocked.")
                    "wait" -> ((answer.seconds + 59) / 60).let { if (it <= 1) tr("יותר מדי ניסיונות. אפשר לנסות שוב בעוד דקה.", "Too many attempts. Try again in a minute.") else tr("יותר מדי ניסיונות. אפשר לנסות שוב בעוד $it דקות.", "Too many attempts. Try again in $it minutes.") }
                    else -> tr("משהו השתבש (${answer.status}). כדאי לנסות שוב.", "Something went wrong (${answer.status}). Try again.")
                })
            } catch (e: IOException) {
                noConnection(e)
            } finally {
                busy = false
            }
        }
    }

    private fun recheck(asked: Boolean) {
        if (busy || !again.isVisible || !asked && Access.state(this) == Access.State.NEW) return
        busy = true
        if (asked) say(tr("בודק…", "Checking…"))
        lifecycleScope.launch {
            try {
                Access.check(this@LockActivity)
                if (Access.state(this@LockActivity) == Access.State.OPEN) enter() else explain()
            } catch (e: IOException) {
                if (asked) noConnection(e)
            } finally {
                busy = false
            }
        }
    }

    private fun noConnection(e: IOException) {
        val why = e.message.orEmpty().takeIf { it.startsWith("HTTP") || it in listOf("setup", "error") }
        val reason = why?.let { " ($it)" } ?: ""
        say(tr("אין תשובה מהאתר של הקודים$reason. כדאי לבדוק את האינטרנט ולנסות שוב.", "The access site does not answer$reason. Check the internet connection and try again."))
        again.isVisible = true
        again.requestFocus()
    }

    private fun enter() {
        HomeActivity.skipOpening = true
        startActivity(Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
    }

    // Number keys on the remote work too
    override fun onKeyDown(k: Int, e: KeyEvent): Boolean {
        when (k) {
            in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> type((k - KeyEvent.KEYCODE_0).toString())
            in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> type((k - KeyEvent.KEYCODE_NUMPAD_0).toString())
            KeyEvent.KEYCODE_DEL -> delete()
            else -> return super.onKeyDown(k, e)
        }
        return true
    }

    private companion object {
        const val LENGTH = 8
        val DELETE get() = tr("מחיקה", "Delete")
    }
}
