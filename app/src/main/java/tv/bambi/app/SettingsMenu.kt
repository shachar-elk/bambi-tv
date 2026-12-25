package tv.bambi.app

import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import java.io.IOException

/** [afterReset] runs once the original channel list is back. */
fun AppCompatActivity.settings(afterReset: () -> Unit) {
    val store = Store(this)
    fun again() = settings(afterReset)
    val on = store.startOnLast
    showMenu(this, "הגדרות", listOf(
        Item("בפתיחה, ישר לערוץ האחרון: " + if (on) "פעיל" else "כבוי") { store.startOnLast = !on; again() },
        Item("לפתוח את האפליקציה במועדפים: " + if (store.startOnFavourites) "פעיל" else "כבוי") {
            store.startOnFavourites = !store.startOnFavourites; again()
        },
        Item("״עדיין צופה?״: " + if (store.askAfterHours == 0) "כבוי" else "אחרי ${store.askAfterHours} שעות") {
            showMenu(this, "מתי לשאול ״עדיין צופה?״", listOf(2, 3, 4, 6, 0).map { h ->
                Item((if (h == 0) "לא לשאול" else "אחרי $h שעות") + if (h == store.askAfterHours) "  ✓" else "") { store.askAfterHours = h; again() }
            }, "אם לא לוחצים על השלט במשך הזמן הזה, ואין תשובה, השידור נעצר.")
        },
        Item("תזכורות: " + Reminders.all(this).size.let { if (it == 0) "אין" else "$it" }) { reminders() },
        Item("עדכון קישורי הערוצים") { refreshChannels(force = true) },
        Item("בדיקה אם יש גרסה חדשה") { checkForUpdate(asked = true) },
        Item("חזרה לרשימת הערוצים המקורית") {
            showMenu(this, "למחוק את הרשימה ולהתחיל מחדש?", listOf(
                Item("לא, להשאיר") {},
                Item("כן, להתחיל מחדש") { store.reset(); refreshChannels(force = false); afterReset() },
            ))
        },
        Item("גרסה ${BuildConfig.VERSION_NAME} · סגירה") {},
    ))
}

private fun AppCompatActivity.reminders() {
    val store = Store(this)
    val list = Reminders.all(this)
    if (list.isEmpty()) return toast("אין תזכורות. קובעים אותן בלוח השידורים, בלחיצה על תוכנית.")
    val names = store.channels.associate { it.id to it.label }
    showMenu(this, "תזכורות", list.take(7).map { r ->
        Item("${Reminders.moment(r.start)}  ·  ${r.title}  ·  ${names[r.channelId].orEmpty()}") {
            showMenu(this, r.title, listOf(
                Item("להשאיר") { reminders() },
                Item("לבטל את התזכורת") { Reminders.remove(this, r); toast("התזכורת בוטלה") },
            ))
        }
    } + Item("סגירה") {})
}

fun AppCompatActivity.refreshChannels(force: Boolean) {
    val store = Store(this)
    lifecycleScope.launch {
        var failed = false
        val latest = store.channels.map { it.country }.filter { it.isNotEmpty() }.distinct().flatMap { code ->
            try {
                Repo.country(applicationContext, code, force)
            } catch (e: IOException) {
                failed = true
                emptyList()
            }
        }
        store.refresh(latest)
        if (force) Toast.makeText(
            this@refreshChannels, if (failed) "אין חיבור לאינטרנט. הקישורים לא עודכנו." else "הקישורים עודכנו", Toast.LENGTH_LONG,
        ).show()
    }
}

private fun AppCompatActivity.toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
