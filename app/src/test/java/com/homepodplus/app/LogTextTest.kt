package com.homepodplus.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LogTextTest {
    /** 取出源码里的字符串，${...} 和 $name 换成 1；插值里面的字符串也单独取出。 */
    private fun literals(src: String): List<String> {
        val out = ArrayList<String>()
        fun string(start: Int): Int {
            val sb = StringBuilder()
            var i = start
            while (src[i] != '"') {
                when {
                    src[i] == '\\' -> { sb.append(' '); i += 2 }
                    src.startsWith("\${", i) -> {
                        var depth = 1
                        i += 2
                        while (depth > 0) {
                            when (src[i]) {
                                '{' -> depth++
                                '}' -> depth--
                                '"' -> i = string(i + 1) - 1
                            }
                            i++
                        }
                        sb.append('1')
                    }
                    src[i] == '$' && src[i + 1].isLetter() -> {
                        i++
                        while (src[i].isLetterOrDigit() || src[i] == '_') i++
                        sb.append('1')
                    }
                    else -> sb.append(src[i++])
                }
            }
            out += sb.toString()
            return i + 1
        }
        var i = 0
        while (i < src.length) {
            when {
                src.startsWith("//", i) -> i = src.indexOf('\n', i).let { if (it < 0) src.length else it }
                src.startsWith("/*", i) -> i = src.indexOf("*/", i) + 2
                src.startsWith("\"\"\"", i) -> i = src.indexOf("\"\"\"", i + 3) + 3
                src[i] == '\'' -> i += if (src[i + 1] == '\\') src.indexOf('\'', i + 2) - i + 1 else 3
                src[i] == '"' -> i = string(i + 1)
                else -> i++
            }
        }
        return out.map { it.replace(Regex("""%(\.\d)?[dfs]"""), "1") }
    }

    @Test
    fun everyLogHasEnglish() {
        val skipFiles = setOf("LogText.kt", "ReleaseInfo.kt")
        val missing = File("src/main/java/com/homepodplus/app").walk()
            .filter { it.extension == "kt" && it.name !in skipFiles && it.parentFile!!.name != "ui" }
            .flatMap { f -> literals(f.readText()).map { f.name to it } }
            .filter { (_, s) -> LogText.hasChinese(s) }
            // 直接写进文件的标题行走 englishFileLine，其余走 english
            .filter { (_, s) -> LogText.hasChinese(LogText.english(s)) && LogText.hasChinese(LogText.englishFileLine(s)) }
            .toList()
        assertTrue(missing.joinToString("\n"), missing.isEmpty())
    }

    @Test
    fun translatesNestedMessages() {
        assertEquals(
            "[卧室] Stopped: SETUP returned HTTP 403 (refused by the device's access control)",
            LogText.english("[卧室] 已停止: SETUP 返回 HTTP 403 （被设备的访问控制拒绝）")
        )
        assertEquals("Waiting for [A]: password...", LogText.english("等待输入 [A] 的密码..."))
        assertEquals("Waiting for [A]:  PIN...", LogText.english("等待输入 [A] 的 PIN..."))
        assertEquals("Found: 宿舍 (1.2.3.4:7000, AirPlay)", LogText.english("发现设备: 宿舍 (1.2.3.4:7000, AirPlay)"))
    }

    @Test
    fun translatesPacingLine() {
        val line = LogText.english(
            "音频节奏: 缓冲=3/8 周期=7.98ms 欠载=0 补静音=0 重排=0 缺口>20ms=0 最大间隔=9ms 溢出=0 发送丢弃=0 ALAC均值=900B 回退=0 " +
                "捕获=44100.0Hz 主时钟=44100.0Hz 冗余=自动 丢包[4 次, 已重发=4, 已失效=0, 丢包帧=5, 截流=2] 冗余发送=7 冗余丢弃=1"
        )
        assertTrue(line, line.endsWith("redundancy=auto loss[4 requests, resent=4, expired=0, lost frames=5, throttled=2] redundant sent=7 redundant dropped=1"))
    }

    @Test
    fun translatesFileLines() {
        assertEquals("[10:00] [main] [App] TCP connected", LogText.englishFileLine("[10:00] [main] [App] TCP 已连接"))
        assertEquals("01-01 10:00:00.1 D/HomePodPlus( 123): TCP connected", LogText.englishFileLine("01-01 10:00:00.1 D/HomePodPlus( 123): TCP 已连接"))
        assertEquals("End Time     : 2027", LogText.englishFileLine("结束时间 (End Time)     : 2027"))
        assertEquals("Duration     : 65 s", LogText.englishFileLine("记录时长 (Duration)     : 65 秒"))
        assertEquals("--- SESSION END ---", LogText.englishFileLine("--- 会话记录结束 (SESSION END) ---"))
    }
}
