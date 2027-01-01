package com.homepodplus.app.airplay

import java.io.ByteArrayOutputStream

/** 正在播放的歌曲。[positionMs] 是 [positionAtMs]（开机时间）那一刻的进度。 */
class TrackInfo(
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val positionMs: Long,
    val positionAtMs: Long,
    val playing: Boolean,
    /** JPEG 封面；没有时为 null。 */
    val artwork: ByteArray?
) {
    val id: Int get() = "$title\n$artist\n$album".hashCode() and 0x7FFFFFFF

    fun positionNow(nowMs: Long): Long = if (playing) positionMs + (nowMs - positionAtMs) else positionMs
}

/** AirPlay 沿用 iTunes 的 DMAP 格式传歌曲信息：4 字符标签 + 大端长度 + 内容。 */
object Dmap {
    fun encode(track: TrackInfo): ByteArray {
        val song = ByteArrayOutputStream()
        // mikd 必须排在最前
        song.put("mikd", number(2, 1))
        song.put("asdk", number(0, 1))
        song.put("miid", number(track.id.toLong(), 4))
        song.put("mper", number(track.id.toLong(), 8))
        song.put("minm", track.title.toByteArray())
        song.put("asar", track.artist.toByteArray())
        song.put("asaa", track.artist.toByteArray())
        song.put("asal", track.album.toByteArray())
        song.put("astm", number(track.durationMs.coerceIn(0, Int.MAX_VALUE.toLong()), 4))
        // 声明这首歌有封面，否则部分设备不显示
        song.put("ased", number(1, 2))
        song.put("asac", number(if (track.artwork != null) 1 else 0, 2))
        return ByteArrayOutputStream().apply { put("mlit", song.toByteArray()) }.toByteArray()
    }

    private fun ByteArrayOutputStream.put(tag: String, data: ByteArray) {
        write(tag.toByteArray(Charsets.US_ASCII))
        write(number(data.size.toLong(), 4))
        write(data)
    }

    private fun number(value: Long, size: Int) = ByteArray(size) { (value shr (8 * (size - 1 - it))).toByte() }
}

/** 歌曲起止位置换算成音频流的时间戳（32 位循环）。 */
class TrackClock(rtpNow: Long, positionMs: Long, durationMs: Long, rate: Int) {
    val start = (rtpNow - positionMs * rate / 1000) and MASK
    val now = rtpNow and MASK
    val end = if (durationMs > 0) (start + durationMs * rate / 1000) and MASK else now

    /** 与 [other] 的起点相差多少个采样，已考虑循环。 */
    fun drift(other: TrackClock): Long = kotlin.math.abs((start - other.start).toInt().toLong())

    private companion object {
        const val MASK = 0xFFFFFFFFL
    }
}
