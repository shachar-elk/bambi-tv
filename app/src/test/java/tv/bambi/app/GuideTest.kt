package tv.bambi.app

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GuideTest {
    @Test fun readsGuide() {
        val g = Guide.parse("""{"updated":1,"channels":{"Kan11.il":[[100,200,"חדשות","תקציר"],[200,260,"סרט",""]]}}""")
        assertEquals(Programme(100_000, 200_000, "חדשות", "תקציר"), g.getValue("Kan11.il")[0])
        assertEquals(50, g.getValue("Kan11.il")[0].progress(150_000))
        assertTrue(g.getValue("Kan11.il")[1].isOn(200_000))
    }

    /** The guide actually published for the app; needs network. */
    @Test fun publishedGuideCoversTheLiveChannels() {
        Guide.forget()
        val g = Guide.parse(Repo.downloadGzip("https://github.com/shachar-elk/bambi-tv/releases/download/guide/guide.json.gz"))
        val now = System.currentTimeMillis()
        for (id in Hebrew.live) {
            val on = g[id]?.firstOrNull { it.isOn(now) }
            println("published $id: ${on?.title}")
            assertNotNull(id, on)
        }
    }

    @Test fun splitsDaysAtFiveInTheMorning() {
        fun at(day: Int, hour: Int) = java.util.Calendar.getInstance().apply { clear(); set(2026, 11, day, hour, 0) }.timeInMillis
        val evening = Days(at(25, 20))
        assertEquals(listOf(at(26, 5), at(27, 5)), listOf(evening.split, evening.end))
        assertEquals("מחר", evening.second)
        val night = Days(at(26, 2))
        assertEquals(listOf(at(26, 5), at(27, 5)), listOf(night.split, night.end))
        assertEquals(listOf("הלילה", "היום"), listOf(night.first, night.second))
        assertEquals(at(27, 5), Days(at(26, 4)).split)
    }

    @Test fun readsUpdate() {
        val u = Updater.parse("""{"versionCode":3,"versionName":"1.2","notes":"x","sha256":"ab"}""")
        assertEquals(3, u.code)
        assertThrows(java.io.IOException::class.java) { Updater.parse("<html>") }
    }
}
