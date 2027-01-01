package com.homepodplus.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JellyMotionTest {
    private fun JellyMotion.play(frames: Int, each: () -> Unit = {}) = repeat(frames) {
        step(1f / 120f)
        each()
    }

    @Test
    fun `tap stretches, squashes at the edge and settles`() {
        val m = JellyMotion(0f)
        m.press()
        m.play(6)
        m.settle(1f)
        var far = 0f
        var widest = 0f
        var fullest = 0f
        var lowest = 0f
        m.play(360) {
            far = maxOf(far, m.position)
            widest = maxOf(widest, m.scaleX / m.scaleY)
            fullest = maxOf(fullest, m.press)
            lowest = minOf(lowest, m.press)
        }
        assertTrue("overshoot $far", far in 1.01f..1.08f)
        assertTrue("stretch $widest", widest > 1.1f)
        assertTrue("swell $fullest", fullest > 0.85f)
        assertTrue("rebound $lowest", lowest < -0.05f)
        assertTrue(m.resting)
        assertEquals(1f, m.position, 0.01f)
    }

    @Test
    fun `a stalled frame does not skip the motion`() {
        val m = JellyMotion(0f)
        m.settle(1f)
        m.step(0.5f)
        assertTrue("jumped to ${m.position}", m.position < 0.2f)
    }

    @Test
    fun `dragging past the edge resists`() {
        val m = JellyMotion(1f)
        m.press()
        m.dragTo(2f)
        m.play(240)
        assertTrue("went to ${m.position}", m.position in 1.02f..1.1f)
        m.settle(1f)
        m.play(360)
        assertTrue(m.resting)
    }
}
