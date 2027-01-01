package com.homepodplus.app.airplay

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

class ControlRelayTest {
    private val relayId = "AA000000-0000-0000-0000-000000000000"
    private val podId = "BB000000-0000-0000-0000-000000000000"
    private val group = "CC000000-0000-0000-0000-000000000000"
    private val confirmed = ArrayList<Float>()
    private var now = 0L
    private var appVolume = 0.4f
    private val rewriter = RelayRewriter(relayId, "Relay", podId, group, { appVolume }, { confirmed += it }, { now })

    private fun message(type: Long, field: Int, build: ProtoMessage.() -> Unit) = ProtoMessage().apply {
        set(1, type)
        set(field, ProtoMessage().apply(build).encode())
    }.encode()

    private fun inner(data: ByteArray, field: Int) = ProtoMessage.parse(ProtoMessage.parse(data).bytes(field)!!)

    @Test
    fun transientPairingAgreesOnKey() {
        val server = HapServer(relayId, ByteArray(32) { 7 })
        val m2 = Tlv8.decode(server.setup(Tlv8.encode(listOf(Tlv8.STATE to byteArrayOf(1))), true).body)
        fun finish(pin: String): Pair<AirplayCrypto.SrpClient, HapServer.Reply> {
            val client = AirplayCrypto.SrpClient().apply { start(pin) }
            assertTrue(client.process(m2[Tlv8.SALT]!!, m2[Tlv8.PUBLIC_KEY]!!))
            val m3 = listOf(
                Tlv8.STATE to byteArrayOf(3), Tlv8.PUBLIC_KEY to client.publicA(), Tlv8.PROOF to client.proofM1()
            )
            return client to server.setup(Tlv8.encode(m3), true)
        }
        val (client, reply) = finish("3939")
        assertTrue(client.verifyServerProof(Tlv8.decode(reply.body)[Tlv8.PROOF]!!))
        assertArrayEquals(client.sessionKey(), reply.sharedKey)
        // 一次配对只能用一次
        assertNull(finish("3939").second.sharedKey)
    }

    @Test
    fun wrongPinAndInvalidKeyAreRejected() {
        val srp = AirplayCrypto.SrpServer("3939")
        val client = AirplayCrypto.SrpClient().apply { start("0000") }
        client.process(srp.salt, srp.publicB())
        assertNull(srp.process(client.publicA(), client.proofM1()))
        assertNull(srp.process(ByteArray(384), ByteArray(64)))
    }

    @Test
    fun verifyMatchesOurOwnClient() {
        val server = HapServer(relayId, ByteArray(32) { 7 })
        var key: ByteArray? = null
        val pairing = HapPairing { _, body ->
            val reply = server.verify(body)
            key = reply.sharedKey
            HapPairing.Reply(200, reply.body)
        }
        val shared = pairing.verify { id ->
            assertEquals(relayId, String(id))
            HapCredentials(id, server.publicKey, "client".toByteArray(), ByteArray(32) { 1 })
        }
        assertArrayEquals(shared, key)
    }

    @Test
    fun encryptedLinkCarriesMessages() {
        val a = ByteArray(32) { 1 }
        val b = ByteArray(32) { 2 }
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            val one = RtspLink(Socket(server.inetAddress, server.localPort)).apply { secure(a, b) }
            val two = RtspLink(server.accept()).apply { secure(b, a) }
            val body = ByteArray(5000) { it.toByte() }
            for (round in 0..1) {
                one.send(RtspMessage("POST /command RTSP/1.0", listOf("CSeq" to "$round", "content-length" to "9"), body).encode())
                val got = RtspMessage.read(two.input)!!
                assertEquals("POST /command RTSP/1.0", got.first)
                assertEquals("$round", got.header("cseq"))
                assertArrayEquals(body, got.body)
            }
            one.close()
            assertNull(RtspMessage.read(two.input))
            two.close()
        }
    }

    @Test
    fun protoKeepsUnknownFields() {
        val source = ProtoMessage().apply {
            set(3, "x"); set(9, -1L); set(200, 0.5f); set(4, byteArrayOf(1, 2))
        }.encode()
        val parsed = ProtoMessage.parse(source)
        assertArrayEquals(source, parsed.encode())
        parsed.set(3, "changed")
        val again = ProtoMessage.parse(parsed.encode())
        assertEquals("changed", again.string(3))
        assertEquals(-1L, again.uint(9))
        assertEquals(0.5f, again.float(200))
    }

    @Test
    fun volumeGoesToHomePodAndIsAdoptedOnceConfirmed() {
        val sent = rewriter.fromClient(message(51, 55) { set(1, 0.6f); set(2, relayId) })!!
        assertEquals(podId, inner(sent, 55).string(2))
        assertEquals(0.6f, inner(sent, 55).float(1))

        val reported = rewriter.fromReceiver(message(52, 56) { set(1, 0.6f); set(3, podId) })
        assertEquals(listOf(podId, relayId), reported.map { inner(it, 56).string(3) })
        val changed = reported.last()
        assertEquals(relayId, inner(changed, 56).string(3))
        assertEquals(group, inner(changed, 56).string(2))
        assertEquals(60f, confirmed.single(), 0.01f)
        // 没有对应的命令时只转发，不采用
        rewriter.fromReceiver(message(52, 56) { set(1, 0.6f); set(3, podId) })
        assertEquals(1, confirmed.size)
    }

    @Test
    fun appVolumeChangeIsSentToPhone() {
        assertTrue(rewriter.volumeUpdates().isEmpty())
        appVolume = 0.7f
        val updates = rewriter.volumeUpdates().map { inner(it, 56) }
        assertEquals(listOf(relayId, podId), updates.map { it.string(3) })
        assertTrue(updates.all { it.float(1) == 0.7f && it.string(2) == group })
        assertTrue(rewriter.volumeUpdates().isEmpty())
    }

    @Test
    fun phoneIsNotInterruptedWhileDragging() {
        now = 10_000
        rewriter.fromClient(message(51, 55) { set(1, 0.6f) })
        // 途中的旧值不发回去
        appVolume = 0.5f
        assertTrue(rewriter.volumeUpdates().isEmpty())
        appVolume = 0.6f
        now += 5000
        assertTrue(rewriter.volumeUpdates().isEmpty())
        appVolume = 0.3f
        assertEquals(2, rewriter.volumeUpdates().size)
    }

    @Test
    fun ownFrameReadsBack() {
        val source = message(52, 56) { set(1, 0.5f) }
        val frame = DataFrame.read(DataFrame.of(source, 42).encode().inputStream())!!
        assertEquals(42L, frame.sequence)
        assertEquals(false, frame.isReply)
        assertEquals(true, frame.ack().isReply)
        assertEquals(42L, frame.ack().sequence)
        var seen: ByteArray? = null
        frame.rewrite { seen = it; listOf(it) }
        assertArrayEquals(source, seen)
    }

    @Test
    fun relayIsNotListedAsSpeaker() {
        assertTrue(ControlRelay.isRelay("SoundFerry"))
        assertTrue(ControlRelay.isRelay("SoundFerry (2)"))
        assertEquals(false, ControlRelay.isRelay("SoundFerry 客厅"))
    }

    @Test
    fun staleConfirmationIsIgnored() {
        rewriter.fromClient(message(51, 55) { set(1, 0.6f) })
        now = 5000
        rewriter.fromReceiver(message(52, 56) { set(1, 0.6f); set(3, podId) })
        assertTrue(confirmed.isEmpty())
    }

    @Test
    fun badOrForeignVolumeIsDropped() {
        assertNull(rewriter.fromClient(message(51, 55) { set(1, 1.5f); set(2, relayId) }))
        assertNull(rewriter.fromClient(message(51, 55) { set(1, Float.NaN); set(2, relayId) }))
        assertNull(rewriter.fromClient(message(51, 55) { set(1, 0.5f); set(2, "someone-else") }))
        assertNull(rewriter.fromClient(message(51, 55) { set(2, relayId) }))
        assertNull(rewriter.fromClient(message(120, 94) { set(1, group) }))
    }

    @Test
    fun relayPresentsItselfAsGroupLeader() {
        val info = inner(rewriter.fromReceiver(message(15, 20) { set(1, podId); set(2, "卧室"); set(41, "FF-route") }).single(), 20)
        assertEquals(relayId, info.string(19))
        assertEquals("Relay", info.string(2))
        assertEquals(group, info.string(26))
        assertEquals(1L, info.uint(29))
        assertEquals("00-route", info.string(41))

        val outputs = rewriter.fromReceiver(message(65, 69) {
            set(1, ProtoMessage().apply { set(1, "卧室"); set(2, podId) }.encode())
        }).single()
        val device = ProtoMessage.parse(inner(outputs, 69).bytes(1)!!)
        assertEquals("卧室", device.string(1))
        assertEquals(1L, device.uint(25))
        assertEquals(0.4f, device.float(24))
        val song = message(4, 9) { set(1, "song") }
        assertArrayEquals(song, rewriter.fromReceiver(song).single())
    }

    @Test
    fun frameRewriteKeepsSequence() {
        val original = message(51, 55) { set(1, 0.2f); set(2, relayId) }
        val payload = Bplist.encode(
            PValue.DictV(listOf("params" to PValue.DictV(listOf("data" to PValue.DataV(RelayRewriter.join(listOf(original)))))))
        )
        val head = java.nio.ByteBuffer.allocate(32).putInt(32 + payload.size).put("sync".toByteArray()).array()
        head[27] = 9
        val frame = DataFrame.read((head + payload).inputStream())!!
        assertArrayEquals(head + payload, frame.encode())
        val changed = frame.rewrite { m -> rewriter.fromClient(m)?.let(::listOf) }
        assertNotNull(changed)
        val out = changed!!.encode()
        assertEquals(out.size, java.nio.ByteBuffer.wrap(out).getInt(0))
        assertEquals(9, out[27].toInt())
        assertNull(frame.rewrite { null })
        assertEquals("rply", String(frame.ack().encode(), 4, 4))
        assertEquals(9, frame.ack().encode()[27].toInt())
    }

    @Test
    fun txtRoundTrip() {
        val txt = mapOf("gid" to group, "features" to "0x1,0x2", "empty" to "")
        assertEquals(txt, ControlRelay.parseTxt(ControlRelay.formatTxt(txt)))
    }

    @Test
    fun shiftedIdKeepsCase() {
        assertEquals("00FF", RelayRewriter.shiftHex("FFFF"))
        assertEquals("0b:aa", RelayRewriter.shiftHex("0a:aa"))
        assertEquals("zz", RelayRewriter.shiftHex("zz"))
    }
}
