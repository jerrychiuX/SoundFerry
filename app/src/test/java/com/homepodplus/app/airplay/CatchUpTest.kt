package com.homepodplus.app.airplay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CatchUpTest {
    private val rate = 44100
    private val packet = 352
    private val latency = 66150
    private val target = 8820

    /** 按发送循环的规则模拟，每步 1 毫秒；[stalled] 为真时发送线程停住，采集照常。返回每毫秒落后的帧数。 */
    private fun simulate(ms: Int, stalled: (Int) -> Boolean): List<Long> {
        val catchUp = CatchUp(target, latency, rate, packet)
        val nominal = packet * 1_000_000_000L / rate
        var captured = 0L
        var sent = 0L
        var next = 200_000_000L
        return (0 until ms).map { t ->
            val now = t * 1_000_000L
            // 采集每 11 毫秒来一批
            captured = (t / 11) * 11L * rate / 1000
            if (t >= 200 && !stalled(t)) {
                if (now - next > 5_000_000L) next = now
                val water = (captured - sent).toInt()
                var period = nominal - ((water - target) * 40L).coerceIn(-80_000L, 80_000L)
                if (catchUp.isNeeded(water, now - sent * 1_000_000_000L / rate)) period = nominal / CatchUp.SPEED
                if (now >= next && water >= packet) {
                    sent += packet
                    next += period
                }
            }
            t * rate / 1000L - sent
        }
    }

    @Test
    fun `a long stall is recovered within a second`() {
        val late = simulate(6000) { it in 2000 until 3200 }
        assertTrue(late[3199] > 50_000)
        assertTrue("still late by ${late[4200]}", late[4200] < target + 1500)
    }

    @Test
    fun `repeated short stalls never use up the speaker's buffer`() {
        // 每 200 毫秒卡 60 毫秒，持续 20 秒；修复前会一直累积
        val late = simulate(22_000) { it in 1000 until 21_000 && it % 200 < 60 }
        assertTrue("worst ${late.max()}", late.max() < latency / 3)
    }

    @Test
    fun `steady playback is never rushed`() {
        val catchUp = CatchUp(target, latency, rate, packet)
        assertFalse(catchUp.isNeeded(target + 1000, 210_000_000L))
    }

    @Test
    fun `backlog without lateness is left to the slow adjustment`() {
        val catchUp = CatchUp(target, latency, rate, packet)
        assertFalse(catchUp.isNeeded(40_000, 0L))
        assertEquals(true, catchUp.isNeeded(40_000, 900_000_000L))
    }
}
