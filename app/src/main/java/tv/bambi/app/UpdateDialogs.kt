package tv.bambi.app

import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import java.io.IOException

fun AppCompatActivity.checkForUpdate(asked: Boolean) {
    val store = Store(this)
    lifecycleScope.launch {
        val update = try {
            Updater.check()
        } catch (e: IOException) {
            if (asked) toast("לא הצלחנו לבדוק. כדאי לנסות שוב מאוחר יותר.")
            return@launch
        }
        store.updateCheckedAt = System.currentTimeMillis()
        when {
            update == null -> if (asked) toast("זו הגרסה החדשה ביותר")
            // Never pop up over the player
            lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) -> offer(update)
            else -> store.updateCheckedAt = 0
        }
    }
}

private fun AppCompatActivity.offer(u: Updater.Update) = showMenu(this, "יש גרסה חדשה: ${u.name}", listOf(
    Item("לעדכן עכשיו") { update(u) },
    Item("לא עכשיו") {},
), u.notes)

private fun AppCompatActivity.update(u: Updater.Update) {
    val dialog = showMenu(this, "מוריד את העדכון…", emptyList())
    val title = dialog.findViewById<TextView>(R.id.title)!!
    val job = lifecycleScope.launch {
        try {
            val apk = Updater.download(applicationContext, u) { title.text = "מוריד את העדכון… $it%" }
            if (!Updater.install(this@update, apk)) toast("הטלוויזיה הזו לא מאפשרת להתקין מכאן")
        } catch (e: IOException) {
            toast(if (Access.state(this@update) in listOf(Access.State.NEW, Access.State.BLOCKED)) "כדי לעדכן צריך קוד גישה פעיל" else "ההורדה לא הצליחה (${why(e)}). כדאי לנסות שוב.")
        } finally {
            dialog.dismiss()
        }
    }
    dialog.setOnCancelListener { job.cancel() }
}

/** Short enough to read out over the phone. */
private fun why(e: IOException) = when (val m = e.message.orEmpty()) {
    "no key" -> "האתר לא שלח מפתח"
    "checksum" -> "הקובץ לא תקין"
    "error" -> "שגיאה באתר"
    else -> if (m.startsWith("HTTP")) m else e.javaClass.simpleName
}

private fun AppCompatActivity.toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
