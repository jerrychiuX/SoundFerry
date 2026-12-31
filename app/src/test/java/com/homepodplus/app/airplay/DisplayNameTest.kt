package com.homepodplus.app.airplay

import org.junit.Assert.assertEquals
import org.junit.Test

class DisplayNameTest {
    @Test
    fun stripsOnlyMacPrefix() {
        assertEquals("客厅", displayName("7E53F9228346@客厅"))
        assertEquals("客厅", displayName("客厅"))
        assertEquals("me@home", displayName("me@home"))
    }
}
