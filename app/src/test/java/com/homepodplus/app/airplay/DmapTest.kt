package com.homepodplus.app.airplay

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer

class DmapTest {
    private fun track(title: String) = TrackInfo(title, "歌手", "专辑", 200_000, 5_000, 1_000, true, ByteArray(1))

    @Test
    fun encodesSongAsOneContainer() {
        val buf = ByteBuffer.wrap(Dmap.encode(track("晴天")))
        fun tag() = String(ByteArray(4).also { buf.get(it) }, Charsets.US_ASCII)
        assertEquals("mlit", tag())
        assertEquals(buf.capacity() - 8, buf.int)
        val items = LinkedHashMap<String, ByteArray>()
        while (buf.hasRemaining()) items[tag()] = ByteArray(buf.int).also { buf.get(it) }
        assertEquals("mikd", items.keys.first())
        assertEquals("晴天", String(items["minm"]!!))
        assertEquals("歌手", String(items["asar"]!!))
        assertEquals("专辑", String(items["asal"]!!))
        assertEquals(200_000, ByteBuffer.wrap(items["astm"]!!).int)
        assertArrayEquals(byteArrayOf(0, 1), items["asac"])
    }

    @Test
    fun positionAdvancesOnlyWhilePlaying() {
        assertEquals(7_000, track("a").positionNow(3_000))
        assertEquals(5_000, TrackInfo("a", "", "", 0, 5_000, 1_000, false, null).positionNow(3_000))
    }

    @Test
    fun clockWrapsAround32Bits() {
        val c = TrackClock(rtpNow = 44_100, positionMs = 2_000, durationMs = 3_000, rate = 44_100)
        assertEquals(0x1_0000_0000L - 44_100, c.start)
        assertEquals(88_200, c.end)
        assertEquals(88_200, c.drift(TrackClock(132_300, 2_000, 3_000, 44_100)))
        assertEquals(0, c.drift(TrackClock(88_200, 3_000, 3_000, 44_100)))
    }
}
