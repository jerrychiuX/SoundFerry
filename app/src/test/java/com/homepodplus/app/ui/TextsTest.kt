package com.homepodplus.app.ui

import com.homepodplus.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TextsTest {
    @Test
    fun cancelIsNotAnError() {
        assertNull(explainError(null))
        assertNull(explainError("已取消 PIN 配对"))
    }

    @Test
    fun explainsKnownFailures() {
        assertEquals(R.string.err_pin_timeout, explainError("等待输入 PIN 超时")!!.title)
        assertEquals(R.string.err_pin, explainError("PIN 多次未被接受，请稍后重试")!!.title)
        assertEquals(
            R.string.err_unreachable,
            explainError("failed to connect to /10.0.0.2 (port 7000) from /10.0.0.3 after 5000ms")!!.title
        )
        assertEquals(R.string.err_closed, explainError("控制连接被关闭")!!.title)
        assertEquals(R.string.err_other, explainError("原始原因")!!.title)
        assertEquals(R.string.err_attempts, explainError("被拒绝：尝试次数过多，请重启设备后再试 (error=5)")!!.title)
    }

    @Test
    fun formatsClock() {
        assertEquals("00:00", formatClock(-1))
        assertEquals("01:05", formatClock(65))
        assertEquals("1:00:01", formatClock(3601))
    }

    @Test
    fun normalizesTypedAddress() {
        assertEquals("192.168.1.20", normalizeHost(" 192。168.1．20 "))
        assertEquals("speaker.local", normalizeHost("speaker.local"))
        assertEquals("fe80::1", normalizeHost("fe80::1"))
        for (bad in listOf("", "192.168.1", "192.168.1.300", "..1921681250", "a b")) assertNull(normalizeHost(bad))
    }
}
