package com.homepodplus.app.ui

import com.homepodplus.app.Readiness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GuidanceTest {
    private val timeout = "failed to connect to /10.0.0.2 (port 7000) after 5000ms"

    @Test
    fun scanShowsTheMostUsefulStepFirst() {
        assertNull(scanProblem(Readiness(vpn = true), timedOut = false))
        assertEquals(ScanProblem.PERMISSION, scanProblem(Readiness(localNetwork = false, wifi = false), timedOut = false))
        assertEquals(ScanProblem.WIFI, scanProblem(Readiness(wifi = false), timedOut = false))
        assertEquals(ScanProblem.NOT_FOUND, scanProblem(Readiness(), timedOut = true))
        assertEquals(ScanProblem.NOT_FOUND_VPN, scanProblem(Readiness(vpn = true), timedOut = true))
    }

    @Test
    fun unreachableSpeakerDependsOnPhoneState() {
        assertEquals(ErrorAction.PERMISSION, explainError(timeout, Readiness(localNetwork = false))!!.action)
        assertEquals(ErrorAction.WIFI, explainError(timeout, Readiness(wifi = false))!!.action)
        assertEquals(ErrorAction.RETRY, explainError(timeout, Readiness(vpn = true))!!.action)
        assertEquals(ErrorAction.CHOOSE_SPEAKER, explainError(timeout)!!.action)
    }

    @Test
    fun explainsSharingProblems() {
        assertEquals(com.homepodplus.app.R.string.err_share, explainError("未获得共享授权")!!.title)
        assertEquals(com.homepodplus.app.R.string.err_share_ended, explainError("共享被系统结束")!!.title)
        assertEquals(ErrorAction.PERMISSION, explainError("没有附近设备权限")!!.action)
    }

    @Test
    fun explainsPasswordProblems() {
        assertEquals(com.homepodplus.app.R.string.err_password, explainError("密码 多次未被接受，请稍后重试")!!.title)
        assertEquals(com.homepodplus.app.R.string.err_password_timeout, explainError("等待输入密码超时")!!.title)
        assertNull(explainError("已取消 密码 配对"))
    }
}
