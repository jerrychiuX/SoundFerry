package com.homepodplus.app.airplay

import java.io.ByteArrayOutputStream
import java.util.UUID

/**
 * iPhone 向 AirPlay 2 设备描述“正在播放”的消息，逐条以 POST /command 发送。
 * 带屏幕的音箱不显示旧的 DMAP 信息，只认这一种。格式参考 OwnTone。
 */
object MediaRemote {
    enum class Command { PLAY, PAUSE, TOGGLE, NEXT, PREVIOUS }

    private fun decodeEvent(body: ByteArray): Map<String, PValue>? =
        runCatching { (Bplist.decode(body) as? PValue.DictV)?.pairs?.toMap() }.getOrNull()

    /** 在音箱、Siri 或 iPhone 上调了音量时，音箱会报告新的音量；返回 0 到 100，其他事件返回 null。 */
    fun parseVolume(body: ByteArray): Float? {
        val event = decodeEvent(body) ?: return null
        if ((event["type"] as? PValue.StrV)?.s != "sendMediaRemoteCommand" || (event["value"] as? PValue.StrV)?.s != "dvlc") return null
        val params = (event["params"] as? PValue.DictV)?.pairs?.toMap().orEmpty()
        val level = when (val v = event["volume"] ?: params["volume"]) {
            is PValue.RealV -> v.v
            is PValue.IntV -> v.v.toDouble()
            else -> return null
        }
        return if (level in 0.0..1.0) (level * 100).toFloat() else null
    }

    /** 事件的名称，供日志排查没有识别的操作；没有名称时返回 null。 */
    fun describe(body: ByteArray): String? {
        val event = decodeEvent(body) ?: return null
        return listOf("type", "value", "modernMediaRemoteCommand").mapNotNull { (event[it] as? PValue.StrV)?.s }
            .joinToString(" ").take(80).ifEmpty { null }
    }

    /**
     * 解析音箱从事件通道发来的播放控制；其他事件返回 null。
     *
     * HomeView 用 value 里的四字代码；HomePod 有时不带 value，只在 modernMediaRemoteCommand 里给出数字编号。
     */
    fun parseCommand(body: ByteArray): Command? {
        val event = decodeEvent(body) ?: return null
        if ((event["type"] as? PValue.StrV)?.s != "sendMediaRemoteCommand") return null
        val value = (event["value"] as? PValue.StrV)?.s ?: return when ((event["modernMediaRemoteCommand"] as? PValue.StrV)?.s) {
            "0" -> Command.PLAY
            "1", "3" -> Command.PAUSE
            "2" -> Command.TOGGLE
            "4" -> Command.NEXT
            "5" -> Command.PREVIOUS
            else -> null
        }
        return when (value) {
            "play" -> Command.PLAY
            "paus", "stop" -> Command.PAUSE
            "plps" -> Command.TOGGLE
            "nitm" -> Command.NEXT
            "pitm" -> Command.PREVIOUS
            else -> null
        }
    }

    private const val MUSIC = "com.apple.Music"

    fun deviceInfo(name: String, deviceId: String, sessionId: String, groupId: String): ByteArray {
        val info = Proto().apply {
            string(1, UUID.nameUUIDFromBytes(deviceId.toByteArray()).toString().uppercase())
            string(2, name)
            string(3, name)
            string(4, "1.0")
            string(5, MUSIC)
            uint(7, 1)
            uint(8, 139)
            uint(9, 1)
            uint(10, 1)
            string(12, MUSIC)
            uint(13, 1)
            uint(14, 1)
            uint(17, 2)
            string(19, deviceId)
            uint(22, 1)
            string(41, sessionId)
            string(42, groupId)
        }
        val message = Proto().apply {
            uint(1, 15)
            bytes(20, info.toByteArray())
            string(85, UUID.randomUUID().toString().uppercase())
        }.toByteArray()
        val framed = Proto().apply { varint(message.size.toLong()) }.toByteArray() + message
        return Bplist.encode(dict("params" to dict("data" to PValue.DataV(framed))))
    }

    /** [elapsedMs] 是 [unixMs] 那一刻音箱实际播到的位置。 */
    fun nowPlaying(track: TrackInfo, elapsedMs: Long, unixMs: Long): ByteArray {
        val info = buildList<Pair<String, PValue>> {
            fun put(key: String, value: PValue) = add("kMRMediaRemoteNowPlayingInfo$key" to value)
            put("Title", PValue.StrV(track.title))
            put("Artist", PValue.StrV(track.artist))
            put("Album", PValue.StrV(track.album))
            if (track.durationMs > 0) put("Duration", PValue.RealV(track.durationMs / 1000.0))
            put("ElapsedTime", PValue.RealV(elapsedMs.coerceAtLeast(0) / 1000.0))
            put("PlaybackRate", PValue.RealV(if (track.playing) 1.0 else 0.0))
            put("DefaultPlaybackRate", PValue.RealV(1.0))
            put("Timestamp", PValue.DateV(unixMs))
            put("MediaType", PValue.StrV("MRMediaRemoteMediaTypeMusic"))
            put("UniqueIdentifier", PValue.IntV(track.id.toLong()))
            track.artwork?.let {
                put("ArtworkIdentifier", PValue.StrV("%08x".format(it.contentHashCode())))
                put("ArtworkMIMEType", PValue.StrV("image/jpeg"))
                put("ArtworkData", PValue.DataV(it))
            }
        }
        return command(
            "updateMRNowPlayingInfo",
            "type" to PValue.StrV("npi-text"),
            "mergePolicy" to PValue.StrV("replace"),
            "params" to PValue.DictV(info)
        )
    }

    /** 上一首、下一首、播放暂停切换、暂停、播放。 */
    fun supportedCommands(): ByteArray = command(
        "updateMRSupportedCommands",
        "mrSupportedCommandsFromSender" to PValue.ArrV(listOf(5L, 4L, 2L, 1L, 0L).map {
            PValue.DataV(Bplist.encode(dict("kCommandInfoCommandKey" to PValue.IntV(it), "kCommandInfoEnabledKey" to PValue.True)))
        })
    )

    fun playbackState(playing: Boolean): ByteArray =
        command("updateMRPlaybackState", "mrPlaybackState" to PValue.IntV(if (playing) 1 else 2))

    fun client(name: String, pid: Int): ByteArray {
        val client = Proto().apply {
            uint(1, pid.toLong())
            string(2, MUSIC)
            string(7, name)
        }
        return command("updateMRNowPlayingClient", "mrNowPlayingClient" to PValue.DataV(client.toByteArray()))
    }

    private fun dict(vararg pairs: Pair<String, PValue>) = PValue.DictV(pairs.toList())

    private fun command(type: String, vararg params: Pair<String, PValue>) =
        Bplist.encode(dict("type" to PValue.StrV(type), "params" to dict(*params)))

    /** 只含所需字段类型的 protobuf 写入器。 */
    private class Proto {
        private val out = ByteArrayOutputStream()

        fun varint(value: Long) {
            var v = value
            while (v and 0x7FL.inv() != 0L) {
                out.write((v and 0x7F or 0x80).toInt())
                v = v ushr 7
            }
            out.write(v.toInt())
        }

        fun uint(field: Int, value: Long) {
            varint(field.toLong() shl 3)
            varint(value)
        }

        fun bytes(field: Int, value: ByteArray) {
            varint((field.toLong() shl 3) or 2)
            varint(value.size.toLong())
            out.write(value)
        }

        fun string(field: Int, value: String) = bytes(field, value.toByteArray())

        fun toByteArray(): ByteArray = out.toByteArray()
    }
}
