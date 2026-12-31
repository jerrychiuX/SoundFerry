package com.homepodplus.app.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.homepodplus.app.R
import com.homepodplus.app.Readiness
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

/** 出错后最该做的一步。 */
enum class ErrorAction { CHOOSE_SPEAKER, RETRY, WIFI, PERMISSION, ACCESS_STEPS }

data class ErrorText(
    @StringRes val title: Int,
    @StringRes val hint: Int,
    val action: ErrorAction = ErrorAction.RETRY
)

/** 把底层失败原因（固定为中文或系统异常文本）翻译成用户能处理的说明；用户主动取消时返回 null。 */
fun explainError(reason: String?, ready: Readiness = Readiness()): ErrorText? {
    if (reason.isNullOrBlank() || "已取消" in reason || "会话已停止" in reason) return null
    fun has(vararg keys: String) = keys.any { reason.contains(it, ignoreCase = true) }
    return when {
        has("访问控制拒绝") -> ErrorText(R.string.access_denied_title, R.string.err_denied_hint, ErrorAction.ACCESS_STEPS)
        has("共享授权") -> ErrorText(R.string.err_share, R.string.err_share_hint)
        has("共享被系统结束") -> ErrorText(R.string.err_share_ended, R.string.err_share_ended_hint)
        has("附近设备权限", "EPERM", "not permitted") ->
            ErrorText(R.string.scan_permission, R.string.err_permission_hint, ErrorAction.PERMISSION)
        has("过于频繁", "次数过多") -> ErrorText(R.string.err_attempts, R.string.err_attempts_hint)
        has("密码超时") -> ErrorText(R.string.err_password_timeout, R.string.err_password_timeout_hint)
        has("密码") -> ErrorText(R.string.err_password, R.string.err_password_hint)
        has("PIN 超时") -> ErrorText(R.string.err_pin_timeout, R.string.err_pin_timeout_hint)
        has("PIN") -> ErrorText(R.string.err_pin, R.string.err_pin_hint)
        has("无法捕获系统音频", "屏幕捕获会话") -> ErrorText(R.string.err_capture, R.string.err_capture_hint)
        has("failed to connect", "timed out", "timeout", "EHOSTUNREACH", "No route", "refused", "unreachable") ->
            when {
                !ready.localNetwork ->
                    ErrorText(R.string.scan_permission, R.string.err_permission_hint, ErrorAction.PERMISSION)
                !ready.wifi -> ErrorText(R.string.scan_wifi, R.string.err_wifi_hint, ErrorAction.WIFI)
                ready.vpn -> ErrorText(R.string.err_unreachable, R.string.err_unreachable_vpn_hint)
                else -> ErrorText(R.string.err_unreachable, R.string.err_unreachable_hint, ErrorAction.CHOOSE_SPEAKER)
            }
        has("连接被关闭", "reset", "Broken pipe", "控制连接") -> ErrorText(R.string.err_closed, R.string.err_closed_hint)
        else -> ErrorText(R.string.err_other, R.string.err_other_hint)
    }
}

/** 整理手动输入的地址；中文输入法常把点打成句号。格式不对时返回 null。 */
fun normalizeHost(input: String): String? {
    val host = input.trim().replace('。', '.').replace('．', '.')
    if (host.isNotEmpty() && host.all { it in '0'..'9' || it == '.' }) {
        val parts = host.split('.')
        return host.takeIf { parts.size == 4 && parts.all { p -> p.length in 1..3 && p.toInt() <= 255 } }
    }
    val ipv6 = Regex("[0-9a-fA-F:]+(%\\w+)?")
    val name = Regex("[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?(\\.[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?)*")
    return host.takeIf { (':' in it && ipv6.matches(it)) || name.matches(it) }
}
