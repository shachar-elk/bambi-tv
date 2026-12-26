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
    showMenu(this, tr("הגדרות", "Settings", "الإعدادات"), listOf(
        Item("שפה · اللغة · Language: ${Lang.names[Lang.code]}") { chooseLanguage() },
        Item(tr("מדינות במסך הראשי: ", "Countries on the main screen: ", "بلدان الشاشة الرئيسية: ") + store.homeCountries.joinToString(", ") { Repo.countryName(this, it) }) {
            (this as Screen).go(CountriesActivity::class.java, CountriesOver::class.java)
        },
        Item(tr("בפתיחה, ישר לערוץ האחרון: ", "Start on the last channel: ", "البدء بآخر قناة: ") + if (on) tr("פעיל", "On", "مفعّل") else tr("כבוי", "Off", "معطّل")) { store.startOnLast = !on; again() },
        Item(tr("לפתוח את האפליקציה במועדפים: ", "Start in favorites: ", "البدء بالمفضلة: ") + if (store.startOnFavourites) tr("פעיל", "On", "مفعّل") else tr("כבוי", "Off", "معطّل")) {
            store.startOnFavourites = !store.startOnFavourites; again()
        },
        Item(tr("״עדיין צופה?״: ", "“Still watching?”: ", "«هل ما زلتم تشاهدون؟»: ") + if (store.askAfterHours == 0) tr("כבוי", "Off", "معطّل") else tr("אחרי ${store.askAfterHours} שעות", "after ${store.askAfterHours} hours", arabicHours(store.askAfterHours))) {
            showMenu(this, tr("מתי לשאול ״עדיין צופה?״", "When to ask “Still watching?”", "متى نسأل «هل ما زلتم تشاهدون؟»"), listOf(2, 3, 4, 6, 0).map { h ->
                Item((if (h == 0) tr("לא לשאול", "Never ask", "عدم السؤال") else tr("אחרי $h שעות", "After $h hours", arabicHours(h))) + if (h == store.askAfterHours) "  ✓" else "") { store.askAfterHours = h; again() }
            }, tr("אם לא לוחצים על השלט במשך הזמן הזה, ואין תשובה, השידור נעצר.", "If the remote is not used for this long and nobody answers, the broadcast stops.", "إذا لم يُستخدم جهاز التحكم طوال هذه المدة ولم تصل إجابة، يتوقف البث."))
        },
        Item(tr("תזכורות: ", "Reminders: ", "التذكيرات: ") + Reminders.all(this).size.let { if (it == 0) tr("אין", "none", "لا يوجد") else "$it" }) { reminders() },
        Item(tr("עדכון קישורי הערוצים", "Update channel links", "تحديث روابط القنوات")) { refreshChannels(force = true) },
        Item(tr("בדיקה אם יש גרסה חדשה", "Check for a new version", "البحث عن إصدار جديد")) { checkForUpdate(asked = true) },
        Item(tr("חזרה לרשימת הערוצים המקורית", "Restore the original channel list", "استعادة قائمة القنوات الأصلية")) {
            showMenu(this, tr("למחוק את הרשימה ולהתחיל מחדש?", "Delete the list and start over?", "حذف القائمة والبدء من جديد؟"), listOf(
                Item(tr("לא, להשאיר", "No, keep it", "لا، إبقاؤها")) {},
                Item(tr("כן, להתחיל מחדש", "Yes, start over", "نعم، البدء من جديد")) {
                    lifecycleScope.launch {
                        try {
                            store.reset(Repo.forHome(applicationContext, store.homeCountries))
                            refreshChannels(force = false); afterReset()
                        } catch (e: IOException) {
                            toast(tr("אין חיבור לאינטרנט. הרשימה לא השתנתה.", "No internet connection. The list was not changed.", "لا يوجد اتصال بالإنترنت. لم تتغير القائمة."))
                        }
                    }
                },
            ))
        },
        Item(tr("גרסה ${BuildConfig.VERSION_NAME} · סגירה", "Version ${BuildConfig.VERSION_NAME} · Close", "الإصدار ${BuildConfig.VERSION_NAME} · إغلاق")) {},
    ))
}

private fun arabicHours(n: Int) = if (n == 2) "بعد ساعتين" else "بعد $n ساعات"

private fun AppCompatActivity.reminders() {
    val store = Store(this)
    val list = Reminders.all(this)
    if (list.isEmpty()) return toast(tr("אין תזכורות. קובעים אותן בלוח השידורים, בלחיצה על תוכנית.", "No reminders. Set them in the TV guide by pressing OK on a program.", "لا توجد تذكيرات. يمكن ضبطها من دليل البرامج بالضغط على برنامج."))
    val names = store.channels.associate { it.id to it.label }
    showMenu(this, tr("תזכורות", "Reminders", "التذكيرات"), list.take(7).map { r ->
        Item("${Reminders.moment(r.start)}  ·  ${r.title.inLine}  ·  ${names[r.channelId].orEmpty()}") {
            showMenu(this, r.title, listOf(
                Item(tr("להשאיר", "Keep it", "إبقاؤه")) { reminders() },
                Item(tr("לבטל את התזכורת", "Cancel the reminder", "إلغاء التذكير")) { Reminders.remove(this, r); toast(tr("התזכורת בוטלה", "Reminder canceled", "أُلغي التذكير")) },
            ))
        }
    } + Item(tr("סגירה", "Close", "إغلاق")) {})
}

fun AppCompatActivity.refreshChannels(force: Boolean) {
    val store = Store(this)
    lifecycleScope.launch {
        var failed = false
        val latest = store.channels.map { if (it.home) it.from else it.country }.filter { it.isNotEmpty() }.distinct().flatMap { code ->
            try {
                Repo.country(applicationContext, code, force)
            } catch (e: IOException) {
                failed = true
                emptyList()
            }
        }
        store.refresh(latest)
        if (force) Toast.makeText(
            this@refreshChannels, if (failed) tr("אין חיבור לאינטרנט. הקישורים לא עודכנו.", "No internet connection. The links were not updated.", "لا يوجد اتصال بالإنترنت. لم تُحدَّث الروابط.") else tr("הקישורים עודכנו", "The links are up to date", "تم تحديث الروابط"), Toast.LENGTH_LONG,
        ).show()
    }
}

private fun AppCompatActivity.toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
