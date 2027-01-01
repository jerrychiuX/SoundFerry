package com.homepodplus.app.airplay

import com.homepodplus.app.airplay.AirplayCrypto.chacha20Poly1305Decrypt
import com.homepodplus.app.airplay.AirplayCrypto.chacha20Poly1305Encrypt
import com.homepodplus.app.airplay.AirplayCrypto.counterNonce8
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket

/** 一条 RTSP 或 HTTP 消息，请求和回复通用。 */
class RtspMessage(val first: String, val headers: List<Pair<String, String>>, val body: ByteArray = ByteArray(0)) {
    fun header(name: String): String? = headers.firstOrNull { it.first.equals(name, true) }?.second

    fun copy(first: String = this.first, body: ByteArray = this.body) = RtspMessage(first, headers, body)

    fun encode(): ByteArray {
        val head = buildString {
            append(first).append("\r\n")
            for ((k, v) in headers) if (!k.equals("Content-Length", true)) append("$k: $v\r\n")
            append("Content-Length: ${body.size}\r\n\r\n")
        }
        return head.toByteArray() + body
    }

    companion object {
        private const val MAX_HEAD = 64 * 1024
        private const val MAX_BODY = 8 * 1024 * 1024

        /** 连接在两条消息之间正常关闭时返回 null。 */
        fun read(input: InputStream): RtspMessage? {
            val head = ByteArrayOutputStream()
            var tail = 0
            while (tail != 0x0D0A0D0A) {
                val b = input.read()
                if (b < 0) {
                    if (head.size() == 0) return null
                    throw EOFException()
                }
                head.write(b)
                tail = (tail shl 8) or b
                if (head.size() > MAX_HEAD) throw IOException("header too large")
            }
            val lines = head.toString("UTF-8").trim().split("\r\n")
            val headers = lines.drop(1).mapNotNull { line ->
                val colon = line.indexOf(':')
                if (colon > 0) line.substring(0, colon).trim() to line.substring(colon + 1).trim() else null
            }
            val length = headers.firstOrNull { it.first.equals("Content-Length", true) }?.second?.toIntOrNull() ?: 0
            if (length !in 0..MAX_BODY) throw IOException("body too large")
            return RtspMessage(lines[0], headers, input.readExactly(length))
        }
    }
}

internal fun InputStream.readExactly(count: Int): ByteArray {
    val out = ByteArray(count)
    var at = 0
    while (at < count) {
        val n = read(out, at, count - at)
        if (n < 0) throw EOFException()
        at += n
    }
    return out
}

/** HomeKit 加密分帧：两字节小端长度、密文、16 字节校验。 */
private class HapInput(private val source: InputStream, private val key: ByteArray) : InputStream() {
    private var counter = 0L
    private var frame = ByteArray(0)
    private var at = 0

    private fun fill(): Boolean {
        while (at >= frame.size) {
            val low = source.read()
            if (low < 0) return false
            val high = source.read()
            if (high < 0) throw EOFException()
            val length = byteArrayOf(low.toByte(), high.toByte())
            val sealed = source.readExactly((low or (high shl 8)) + 16)
            frame = chacha20Poly1305Decrypt(key, counterNonce8(counter++), sealed, length)
                ?: throw IOException("decrypt failed")
            at = 0
        }
        return true
    }

    override fun read(): Int = if (fill()) frame[at++].toInt() and 0xFF else -1

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (!fill()) return -1
        val n = minOf(len, frame.size - at)
        System.arraycopy(frame, at, b, off, n)
        at += n
        return n
    }
}

private class HapOutput(private val target: OutputStream, private val key: ByteArray) : OutputStream() {
    private var counter = 0L

    override fun write(b: Int) = write(byteArrayOf(b.toByte()))

    override fun write(b: ByteArray, off: Int, len: Int) {
        val out = ByteArrayOutputStream(len + 64)
        var at = off
        while (at < off + len) {
            val n = minOf(1024, off + len - at)
            val length = byteArrayOf(n.toByte(), (n shr 8).toByte())
            out.write(length)
            out.write(chacha20Poly1305Encrypt(key, counterNonce8(counter++), b.copyOfRange(at, at + n), length))
            at += n
        }
        target.write(out.toByteArray())
    }
}

/** 一条 TCP 连接，配对后可以切换为加密。 */
class RtspLink(val socket: Socket) : Closeable {
    var input: InputStream = socket.getInputStream().buffered()
        private set
    private var output: OutputStream = socket.getOutputStream()

    init {
        socket.tcpNoDelay = true
    }

    fun secure(outKey: ByteArray, inKey: ByteArray) {
        input = HapInput(input, inKey)
        output = HapOutput(output, outKey)
    }

    @Synchronized
    fun send(data: ByteArray) {
        output.write(data)
        output.flush()
    }

    fun request(message: RtspMessage): RtspMessage {
        send(message.encode())
        return RtspMessage.read(input) ?: throw EOFException()
    }

    override fun close() {
        try {
            socket.close()
        } catch (_: IOException) {
        }
    }
}
