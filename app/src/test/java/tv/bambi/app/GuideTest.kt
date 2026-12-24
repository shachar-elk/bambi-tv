package tv.bambi.app

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Runs on real answers of both schedule pages, recorded by the iptv-org/epg project. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GuideTest {
    private fun sample(name: String) = javaClass.getResource("/$name")!!.readText()

    @Test fun readsYes() {
        val p = Guide.parseYes(sample("yes.json"))
        assertEquals("הבית", p[0].title)
        assertTrue(p[0].text.startsWith("דרמת מתח סוחפת"))
        assertEquals(Guide.time("2025-01-29T23:52:00Z"), p[0].start)
        assertEquals(99 * 60_000L, p[0].end - p[0].start)
    }

    @Test fun readsFreeTv() {
        val p = Guide.parseFreeTv(sample("freetv.json"))
        assertEquals("בוש 4 - פרק 3", p[0].title)
        assertEquals(51 * 60_000L, p[0].end - p[0].start)
    }

    @Test fun readsTimes() {
        assertEquals(1735689600000L, Guide.time("2025-01-01T00:00:00Z"))
        assertEquals(1735689600000L, Guide.time("2025-01-01T02:00:00.000+02:00"))
        assertEquals(1735689600000L, Guide.time("2025-01-01T00:00:00"))
        assertNull(Guide.time("later"))
    }

    @Test fun removesRepeatsAndOverlaps() {
        fun p(s: Long, e: Long, t: String) = Programme(s, e, t, "")
        assertEquals(listOf(p(0, 8, "a"), p(8, 20, "b")), Guide.tidy(listOf(p(8, 20, "b"), p(0, 10, "a"), p(0, 10, "a"))))
    }

    @Test fun readsUpdate() {
        val u = Updater.parse("""{"versionCode":3,"versionName":"1.2","notes":"x","sha256":"ab"}""")
        assertEquals(3, u.code)
        assertThrows(java.io.IOException::class.java) { Updater.parse("<html>") }
    }
}
