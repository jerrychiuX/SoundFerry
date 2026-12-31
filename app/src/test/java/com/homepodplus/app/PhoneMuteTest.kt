package com.homepodplus.app

import org.junit.Assert.assertEquals
import org.junit.Test

class PhoneMuteTest {
    @Test
    fun recognisesBothDirections() {
        assertEquals(-1, PhoneMute.stepOf(2, 1))
        assertEquals(-1, PhoneMute.stepOf(1, 0))
        assertEquals(1, PhoneMute.stepOf(2, 3))
        assertEquals(1, PhoneMute.stepOf(1, 2))
        assertEquals(-1, PhoneMute.stepOf(3, 2))
        assertEquals(1, PhoneMute.stepOf(2, 12))
    }

    @Test
    fun ignoresOwnReset() {
        assertEquals(0, PhoneMute.stepOf(0, PhoneMute.HOLD))
        assertEquals(0, PhoneMute.stepOf(4, PhoneMute.HOLD))
        assertEquals(0, PhoneMute.stepOf(12, PhoneMute.HOLD))
        assertEquals(0, PhoneMute.stepOf(-1, 3))
    }
}
