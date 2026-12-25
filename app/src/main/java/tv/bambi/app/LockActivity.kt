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
class LockActivity : AppCompatActivity() {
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
            Access.State.BLOCKED -> "הגישה בוטלה"
            Access.State.STALE -> "צריך חיבור לאינטרנט"
            else -> "קוד גישה"
        }
        keys.isVisible = state != Access.State.STALE
        findViewById<View>(R.id.code).isVisible = keys.isVisible
        again.isVisible = state == Access.State.BLOCKED || state == Access.State.STALE
        say(when (state) {
            Access.State.BLOCKED -> "אפשר להקליד קוד חדש. אם הגישה תוחזר, האפליקציה תיפתח לבד."
            Access.State.STALE -> "כבר שבוע לא הצלחנו לבדוק את הגישה. כשהחיבור יחזור, האפליקציה תיפתח לבד."
            else -> "מקלידים את 8 הספרות פעם אחת, והטלוויזיה זוכרת."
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
        say("בודק את הקוד…")
        lifecycleScope.launch {
            try {
                val answer = Access.activate(this@LockActivity, code)
                if (answer.status == "ok") return@launch enter()
                show("")
                say(when (answer.status) {
                    "wrong" -> "הקוד לא נכון. כדאי לבדוק ולנסות שוב."
                    "full" -> "הקוד כבר פעיל במספר הטלוויזיות המותר."
                    "blocked" -> "הקוד הזה חסום."
                    "wait" -> ((answer.seconds + 59) / 60).let { "יותר מדי ניסיונות. אפשר לנסות שוב " + if (it <= 1) "בעוד דקה." else "בעוד $it דקות." }
                    else -> "משהו השתבש (${answer.status}). כדאי לנסות שוב."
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
        if (asked) say("בודק…")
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
        say("אין תשובה מהאתר של הקודים" + (why?.let { " ($it)" } ?: "") + ". כדאי לבדוק את האינטרנט ולנסות שוב.")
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
        const val DELETE = "מחיקה"
    }
}
