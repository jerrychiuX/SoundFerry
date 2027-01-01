package com.homepodplus.app.airplay

/**
 * 判断发送是否落后太多、需要快速补发。
 *
 * 每个音频包都带着固定的播放时刻。手机卡顿后如果只按原速继续发，落后的时间会越积越多，
 * 超过音箱的预缓冲后每个包都晚到，音箱就会断续甚至完全没有声音。
 *
 * 要同时满足两个条件才补发：积压比目标多，且时间轴确实落后。只有积压、时间轴并不落后时（例如刚补过静音），
 * 加快发送只会让音箱多存一段，交给平时的微调慢慢消化即可。
 */
internal class CatchUp(private val targetFrames: Int, latencyFrames: Int, private val rate: Int, private val packetFrames: Int) {
    private val slack = minOf(rate / 20, latencyFrames / 8)
    private var active = false

    /** [lateNanos] 是已发音频比实际时间落后多少。 */
    fun isNeeded(availableFrames: Int, lateNanos: Long): Boolean {
        val late = lateNanos * rate / 1_000_000_000L
        active = if (active) {
            availableFrames > targetFrames + packetFrames && late > targetFrames
        } else {
            availableFrames > targetFrames + slack && late > targetFrames + slack
        }
        return active
    }

    companion object {
        /** 补发时的速度倍数：一秒的积压约半秒补完，又不至于一下子灌给音箱。 */
        const val SPEED = 3
    }
}
