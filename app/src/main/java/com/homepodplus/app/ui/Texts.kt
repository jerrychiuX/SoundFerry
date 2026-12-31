package com.homepodplus.app.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.homepodplus.app.R
import com.homepodplus.app.airplay.RaopSender.LatencyMode

@Composable
fun latencyTitle(mode: LatencyMode): String = stringResource(
    when (mode) {
        LatencyMode.SAFE -> R.string.latency_safe
        LatencyMode.STABLE -> R.string.latency_stable
        LatencyMode.LOW -> R.string.latency_low
        LatencyMode.CUSTOM -> R.string.latency_custom
    }
)

@Composable
fun latencyDelay(mode: LatencyMode, customMs: Int): String = when (mode) {
    LatencyMode.SAFE -> stringResource(R.string.delay_safe)
    LatencyMode.STABLE -> stringResource(R.string.delay_stable)
    LatencyMode.LOW -> stringResource(R.string.delay_low)
    LatencyMode.CUSTOM -> stringResource(R.string.ms_value, customMs)
}

@Composable
fun latencyHint(mode: LatencyMode): String = stringResource(
    when (mode) {
        LatencyMode.SAFE -> R.string.hint_safe
        LatencyMode.STABLE -> R.string.hint_stable
        LatencyMode.LOW -> R.string.hint_low
        LatencyMode.CUSTOM -> R.string.hint_custom
    }
)

/** 00:00 / 1:00:00 */
fun formatClock(seconds: Long): String {
    val s = seconds.coerceAtLeast(0)
    val h = s / 3600
    val m = s % 3600 / 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s % 60) else "%02d:%02d".format(m, s % 60)
}

data class ErrorText(@StringRes val title: Int, @StringRes val hint: Int)

/** 把底层失败原因（固定为中文或系统异常文本）翻译成用户能处理的说明；用户主动取消时返回 null。 */
fun explainError(reason: String?): ErrorText? {
    if (reason.isNullOrBlank() || "已取消" in reason || "会话已停止" in reason) return null
    fun has(vararg keys: String) = keys.any { reason.contains(it, ignoreCase = true) }
    return when {
        has("访问控制拒绝") -> ErrorText(R.string.access_denied_title, R.string.err_denied_hint)
        has("过于频繁", "次数过多") -> ErrorText(R.string.err_attempts, R.string.err_attempts_hint)
        has("PIN 超时") -> ErrorText(R.string.err_pin_timeout, R.string.err_pin_timeout_hint)
        has("PIN") -> ErrorText(R.string.err_pin, R.string.err_pin_hint)
        has("无法捕获系统音频", "屏幕捕获会话") -> ErrorText(R.string.err_capture, R.string.err_capture_hint)
        has("failed to connect", "timed out", "timeout", "EHOSTUNREACH", "No route", "refused", "unreachable") ->
            ErrorText(R.string.err_unreachable, R.string.err_unreachable_hint)
        has("连接被关闭", "reset", "Broken pipe", "控制连接") -> ErrorText(R.string.err_closed, R.string.err_closed_hint)
        else -> ErrorText(R.string.err_other, R.string.err_other_hint)
    }
}
