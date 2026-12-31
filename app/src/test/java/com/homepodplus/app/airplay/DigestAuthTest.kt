package com.homepodplus.app.airplay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DigestAuthTest {
    /** RFC 2069 §2.4 的示例（采用勘误后的结果）。 */
    @Test
    fun matchesRfc2069() {
        val auth = DigestAuth("testrealm@host.com", "dcd98b7102dd2f0e8b11d0f600bfb0c093", "CircleOfLife", "Mufasa")
        assertTrue(auth.header("GET", "/dir/index.html").endsWith("response=\"1949323746fe6a43ef61f9606e7febea\""))
    }

    @Test
    fun parsesChallenge() {
        val auth = DigestAuth.parse("Digest realm=\"airplay\", nonce=\"abc\"", "p")!!
        assertEquals(DigestAuth("airplay", "abc", "p").header("SETUP", "rtsp://a/1"), auth.header("SETUP", "rtsp://a/1"))
        assertNull(DigestAuth.parse("Basic realm=\"airplay\"", "p"))
        assertNull(DigestAuth.parse(null, "p"))
    }
}
