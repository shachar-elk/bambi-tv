package tv.bambi.app

import org.junit.Assert.*
import org.junit.Test

class M3uTest {
    @Test fun parsesAttributesHeadersAndTitle() {
        val list = M3u.parse("""
            #EXTM3U
            #EXTINF:-1 tvg-id="A.fr@SD" tvg-logo="http://x/a,b.png" http-user-agent="UA (KHTML, like Gecko)" group-title="News;Kids",A, the channel (1080p) [Not 24/7]
            #EXTVLCOPT:http-referrer=http://ref/?a=b
            https://x/a.m3u8
            #EXTINF:-1 tvg-id="" group-title="Undefined",No id
            http://x/b.php?id=1
            #EXTINF:-1 tvg-id="R.fr@SD",Rtmp
            rtmp://x/y
            #EXTINF:-1 tvg-id="A.fr@SD",A
            https://x/a2.m3u8
        """.trimIndent().replace("\n", "\r\n"))
        assertEquals(3, list.size)
        val a = list[0]
        assertEquals("A, the channel", a.name)
        assertEquals("http://x/a,b.png", a.logo)
        assertEquals("UA (KHTML, like Gecko)", a.userAgent)
        assertEquals("http://ref/?a=b", a.referrer)
        assertEquals(listOf("News", "Kids"), a.groups)
        assertEquals("fr", a.country)
        assertEquals("http://x/b.php?id=1", list[1].id)
        assertEquals("", list[1].country)
        assertEquals("A.fr@SD", list[2].id)
    }
}
