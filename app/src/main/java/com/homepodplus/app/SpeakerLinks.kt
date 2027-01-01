package com.homepodplus.app

/**
 * 一次投送中每台音箱的连接情况。只要还有一台在播放，其他音箱断开就不影响它，
 * 断开的那台单独重连。
 */
class SpeakerLinks(private val count: Int) {
    /** [BUSY]：音箱被别的功能占用，等它空闲后自动重连。 */
    enum class Link { WAITING, ON, LOST, BUSY, RECONNECTING }

    sealed interface Next {
        /** 没有音箱可播了，结束投送。 */
        object End : Next
        /** 其余音箱继续，等用户决定是否重连。 */
        object Keep : Next
        /** 其余音箱继续，过一会儿自动重连。 */
        data class Retry(val delayMs: Long) : Next
        /** 其余音箱继续，等这台空闲后自动重连。[ticket] 用来认出过期的等待。 */
        data class WaitIdle(val ticket: Int) : Next
    }

    private val links = Array(count) { Link.WAITING }
    private val attempts = IntArray(count)
    private val startedAt = LongArray(count)
    private val tickets = IntArray(count)

    /** 至少一台在播放，并且没有还在首次连接的。 */
    @Synchronized
    fun isLive(): Boolean = links.any { it == Link.ON } && links.none { it == Link.WAITING }

    /** 断开的音箱及其状态。 */
    @Synchronized
    fun lost(): Map<Int, Link> = links.withIndex()
        .filter { it.value != Link.WAITING && it.value != Link.ON }
        .associate { it.index to it.value }

    @Synchronized
    fun started(index: Int, now: Long) {
        if (index !in 0 until count) return
        links[index] = Link.ON
        startedAt[index] = now
    }

    /**
     * [closedBySpeaker] 为真表示音箱主动结束，多半是被别的声音占用。
     * 这时等它空闲再连，以免打断用户正在用的功能；网络原因断开则直接重连。
     */
    @Synchronized
    fun stopped(index: Int, closedBySpeaker: Boolean, now: Long): Next {
        if (index !in 0 until count) return Next.End
        val before = links[index]
        links[index] = Link.LOST
        if (links.none { it == Link.ON || it == Link.WAITING }) return Next.End
        // 刚连上又断开的接着计数，避免和占用音箱的一方反复争抢
        if (before == Link.ON && now - startedAt[index] >= STABLE_MS) attempts[index] = 0
        val auto = before == Link.ON || before == Link.RECONNECTING && attempts[index] > 0
        if (!auto || attempts[index] >= if (closedBySpeaker) MAX_WAITS else MAX_ATTEMPTS) return Next.Keep
        val delay = DELAYS_MS[minOf(attempts[index], DELAYS_MS.lastIndex)]
        attempts[index]++
        if (!closedBySpeaker) return Next.Retry(delay)
        links[index] = Link.BUSY
        return Next.WaitIdle(++tickets[index])
    }

    @Synchronized
    fun isWaiting(index: Int, ticket: Int): Boolean =
        links.getOrNull(index) == Link.BUSY && tickets[index] == ticket

    /** 不再等它空闲，改由用户手动重连。 */
    @Synchronized
    fun stopWaiting(index: Int, ticket: Int) {
        if (isWaiting(index, ticket)) links[index] = Link.LOST
    }

    /** 开始重连；已经连上或正在重连时返回 false。[manual] 为真时失败后不再自动重试。 */
    @Synchronized
    fun reconnect(index: Int, manual: Boolean): Boolean {
        val link = links.getOrNull(index)
        if (link != Link.LOST && link != Link.BUSY) return false
        links[index] = Link.RECONNECTING
        if (manual) attempts[index] = 0
        return true
    }

    private companion object {
        val DELAYS_MS = longArrayOf(3_000, 10_000, 20_000, 30_000)
        const val MAX_ATTEMPTS = 20
        const val MAX_WAITS = 3
        const val STABLE_MS = 30_000L
    }
}

/**
 * 根据定期读到的状态判断音箱何时可以重连。
 * 语音聊天会公布占用状态；对讲（Intercom）不会，只能多等一会儿再连。
 */
class IdleWatch(private val start: Long) {
    enum class Verdict { WAIT, RECONNECT, GIVE_UP }

    private var seenBusy = false
    private var idleSince = -1L

    /** [busy] 为 null 表示这次没读到。 */
    fun update(busy: Boolean?, now: Long): Verdict {
        when (busy) {
            true -> {
                seenBusy = true
                idleSince = -1
            }
            false -> if (idleSince < 0) idleSince = now
            null -> idleSince = -1
        }
        return when {
            now - start >= LIMIT_MS -> Verdict.GIVE_UP
            // 语音聊天的两句话之间会短暂空闲，稳定一会儿才算结束
            idleSince >= 0 && now - idleSince >= IDLE_MS && (seenBusy || now - start >= UNSEEN_MS) -> Verdict.RECONNECT
            else -> Verdict.WAIT
        }
    }

    companion object {
        /** 刚断开时状态里还留着本次投送，等它更新后再读。 */
        const val FIRST_READ_MS = 4_000L
        const val READ_EVERY_MS = 1_000L
        private const val IDLE_MS = 3_000L
        private const val UNSEEN_MS = 10_000L
        private const val LIMIT_MS = 30 * 60_000L
    }
}
