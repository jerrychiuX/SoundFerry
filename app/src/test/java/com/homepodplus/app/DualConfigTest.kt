package com.homepodplus.app

import com.homepodplus.app.airplay.AirplayDevice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DualConfigTest {
    private fun speaker(n: Int) = SpeakerItemConfig("S$n", "10.0.0.$n")

    @Test
    fun emptyConfigIsNotReady() {
        assertFalse(DualConfig(deviceCount = 1).isConfigured)
        assertTrue(DualConfig(deviceCount = 1).activeSpeakers.isEmpty())
    }

    @Test
    fun selectionSetsCountAndKeepsFourSlots() {
        val c = DualConfig(deviceCount = 2).withSelection(listOf(speaker(1)))
        assertEquals(1, c.deviceCount)
        assertEquals(MAX_SPEAKERS, c.speakers.size)
        assertTrue(c.isConfigured)
    }

    @Test
    fun selectionKeepsTuning() {
        val tuned = DualConfig(deviceCount = 1).withSelection(listOf(speaker(1), speaker(2)))
            .let { c -> c.copy(speakers = c.speakers.mapIndexed { i, s ->
                if (i == 1) s.copy(channel = SpeakerChannel.LEFT, volumeOffset = -20f) else s
            }) }
        val same = tuned.withSelection(listOf(speaker(1), speaker(2)))
        assertEquals(-20f, same.speakers[1].volumeOffset)
        assertEquals(SpeakerChannel.LEFT, same.speakers[1].channel)
        val swapped = tuned.withSelection(listOf(speaker(2), speaker(1)))
        assertEquals(-20f, swapped.speakers[0].volumeOffset)
        assertEquals(SpeakerChannel.LEFT, swapped.speakers[0].channel)
    }

    private fun pair() = DualConfig(deviceCount = 1).withSelection(listOf(speaker(1), speaker(2)))

    private fun levels(r: Pair<DualConfig, Float>) = List(r.first.deviceCount) { r.first.calculateVolume(it, r.second) }

    @Test
    fun speakerVolumeLeavesOthersAlone() {
        val quieter = pair().withSpeakerVolume(0, 20f, 50f)
        assertEquals(50f, quieter.second, 0.01f)
        assertEquals(20f, levels(quieter)[0], 0.01f)
        assertEquals(50f, levels(quieter)[1], 0.01f)
        // 任何一台都可以最响，总音量跟着它
        val louder = quieter.first.withSpeakerVolume(0, 80f, quieter.second)
        assertEquals(80f, louder.second, 0.01f)
        assertEquals(80f, levels(louder)[0], 0.01f)
        assertEquals(50f, levels(louder)[1], 0.01f)
    }

    @Test
    fun masterScalesAndKeepsBalance() {
        val (c, _) = pair().withSpeakerVolume(1, 30f, 60f)
        assertEquals(10f, c.calculateVolume(1, 20f), 0.01f)
        assertEquals(50f, c.calculateVolume(1, 100f), 0.01f)
    }

    @Test
    fun mutingLastSpeakerKeepsBalance() {
        val one = pair().withSpeakerVolume(1, 0f, 40f)
        val none = one.first.withSpeakerVolume(0, 0f, one.second)
        assertEquals(0f, none.second)
        assertEquals(30f, none.first.calculateVolume(0, 30f), 0.01f)
    }

    @Test
    fun keepingOnlyQuietSpeakerDoesNotGetLouder() {
        val (c, master) = pair().withSpeakerVolume(1, 15f, 60f)
        val alone = c.withSelection(listOf(speaker(2))).rebalanced(master)
        assertEquals(15f, alone.second, 0.01f)
        assertEquals(0f, alone.first.speakers[0].volumeOffset, 0.01f)
        val muted = c.withSelection(listOf(speaker(2))).rebalanced(0f)
        assertEquals(0f, muted.second, 0f)
        assertEquals(50f, muted.first.calculateVolume(0, 50f), 0.01f)
    }

    @Test
    fun oldFixedGapBecomesRatio() {
        assertEquals(0f, fixedOffsetToRatio(0f), 0f)
        assertEquals(-40f, fixedOffsetToRatio(-20f), 0f)
        assertEquals(-90f, fixedOffsetToRatio(-80f), 0f)
    }

    @Test
    fun selectionIgnoresDuplicatesOverflowAndEmpty() {
        val c = DualConfig(deviceCount = 1).withSelection((listOf(1, 1) + (2..6)).map(::speaker))
        assertEquals(listOf("S1", "S2", "S3", "S4"), c.activeSpeakers.map { it.name })
        assertEquals(c, c.withSelection(emptyList()))
    }

    private fun scanned(name: String, n: Int, type: String = "_airplay._tcp.local", txt: Map<String, String> = mapOf("model" to "X")) =
        AirplayDevice(name = name, host = "10.0.0.$n", port = 7000, txt = txt, type = type)

    @Test
    fun renamedSpeakerFollowsScan() {
        val c = DualConfig(deviceCount = 1).withSelection(listOf(speaker(1), speaker(2)))
            .let { c -> c.copy(speakers = c.speakers.mapIndexed { i, s ->
                if (i == 1) s.copy(channel = SpeakerChannel.LEFT, volumeOffset = -20f) else s
            }) }
        val r = c.withScannedNames(listOf(scanned("Living Room", 2), scanned("Other", 9)))
        assertEquals(listOf("S1", "Living Room"), r.activeSpeakers.map { it.name })
        assertEquals(c.speakers[1].copy(name = "Living Room"), r.speakers[1])
        // 选择面板里可能还拿着旧名字，再次确认不能改回去
        assertEquals("Living Room", r.withSelection(listOf(speaker(2))).speakers[0].name)
    }

    @Test
    fun scanKeepsCustomNamesAndIgnoresManualEntries() {
        val c = DualConfig(deviceCount = 1).withSelection(listOf(speaker(1).copy(customName = true), speaker(2)))
        assertEquals(c, c.withScannedNames(listOf(scanned("New", 1), scanned("Manual", 2, txt = emptyMap()))))
        assertEquals(c, c.withScannedNames(emptyList()))
    }

    @Test
    fun airplayNameWinsOverRaop() {
        val c = DualConfig(deviceCount = 1).withSelection(listOf(speaker(1)))
        val r = c.withScannedNames(listOf(scanned("Raop", 1, "_raop._tcp."), scanned("Airplay", 1, "_airplay._tcp.")))
        assertEquals("Airplay", r.speakers[0].name)
    }
}
