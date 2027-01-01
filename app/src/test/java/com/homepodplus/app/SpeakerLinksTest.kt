package com.homepodplus.app

import com.homepodplus.app.SpeakerLinks.Next
import com.homepodplus.app.SpeakerLinks.Link
import com.homepodplus.app.airplay.Bplist
import com.homepodplus.app.airplay.PValue
import com.homepodplus.app.airplay.SpeakerStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeakerLinksTest {
    private var now = 0L

    private fun SpeakerLinks.started(index: Int) = started(index, now)

    /** 默认已经稳定播放了一分钟。 */
    private fun SpeakerLinks.stopped(index: Int, closedBySpeaker: Boolean, after: Long = 60_000): Next {
        now += after
        return stopped(index, closedBySpeaker, now)
    }

    private fun playing(count: Int) = SpeakerLinks(count).apply { repeat(count) { started(it) } }

    @Test
    fun waitsForEverySpeakerAtStart() {
        val links = SpeakerLinks(2)
        assertFalse(links.isLive())
        links.started(1)
        assertFalse(links.isLive())
        links.started(0)
        assertTrue(links.isLive())
    }

    @Test
    fun oneDropKeepsTheOtherPlaying() {
        for (index in 0..1) {
            val links = playing(2)
            assertEquals(Next.WaitIdle(1), links.stopped(index, closedBySpeaker = true))
            assertTrue(links.isLive())
            assertEquals(mapOf(index to Link.BUSY), links.lost())
        }
    }

    @Test
    fun networkDropRetriesWithGrowingDelay() {
        val links = playing(2)
        assertEquals(Next.Retry(3_000), links.stopped(1, false))
        assertTrue(links.reconnect(1, manual = false))
        assertFalse(links.reconnect(1, manual = false))
        assertEquals(mapOf(1 to Link.RECONNECTING), links.lost())
        assertEquals(Next.Retry(10_000), links.stopped(1, false))
        links.reconnect(1, false)
        links.started(1)
        assertTrue(links.lost().isEmpty())
        assertEquals(Next.Retry(3_000), links.stopped(1, false))
    }

    @Test
    fun retryingEventuallyGivesUp() {
        val links = playing(2)
        var next = links.stopped(1, false)
        var tries = 0
        while (next is Next.Retry) {
            tries++
            links.reconnect(1, false)
            next = links.stopped(1, false)
        }
        assertEquals(Next.Keep, next)
        assertEquals(20, tries)
    }

    @Test
    fun failedManualReconnectWaitsForUser() {
        val links = playing(2)
        links.stopped(1, true)
        assertTrue(links.reconnect(1, manual = true))
        assertEquals(Next.Keep, links.stopped(1, false))
    }

    @Test
    fun endsWhenNothingIsLeft() {
        assertEquals(Next.End, playing(1).stopped(0, false))
        val links = playing(2)
        links.stopped(0, true)
        assertEquals(Next.End, links.stopped(1, true))
        assertEquals(Next.End, SpeakerLinks(0).stopped(0, false))
    }

    @Test
    fun busySpeakerIsNotFoughtOver() {
        val links = playing(2)
        for (ticket in 1..3) {
            assertEquals(Next.WaitIdle(ticket), links.stopped(1, true, after = 5_000))
            assertTrue(links.isWaiting(1, ticket))
            assertFalse(links.isWaiting(1, ticket - 1))
            links.reconnect(1, manual = false)
            assertFalse(links.isWaiting(1, ticket))
            links.started(1)
        }
        assertEquals(Next.Keep, links.stopped(1, true, after = 5_000))
        links.reconnect(1, manual = true)
        links.started(1)
        assertEquals(Next.WaitIdle(4), links.stopped(1, true))
        links.stopWaiting(1, 4)
        assertEquals(mapOf(1 to Link.LOST), links.lost())
    }

    /** 每秒读一次，返回第一次有结论时的时间和结论。 */
    private fun watch(read: (Long) -> Boolean?): Pair<Long, IdleWatch.Verdict> {
        val watch = IdleWatch(0)
        var at = 4_000L
        while (true) {
            val verdict = watch.update(read(at), at)
            if (verdict != IdleWatch.Verdict.WAIT) return at to verdict
            at += 1_000
        }
    }

    @Test
    fun reconnectsOnceVoiceChatIsOver() {
        // 真机记录：22 秒时短暂空闲，30 秒后才真正结束
        assertEquals(33_000L to IdleWatch.Verdict.RECONNECT, watch { it < 22_000 || it in 24_000..29_999 })
        // 读不到时不算空闲
        assertEquals(14_000L to IdleWatch.Verdict.RECONNECT, watch { if (it == 10_000L) null else it < 8_000 })
    }

    @Test
    fun intercomNeverLooksBusy() {
        assertEquals(10_000L to IdleWatch.Verdict.RECONNECT, watch { false })
        // 中途断网，恢复后重新计时
        assertEquals(23_000L to IdleWatch.Verdict.RECONNECT, watch { if (it < 20_000) null else false })
    }

    @Test
    fun givesUpAfterHalfAnHour() {
        assertEquals(1_800_000L to IdleWatch.Verdict.GIVE_UP, watch { null })
        assertEquals(1_800_000L to IdleWatch.Verdict.GIVE_UP, watch { true })
    }

    @Test
    fun readsBusyFlag() {
        fun info(flags: Long) = Bplist.encode(PValue.DictV(listOf("statusFlags" to PValue.IntV(flags))))
        assertEquals(true, SpeakerStatus.busy(info(0x120604)))
        assertEquals(true, SpeakerStatus.busy(info(0x20604)))
        assertEquals(false, SpeakerStatus.busy(info(0x604)))
        assertEquals(null, SpeakerStatus.busy(Bplist.encode(PValue.DictV(emptyList()))))
    }

    @Test
    fun failureAtStartLetsTheOtherContinue() {
        val links = SpeakerLinks(2)
        assertEquals(Next.Keep, links.stopped(0, false))
        assertFalse(links.isLive())
        links.started(1)
        assertTrue(links.isLive())
    }
}
