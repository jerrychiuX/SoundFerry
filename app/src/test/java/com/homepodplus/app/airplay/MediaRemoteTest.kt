package com.homepodplus.app.airplay

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaRemoteTest {
    private fun PValue?.dict() = (this as PValue.DictV).pairs.toMap()

    @Test
    fun nowPlayingKeepsUnicodeNumbersAndArtwork() {
        val art = ByteArray(5_000) { it.toByte() }
        val track = TrackInfo("晴天 🎵", "Beyoncé", "叶惠美", 269_500, 0, 0, true, art)
        val root = Bplist.decode(MediaRemote.nowPlaying(track, 12_250, 1_800_000_000_500)).dict()
        assertEquals("updateMRNowPlayingInfo", (root["type"] as PValue.StrV).s)
        val info = root["params"].dict()["params"].dict().mapKeys { it.key.removePrefix("kMRMediaRemoteNowPlayingInfo") }
        assertEquals("晴天 🎵", (info["Title"] as PValue.StrV).s)
        assertEquals("Beyoncé", (info["Artist"] as PValue.StrV).s)
        assertEquals(269.5, (info["Duration"] as PValue.RealV).v, 0.0)
        assertEquals(12.25, (info["ElapsedTime"] as PValue.RealV).v, 0.0)
        assertEquals(1_800_000_000_500, (info["Timestamp"] as PValue.DateV).unixMs)
        assertArrayEquals(art, (info["ArtworkData"] as PValue.DataV).b)
    }

    @Test
    fun parsesOnlyPlaybackCommands() {
        fun event(type: String, value: String) = MediaRemote.parseCommand(
            Bplist.encode(PValue.DictV(listOf("type" to PValue.StrV(type), "value" to PValue.StrV(value))))
        )
        assertEquals(MediaRemote.Command.PAUSE, event("sendMediaRemoteCommand", "paus"))
        assertEquals(MediaRemote.Command.NEXT, event("sendMediaRemoteCommand", "nitm"))
        assertEquals(null, event("sendMediaRemoteCommand", "dvlc"))
        assertEquals(null, event("other", "play"))
        assertEquals(null, MediaRemote.parseCommand(ByteArray(0)))
    }

    @Test
    fun parsesNumberedCommandsFromHomePod() {
        fun event(number: String) = MediaRemote.parseCommand(
            Bplist.encode(
                PValue.DictV(
                    listOf(
                        "type" to PValue.StrV("sendMediaRemoteCommand"),
                        "modernMediaRemoteCommand" to PValue.StrV(number),
                        "params" to PValue.DictV(emptyList())
                    )
                )
            )
        )
        assertEquals(
            listOf(MediaRemote.Command.PLAY, MediaRemote.Command.PAUSE, MediaRemote.Command.TOGGLE, MediaRemote.Command.PAUSE, MediaRemote.Command.NEXT, MediaRemote.Command.PREVIOUS, null),
            listOf("0", "1", "2", "3", "4", "5", "26").map(::event)
        )
    }

    @Test
    fun readsVolumeReportedBySpeaker() {
        fun event(vararg pairs: Pair<String, PValue>) = MediaRemote.parseVolume(
            Bplist.encode(PValue.DictV(listOf("type" to PValue.StrV("sendMediaRemoteCommand")) + pairs))
        )
        val dvlc = "value" to PValue.StrV("dvlc")
        assertEquals(35f, event(dvlc, "volume" to PValue.RealV(0.35))!!, 0.01f)
        assertEquals(100f, event(dvlc, "params" to PValue.DictV(listOf("volume" to PValue.IntV(1))))!!, 0.01f)
        assertEquals(null, event(dvlc, "volume" to PValue.RealV(-20.0)))
        assertEquals(null, event(dvlc))
        assertEquals(null, event("value" to PValue.StrV("play"), "volume" to PValue.RealV(0.5)))
    }

    @Test
    fun clientIsPlainProtobuf() {
        val root = Bplist.decode(MediaRemote.client("AB", 300)).dict()
        val data = (root["params"].dict()["mrNowPlayingClient"] as PValue.DataV).b
        val expected = byteArrayOf(0x08, 0xAC.toByte(), 0x02, 0x12, 15) + "com.apple.Music".toByteArray() + byteArrayOf(0x3A, 2) + "AB".toByteArray()
        assertArrayEquals(expected, data)
    }
}
