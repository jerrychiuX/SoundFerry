package com.homepodplus.app.airplay

import java.io.ByteArrayOutputStream
import java.util.UUID

/** 能改写个别字段、其余内容原样保留的 protobuf 消息。 */
class ProtoMessage private constructor(private val fields: MutableList<Field>) {
    private class Field(val number: Int, val wire: Int, val varint: Long, val data: ByteArray)

    constructor() : this(ArrayList())

    fun bytes(number: Int): ByteArray? = fields.lastOrNull { it.number == number && it.wire == 2 }?.data
    fun string(number: Int): String? = bytes(number)?.toString(Charsets.UTF_8)
    fun uint(number: Int): Long? = fields.lastOrNull { it.number == number && it.wire == 0 }?.varint
    fun float(number: Int): Float? = fields.lastOrNull { it.number == number && it.wire == 5 }?.data?.let { b ->
        Float.fromBits((0..3).fold(0) { v, i -> v or ((b[i].toInt() and 0xFF) shl (8 * i)) })
    }

    fun set(number: Int, value: ByteArray) = put(Field(number, 2, 0, value))
    fun set(number: Int, value: String) = set(number, value.toByteArray())
    fun set(number: Int, value: Long) = put(Field(number, 0, value, EMPTY))
    fun set(number: Int, value: Boolean) = set(number, if (value) 1L else 0L)
    fun set(number: Int, value: Float) {
        val bits = value.toRawBits()
        put(Field(number, 5, 0, ByteArray(4) { (bits shr (8 * it)).toByte() }))
    }

    private fun put(field: Field) {
        val at = fields.indexOfFirst { it.number == field.number }
        if (at < 0) {
            fields.add(field)
        } else {
            fields[at] = field
            for (i in fields.lastIndex downTo at + 1) if (fields[i].number == field.number) fields.removeAt(i)
        }
    }

    /** 改写重复字段中的每一个子消息。 */
    fun editEach(number: Int, edit: (ProtoMessage) -> Unit) {
        for (i in fields.indices) {
            val f = fields[i]
            if (f.number == number && f.wire == 2) fields[i] = Field(number, 2, 0, parse(f.data).also(edit).encode())
        }
    }

    fun encode(): ByteArray {
        val out = ByteArrayOutputStream()
        for (f in fields) {
            writeVarint(out, (f.number.toLong() shl 3) or f.wire.toLong())
            when (f.wire) {
                0 -> writeVarint(out, f.varint)
                2 -> {
                    writeVarint(out, f.data.size.toLong())
                    out.write(f.data)
                }
                else -> out.write(f.data)
            }
        }
        return out.toByteArray()
    }

    companion object {
        private val EMPTY = ByteArray(0)

        fun parse(data: ByteArray): ProtoMessage {
            val fields = ArrayList<Field>()
            var at = 0
            while (at < data.size) {
                val (tag, afterTag) = readVarint(data, at)
                val number = (tag ushr 3).toInt()
                val wire = (tag and 7).toInt()
                at = afterTag
                if (wire == 0) {
                    val (value, next) = readVarint(data, at)
                    fields.add(Field(number, wire, value, EMPTY))
                    at = next
                    continue
                }
                val size = when (wire) {
                    1 -> 8L
                    2 -> readVarint(data, at).let { at = it.second; it.first }
                    5 -> 4L
                    else -> throw IllegalArgumentException("wire type $wire")
                }
                require(size in 0..(data.size - at).toLong()) { "truncated field" }
                fields.add(Field(number, wire, 0, data.copyOfRange(at, at + size.toInt())))
                at += size.toInt()
            }
            return ProtoMessage(fields)
        }

        fun readVarint(data: ByteArray, start: Int): Pair<Long, Int> {
            var value = 0L
            var at = start
            var shift = 0
            while (true) {
                require(at < data.size && shift < 64) { "bad varint" }
                val b = data[at++].toInt()
                value = value or ((b and 0x7F).toLong() shl shift)
                if (b and 0x80 == 0) return value to at
                shift += 7
            }
        }

        fun writeVarint(out: ByteArrayOutputStream, value: Long) {
            var v = value
            while (v and 0x7FL.inv() != 0L) {
                out.write((v and 0x7F or 0x80).toInt())
                v = v ushr 7
            }
            out.write(v.toInt())
        }
    }
}

/**
 * 改写 iPhone 与 HomePod 之间的遥控消息，让 iPhone 把本机当作这一组的控制者。
 * 歌曲、封面等其余消息原样转发；音量命令交给 HomePod 执行，由它给出真正的回复。
 */
class RelayRewriter(
    private val identifier: String,
    private val name: String,
    private val receiverId: String,
    private val groupId: String,
    private val volume: () -> Float,
    private val onVolume: (Float) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private var wanted: Float? = null
    private var wantedAt = 0L

    /** iPhone 目前显示的音量。 */
    private var shown = volume()

    /**
     * 在 SoundFerry 里调了音量时，返回要发给 iPhone 的通知，没有变化时为空。
     * iPhone 自己正在拖动时先不发，以免滑块来回跳。
     */
    fun volumeUpdates(): List<ByteArray> {
        val level = volume().coerceIn(0f, 1f)
        synchronized(this) {
            if (Math.abs(level - shown) < 0.004f || (wantedAt > 0 && clock() - wantedAt < 1500)) return emptyList()
            shown = level
        }
        return listOf(identifier, receiverId).map { id ->
            val change = ProtoMessage().apply {
                set(1, level)
                set(2, groupId)
                set(3, id)
            }
            ProtoMessage().apply {
                set(1, VOLUME_DID_CHANGE)
                set(56, change.encode())
                set(85, UUID.randomUUID().toString().uppercase())
            }.encode()
        }
    }

    /** iPhone 发给 HomePod 的消息；返回 null 表示不转发。 */
    fun fromClient(message: ByteArray): ByteArray? {
        val root = ProtoMessage.parse(message)
        when (root.uint(1)) {
            DEVICE_INFO -> return root.edit(20) { info ->
                for (field in intArrayOf(1, 19, 20, 26, 32, 41, 42)) info.shift(field)
            }
            SET_VOLUME -> {
                val inner = root.bytes(55)?.let(ProtoMessage::parse) ?: return null
                val level = inner.float(1)
                if (!isOurs(inner.string(2)) || level == null || level !in 0f..1f) return null
                synchronized(this) {
                    wanted = level
                    wantedAt = clock()
                    shown = level
                }
                inner.set(2, receiverId)
                root.set(55, inner.encode())
                return root.encode()
            }
            GET_VOLUME -> {
                val inner = ProtoMessage.parse(root.bytes(53) ?: ByteArray(0))
                if (!isOurs(inner.string(1))) return null
                inner.set(1, receiverId)
                root.set(53, inner.encode())
                return root.encode()
            }
            // 组由 HomePod 自己决定，转发过去会让现有的遥控通道失效
            CONFIGURE_CONNECTION ->
                if (!root.bytes(94)?.let(ProtoMessage::parse)?.string(1).isNullOrEmpty()) return null
        }
        return message
    }

    /**
     * HomePod 发给 iPhone 的消息。iPhone 把中转和 HomePod 看成同组的两台设备，
     * 所以音量变化要用两个编号各说一遍，只说中转的话 HomePod 的音量条不会动。
     */
    fun fromReceiver(message: ByteArray): List<ByteArray> {
        val changed = rewrite(message)
        val type = ProtoMessage.parse(message).uint(1)
        val perDevice = type == VOLUME_DID_CHANGE || type == VOLUME_CAPABILITIES_CHANGED
        return if (perDevice && !changed.contentEquals(message)) listOf(message, changed) else listOf(changed)
    }

    private fun rewrite(message: ByteArray): ByteArray {
        val root = ProtoMessage.parse(message)
        return when (root.uint(1)) {
            DEVICE_INFO, DEVICE_INFO_UPDATE -> root.edit(20) { info ->
                info.set(1, identifier)
                info.set(2, name)
                info.set(19, identifier)
                info.shift(20)
                info.shift(41)
                for (field in intArrayOf(26, 32, 42)) info.set(field, groupId)
                info.set(29, true)
                info.set(45, 1L)
                info.set(46, 1L)
            }
            UPDATE_OUTPUT_DEVICE -> root.edit(69) { update ->
                update.set(2, groupId)
                for (list in intArrayOf(1, 3)) update.editEach(list) { device ->
                    if (!device.string(2).equals(receiverId, true)) return@editEach
                    for (field in intArrayOf(3, 34, 51)) device.set(field, groupId)
                    device.set(8, false)
                    device.set(28, true)
                    device.set(35, true)
                    device.set(25, true)
                    device.set(37, ABSOLUTE)
                    device.set(24, volume())
                }
            }
            VOLUME_DID_CHANGE -> root.edit(56) { change ->
                if (!change.string(3).equals(receiverId, true)) return@edit
                change.float(1)?.let {
                    synchronized(this) { shown = it }
                    confirm(it)
                }
                change.set(3, identifier)
                change.set(2, groupId)
            }
            VOLUME_AVAILABILITY -> root.edit(22, ::makeAvailable)
            VOLUME_CAPABILITIES_CHANGED -> root.edit(68) { change ->
                if (!change.string(4).equals(receiverId, true)) return@edit
                change.set(4, identifier)
                change.set(3, groupId)
                change.set(1, ProtoMessage.parse(change.bytes(1) ?: ByteArray(0)).also(::makeAvailable).encode())
            }
            else -> message
        }
    }

    /** 只采用与刚才的命令相符的音量；其他变化由推流连接上的通知处理。 */
    private fun confirm(level: Float) {
        synchronized(this) {
            val target = wanted ?: return
            if (clock() - wantedAt > 3000) {
                wanted = null
                return
            }
            if (Math.abs(level - target) > 0.0001f) return
            wanted = null
        }
        onVolume(level * 100f)
    }

    private fun makeAvailable(message: ProtoMessage) {
        message.set(1, true)
        message.set(2, ABSOLUTE)
    }

    private fun isOurs(id: String?) =
        id.isNullOrEmpty() || id.equals(identifier, true) || id.equals(receiverId, true) || id.equals(groupId, true)

    private fun ProtoMessage.edit(field: Int, change: (ProtoMessage) -> Unit): ByteArray {
        set(field, ProtoMessage.parse(bytes(field) ?: ByteArray(0)).also(change).encode())
        return encode()
    }

    private fun ProtoMessage.shift(field: Int) {
        val value = string(field)
        if (!value.isNullOrEmpty()) set(field, shiftHex(value))
    }

    companion object {
        private const val DEVICE_INFO = 15L
        private const val VOLUME_AVAILABILITY = 17L
        private const val DEVICE_INFO_UPDATE = 37L
        private const val GET_VOLUME = 49L
        private const val SET_VOLUME = 51L
        private const val VOLUME_DID_CHANGE = 52L
        private const val VOLUME_CAPABILITIES_CHANGED = 64L
        private const val UPDATE_OUTPUT_DEVICE = 65L
        private const val CONFIGURE_CONNECTION = 120L
        private const val ABSOLUTE = 2L

        /** 稳定地换一个编号，避免同一台设备以两条连接出现时互相冲突。 */
        fun shiftHex(id: String): String {
            val first = id.take(2).toIntOrNull(16) ?: return id
            val shifted = "%02x".format((first + 1) % 256)
            return (if (id == id.uppercase()) shifted.uppercase() else shifted) + id.drop(2)
        }

        /** 拆开一帧里的多条消息；个别消息没有长度前缀。 */
        fun split(data: ByteArray): List<ByteArray> {
            val out = ArrayList<ByteArray>()
            var at = 0
            while (at < data.size) {
                if (data[at].toInt() == 0x08) {
                    out.add(data.copyOfRange(at, data.size))
                    break
                }
                val (size, start) = ProtoMessage.readVarint(data, at)
                require(size in 0..(data.size - start).toLong()) { "truncated message" }
                out.add(data.copyOfRange(start, start + size.toInt()))
                at = start + size.toInt()
            }
            return out
        }

        fun join(messages: List<ByteArray>): ByteArray {
            val out = ByteArrayOutputStream()
            for (m in messages) {
                ProtoMessage.writeVarint(out, m.size.toLong())
                out.write(m)
            }
            return out.toByteArray()
        }
    }
}
