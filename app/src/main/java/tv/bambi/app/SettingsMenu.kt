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
    showMenu(this, tr("הגדרות", "Settings"), listOf(
        // In both languages, so that whoever switched by mistake finds the way back
        Item(tr("שפה / Language: עברית", "Language / שפה: English")) {
            showMenu(this, "שפה / Language", listOf(false to "עברית", true to "English").map { (english, name) ->
                Item(name + if (english == Lang.english) "  ✓" else "") { if (english != Lang.english) { Lang.choose(this, english); recreate() } }
            })
        },
        Item(tr("בפתיחה, ישר לערוץ האחרון: ", "Start on the last channel: ") + if (on) tr("פעיל", "On") else tr("כבוי", "Off")) { store.startOnLast = !on; again() },
        Item(tr("לפתוח את האפליקציה במועדפים: ", "Start in favorites: ") + if (store.startOnFavourites) tr("פעיל", "On") else tr("כבוי", "Off")) {
            store.startOnFavourites = !store.startOnFavourites; again()
        },
        Item(tr("״עדיין צופה?״: ", "“Still watching?”: ") + if (store.askAfterHours == 0) tr("כבוי", "Off") else tr("אחרי ${store.askAfterHours} שעות", "after ${store.askAfterHours} hours")) {
            showMenu(this, tr("מתי לשאול ״עדיין צופה?״", "When to ask “Still watching?”"), listOf(2, 3, 4, 6, 0).map { h ->
                Item((if (h == 0) tr("לא לשאול", "Never ask") else tr("אחרי $h שעות", "After $h hours")) + if (h == store.askAfterHours) "  ✓" else "") { store.askAfterHours = h; again() }
            }, tr("אם לא לוחצים על השלט במשך הזמן הזה, ואין תשובה, השידור נעצר.", "If the remote is not used for this long and nobody answers, the broadcast stops."))
        },
        Item(tr("תזכורות: ", "Reminders: ") + Reminders.all(this).size.let { if (it == 0) tr("אין", "none") else "$it" }) { reminders() },
        Item(tr("עדכון קישורי הערוצים", "Update channel links")) { refreshChannels(force = true) },
        Item(tr("בדיקה אם יש גרסה חדשה", "Check for a new version")) { checkForUpdate(asked = true) },
        Item(tr("חזרה לרשימת הערוצים המקורית", "Restore the original channel list")) {
            showMenu(this, tr("למחוק את הרשימה ולהתחיל מחדש?", "Delete the list and start over?"), listOf(
                Item(tr("לא, להשאיר", "No, keep it")) {},
                Item(tr("כן, להתחיל מחדש", "Yes, start over")) { store.reset(); refreshChannels(force = false); afterReset() },
            ))
        },
        Item(tr("גרסה ${BuildConfig.VERSION_NAME} · סגירה", "Version ${BuildConfig.VERSION_NAME} · Close")) {},
    ))
}

private fun AppCompatActivity.reminders() {
    val store = Store(this)
    val list = Reminders.all(this)
    if (list.isEmpty()) return toast(tr("אין תזכורות. קובעים אותן בלוח השידורים, בלחיצה על תוכנית.", "No reminders. Set them in the TV guide by pressing OK on a program."))
    val names = store.channels.associate { it.id to it.label }
    showMenu(this, tr("תזכורות", "Reminders"), list.take(7).map { r ->
        Item("${Reminders.moment(r.start)}  ·  ${r.title.inLine}  ·  ${names[r.channelId].orEmpty()}") {
            showMenu(this, r.title, listOf(
                Item(tr("להשאיר", "Keep it")) { reminders() },
                Item(tr("לבטל את התזכורת", "Cancel the reminder")) { Reminders.remove(this, r); toast(tr("התזכורת בוטלה", "Reminder canceled")) },
            ))
        }
    } + Item(tr("סגירה", "Close")) {})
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
            this@refreshChannels, if (failed) tr("אין חיבור לאינטרנט. הקישורים לא עודכנו.", "No internet connection. The links were not updated.") else tr("הקישורים עודכנו", "The links are up to date"), Toast.LENGTH_LONG,
        ).show()
    }
}

private fun AppCompatActivity.toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
