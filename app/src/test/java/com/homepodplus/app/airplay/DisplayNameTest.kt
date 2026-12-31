package com.homepodplus.app.airplay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DisplayNameTest {
    @Test
    fun stripsOnlyMacPrefix() {
        assertEquals("客厅", displayName("7E53F9228346@客厅"))
        assertEquals("客厅", displayName("客厅"))
        assertEquals("me@home", displayName("me@home"))
    }

    @Test
    fun renameMeansSameServiceWithNewName() {
        val old = AirplayDevice("宿舍", "10.0.0.1", 7000, type = "_airplay._tcp.")
        assertTrue(isRenamed(old, old.copy(name = "Living Room", type = "_airplay._tcp.local")))
        assertFalse(isRenamed(old, old.copy(model = "X")))
        assertFalse(isRenamed(old, old.copy(name = "Living Room", type = "_raop._tcp.")))
        assertFalse(isRenamed(old, old.copy(name = "Living Room", host = "10.0.0.2")))
    }
}
