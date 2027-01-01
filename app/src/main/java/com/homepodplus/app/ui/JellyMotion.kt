package com.homepodplus.app.ui

import android.animation.ValueAnimator
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlin.math.abs
import kotlin.math.sqrt
import kotlinx.coroutines.channels.Channel

/**
 * 标签栏和分段选择器滑块的弹簧模拟，单位是格：0 是第一格，[last] 是最后一格。
 *
 * 滑块被弹簧拉向目标，身后拖着一个更软的「尾巴」，两者的距离就是拉伸量；冲过边缘时被压扁。
 * 自己逐帧计算而不用 Animatable：切换页面会卡住几帧，按真实时间走的动画会直接跳到终点，
 * 这里限制了每帧最多前进的时间，卡顿之后仍从原处接着弹。
 */
internal class JellyMotion(start: Float, private val last: Float = 1f) {
    private var x by mutableFloatStateOf(start)
    private var tail by mutableFloatStateOf(start)
    private var swell by mutableFloatStateOf(0f)
    private var vx = 0f
    private var vTail = 0f
    private var vSwell = 0f
    private var held = false
    private var dragging = false
    private var swelling = false
    private val wake = Channel<Unit>(Channel.CONFLATED)

    var target = start
        private set

    /** 显示位置；越过边缘的部分只露出一小截。 */
    val position: Float get() = x.coerceIn(0f, last) + overshoot * 0.3f

    /** 按住时为 1，松开后会在 0 附近回弹几下，可能为负。 */
    val press: Float get() = swell

    val scaleX: Float get() = (1f + 0.25f * swell) * stretchX
    val scaleY: Float get() = (1f + 0.25f * swell) * stretchY

    /** 只含拉伸和压扁，不含按住时的放大。 */
    val stretchX: Float get() = (1f + 0.45f * stretch - 0.6f * abs(overshoot)).coerceIn(0.7f, 1.35f)
    val stretchY: Float get() = (1f - 0.28f * stretch + 0.45f * abs(overshoot)).coerceIn(0.75f, 1.25f)

    private val overshoot: Float get() = x - x.coerceIn(0f, last)
    private val stretch: Float get() = abs(x - tail).let { it * it / (it + 0.05f) }

    val resting: Boolean
        get() = !swelling && abs(x - target) < 0.001f && abs(vx) < 0.01f &&
            abs(tail - x) < 0.001f && abs(vTail) < 0.01f &&
            abs(swell - if (held) 1f else 0f) < 0.002f && abs(vSwell) < 0.02f

    fun press() {
        held = true
        swelling = true
        wake.trySend(Unit)
    }

    /** 跟手移动；拖出边缘时越拉越紧。 */
    fun dragTo(to: Float) {
        val inside = to.coerceIn(0f, last)
        target = inside + (to - inside) * 0.25f
        dragging = true
        wake.trySend(Unit)
    }

    /** 松手或切换标签，弹向 [to]，保留当前速度。 */
    fun settle(to: Float) {
        target = to
        held = false
        dragging = false
        wake.trySend(Unit)
    }

    fun step(seconds: Float) {
        var left = seconds.coerceIn(0f, MAX_STEP)
        while (left > 0f) {
            val dt = minOf(left, 0.002f)
            left -= dt
            vx += pull(target - x, vx, if (dragging) 1200f else 400f, if (dragging) 1f else 0.55f) * dt
            x += vx * dt
            vTail += pull(x - tail, vTail, 300f, 0.35f) * dt
            tail += vTail * dt
            // 轻点很短，也要先鼓起来再弹回去
            if (!held && swell > 0.85f) swelling = false
            val up = held || swelling
            vSwell += pull((if (up) 1f else 0f) - swell, vSwell, if (up) 800f else 240f, if (up) 0.9f else 0.38f) * dt
            swell += vSwell * dt
        }
    }

    /** 有动静时才逐帧计算，静止后不占用资源。 */
    suspend fun run() {
        for (unused in wake) {
            if (!ValueAnimator.areAnimatorsEnabled()) {
                // 系统关闭了动画
                finish()
                continue
            }
            var before = withFrameNanos { it }
            while (!resting) {
                val now = withFrameNanos { it }
                step((now - before) / 1e9f)
                before = now
            }
            finish()
        }
    }

    private fun finish() {
        x = target
        tail = target
        swell = if (held) 1f else 0f
        swelling = false
        vx = 0f
        vTail = 0f
        vSwell = 0f
    }

    private fun pull(distance: Float, velocity: Float, stiffness: Float, damping: Float) =
        stiffness * distance - 2f * damping * sqrt(stiffness) * velocity

    private companion object {
        const val MAX_STEP = 0.02f
    }
}
