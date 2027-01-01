package com.homepodplus.app.airplay

import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket

/** 不用配对就能读到的音箱状态。 */
object SpeakerStatus {
    /** 有会话在用音箱。投送和 HomeView 上的语音聊天都会置位，退出后清除。 */
    private const val SESSION_ACTIVE = 0x20000L

    /** 音箱是否正在被使用；读不到时返回 null。 */
    fun isBusy(host: String, port: Int): Boolean? = try {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(host, port), 3000)
            socket.soTimeout = 3000
            val reply = RtspLink(socket).request(
                RtspMessage("GET /info RTSP/1.0", listOf("CSeq" to "0", "User-Agent" to "AirPlay/550.10"))
            )
            busy(reply.body)
        }
    } catch (_: IOException) {
        null
    } catch (_: RuntimeException) {
        null // 回复不是有效的 plist
    }

    internal fun busy(info: ByteArray): Boolean? {
        val pairs = (Bplist.decode(info) as? PValue.DictV)?.pairs?.toMap() ?: return null
        val flags = (pairs["statusFlags"] as? PValue.IntV)?.v ?: return null
        return flags and SESSION_ACTIVE != 0L
    }
}
