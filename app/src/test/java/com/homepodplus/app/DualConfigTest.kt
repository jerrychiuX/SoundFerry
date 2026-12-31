package com.homepodplus.app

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
    fun selectionKeepsTuningButMasterHasNoOffset() {
        val tuned = DualConfig(deviceCount = 1).withSelection(listOf(speaker(1), speaker(2)))
            .let { c -> c.copy(speakers = c.speakers.mapIndexed { i, s ->
                if (i == 1) s.copy(channel = SpeakerChannel.LEFT, volumeOffset = -20f) else s
            }) }
        val same = tuned.withSelection(listOf(speaker(1), speaker(2)))
        assertEquals(-20f, same.speakers[1].volumeOffset)
        assertEquals(SpeakerChannel.LEFT, same.speakers[1].channel)
        val swapped = tuned.withSelection(listOf(speaker(2), speaker(1)))
        assertEquals(0f, swapped.speakers[0].volumeOffset)
        assertEquals(SpeakerChannel.LEFT, swapped.speakers[0].channel)
    }

    @Test
    fun selectionIgnoresDuplicatesOverflowAndEmpty() {
        val c = DualConfig(deviceCount = 1).withSelection((listOf(1, 1) + (2..6)).map(::speaker))
        assertEquals(listOf("S1", "S2", "S3", "S4"), c.activeSpeakers.map { it.name })
        assertEquals(c, c.withSelection(emptyList()))
    }
}
