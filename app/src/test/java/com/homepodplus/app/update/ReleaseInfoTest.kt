package com.homepodplus.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseInfoTest {
    private fun release(assets: String, extra: String = "") =
        """{"tag_name":"v3.1.0","html_url":"https://github.com/x/y/releases/tag/v3.1.0","body":" 修复 \n",$extra"assets":[$assets]}"""

    private val apk =
        """{"name":"app.apk","size":42,"browser_download_url":"https://github.com/x/y/app.apk","digest":"sha256:ABCD"}"""

    @Test
    fun parsesApkAsset() {
        val info = parseRelease(release("""{"name":"notes.txt","browser_download_url":"https://e/n"},$apk"""))!!
        assertEquals("3.1.0", info.version)
        assertEquals("修复", info.notes)
        assertEquals(42L, info.apkSize)
        assertEquals("abcd", info.sha256)
    }

    @Test
    fun rejectsUnusableReleases() {
        assertNull(parseRelease(release("")))
        assertNull(parseRelease(release(apk, """"prerelease":true,""")))
        assertNull(parseRelease(release(apk.replace("https://", "http://"))))
    }

    @Test
    fun toleratesMissingDigestAndBody() {
        val info = parseRelease(release(apk.replace("\"sha256:ABCD\"", "null")).replace("\" 修复 \\n\"", "null"))!!
        assertNull(info.sha256)
        assertEquals("", info.notes)
    }

    @Test
    fun comparesVersionsNumerically() {
        assertTrue(isNewerVersion("3.10.0", "3.9.0"))
        assertTrue(isNewerVersion("v3.0.1", "3.0.0"))
        assertFalse(isNewerVersion("3.0", "3.0.0"))
        assertFalse(isNewerVersion("2.3", "2.3.0-pin"))
        assertFalse(isNewerVersion("2.9", "3.0.0"))
    }

    @Test
    fun picksNotesByLanguage() {
        val notes = "## 中文\r\n\r\n**你好**\r\n- 一\r\n\r\n## English\r\n\r\nHello\r\n- One"
        assertEquals("你好\n- 一", notesFor(notes, "zh"))
        assertEquals("Hello\n- One", notesFor(notes, "en"))
        assertEquals("Hello\n- One", notesFor(notes, "fr"))
        assertEquals("只有一种", notesFor("只有一种", "en"))
        assertEquals("你好", notesFor("## 中文\n你好", "en"))
    }
}
