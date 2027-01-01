package com.homepodplus.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CastEmblemTest {
    @Test
    fun wavesLoopSeamlesslyAndStayInsideBadge() {
        assertEquals(0f, waveAlpha(0f), 0.001f)
        assertEquals(0f, waveAlpha(1f), 0.001f)
        assertEquals(1f, waveAlpha(0.5f), 0.001f)
        // 徽章半径按小船图标的单位约为 66，声源偏上 3
        assertTrue(waveRadius(1f, 1f) + 2.5f < 60f)
    }

    @Test
    fun wavesFoldBackWhenStopping() {
        assertTrue(waveRadius(0.8f, 0.3f) < waveRadius(0.8f, 1f))
        assertEquals(waveRadius(0f, 1f), waveRadius(0.8f, 0f), 0.001f)
        assertEquals(1f, haloScale(0.8f, 0f), 0.001f)
    }
}
