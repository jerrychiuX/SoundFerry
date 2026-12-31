package com.homepodplus.app.airplay

import org.junit.Assert.*
import org.junit.Test

class AirplayCryptoTest {
    @Test
    fun chachaRoundTrip() {
        val key = ByteArray(32) { it.toByte() }
        val nonce = AirplayCrypto.counterNonce8(7)
        val pt = "hello airplay".toByteArray(Charsets.US_ASCII)
        val ct = AirplayCrypto.chacha20Poly1305Encrypt(key, nonce, pt)
        val back = AirplayCrypto.chacha20Poly1305Decrypt(key, nonce, ct)
        assertArrayEquals(pt, back!!)
    }

    @Test
    fun hkdfProducesExpectedLength() {
        val ikm = ByteArray(32) { it.toByte() }
        val out = AirplayCrypto.hkdfSha512("Control-Salt", "Control-Write-Encryption-Key", ikm, 32)
        assertEquals(32, out.size)
    }

    /** RFC 8032 §7.1 TEST 1 */
    @Test
    fun ed25519MatchesRfc8032() {
        val seed = AirplayCrypto.fromHex("9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60")
        val pub = AirplayCrypto.fromHex("d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a")
        val sig = AirplayCrypto.ed25519Sign(seed, ByteArray(0))
        assertEquals(
            "e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e065224901555fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b",
            AirplayCrypto.toHex(sig)
        )
        assertArrayEquals(pub, AirplayCrypto.ed25519PublicFromSeed(seed))
        assertTrue(AirplayCrypto.ed25519Verify(pub, ByteArray(0), sig))
        assertFalse(AirplayCrypto.ed25519Verify(pub, byteArrayOf(1), sig))
    }

    @Test
    fun credentialsRoundTrip() {
        val c = HapCredentials("id".toByteArray(), ByteArray(32) { 1 }, "client".toByteArray(), ByteArray(32) { 2 })
        val d = HapCredentials.decode(c.encode())!!
        assertArrayEquals(c.accessoryId, d.accessoryId)
        assertArrayEquals(c.accessoryPublicKey, d.accessoryPublicKey)
        assertArrayEquals(c.clientId, d.clientId)
        assertArrayEquals(c.clientSeed, d.clientSeed)
        assertNull(HapCredentials.decode(ByteArray(0)))
    }
}