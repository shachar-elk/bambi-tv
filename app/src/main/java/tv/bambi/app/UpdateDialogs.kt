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
            if (asked) toast(tr("לא הצלחנו לבדוק. כדאי לנסות שוב מאוחר יותר.", "Could not check. Try again later.", "تعذّر التحقق. حاولوا مرة أخرى لاحقًا."))
            return@launch
        }
        store.updateCheckedAt = System.currentTimeMillis()
        when {
            update == null -> if (asked) toast(tr("זו הגרסה החדשה ביותר", "This is the newest version", "هذا هو أحدث إصدار"))
            // Never pop up over the player
            lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) -> offer(update)
            else -> store.updateCheckedAt = 0
        }
    }
}

private fun AppCompatActivity.offer(u: Updater.Update) = showMenu(this, tr("יש גרסה חדשה: ${u.name}", "New version: ${u.name}", "إصدار جديد: ${u.name}"), listOf(
    Item(tr("לעדכן עכשיו", "Update now", "تحديث الآن")) { update(u) },
    Item(tr("לא עכשיו", "Not now", "ليس الآن")) {},
), u.notes)

private fun AppCompatActivity.update(u: Updater.Update) {
    val dialog = showMenu(this, tr("מוריד את העדכון…", "Downloading the update…", "جارٍ تنزيل التحديث…"), emptyList())
    val title = dialog.findViewById<TextView>(R.id.title)!!
    val job = lifecycleScope.launch {
        try {
            val apk = Updater.download(applicationContext, u) { title.text = tr("מוריד את העדכון… $it%", "Downloading the update… $it%", "جارٍ تنزيل التحديث… $it%") }
            if (!Updater.install(this@update, apk)) toast(tr("הטלוויזיה הזו לא מאפשרת להתקין מכאן", "This TV does not allow installing from here", "هذا التلفاز لا يسمح بالتثبيت من هنا"))
        } catch (e: IOException) {
            toast(if (Access.state(this@update) in listOf(Access.State.NEW, Access.State.BLOCKED)) tr("כדי לעדכן צריך קוד גישה פעיל", "Updating needs an active access code", "يتطلب التحديث رمز دخول فعالًا") else tr("ההורדה לא הצליחה (${why(e)}). כדאי לנסות שוב.", "The download failed (${why(e)}). Try again.", "فشل التنزيل (${why(e)}). حاولوا مرة أخرى."))
        } finally {
            dialog.dismiss()
        }
    }
    dialog.setOnCancelListener { job.cancel() }
}

/** Short enough to read out over the phone. */
private fun why(e: IOException) = when (val m = e.message.orEmpty()) {
    "no key" -> tr("האתר לא שלח מפתח", "the site sent no key", "لم يرسل الموقع مفتاحًا")
    "checksum" -> tr("הקובץ לא תקין", "the file is damaged", "الملف تالف")
    "error" -> tr("שגיאה באתר", "site error", "خطأ في الموقع")
    else -> if (m.startsWith("HTTP")) m else e.javaClass.simpleName
}

private fun AppCompatActivity.toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
