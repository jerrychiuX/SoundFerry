package com.homepodplus.app

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.provider.Settings
import android.service.notification.NotificationListenerService
import com.homepodplus.app.airplay.TrackInfo
import java.io.ByteArrayOutputStream

/** 系统只向有通知使用权的应用提供正在播放的歌曲。这里不读取任何通知。 */
class NowPlayingAccess : NotificationListenerService()

/** 读取其他应用正在播放的歌曲。[read] 会压缩封面，要在后台线程调用。 */
class NowPlaying(private val context: Context) {
    companion object {
        private const val ART_SIZE = 600

        private fun component(context: Context) = ComponentName(context, NowPlayingAccess::class.java)

        fun hasAccess(context: Context): Boolean =
            context.getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(component(context))

        fun accessSettings(context: Context): Intent =
            if (Build.VERSION.SDK_INT >= 30) {
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component(context).flattenToString())
            } else {
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            }
    }

    private val manager = context.getSystemService(MediaSessionManager::class.java)
    private var lastPlayer: String? = null
    private var lastArt: Bitmap? = null
    private var lastJpeg: ByteArray? = null

    /** 没有权限或没有播放器时返回 null；都已暂停时返回最近播放的那个。 */
    fun read(): TrackInfo? {
        if (!hasAccess(context)) return null
        val players = manager.getActiveSessions(component(context)).filter { it.packageName != context.packageName }
        val player = players.firstOrNull { isPlaying(it.playbackState) }
            ?: players.firstOrNull { it.packageName == lastPlayer }
            ?: return null
        lastPlayer = player.packageName
        return track(player)
    }

    private fun isPlaying(state: PlaybackState?) =
        state?.state == PlaybackState.STATE_PLAYING || state?.state == PlaybackState.STATE_BUFFERING

    private fun track(player: MediaController): TrackInfo? {
        val meta = player.metadata ?: return null
        val state = player.playbackState ?: return null
        fun text(vararg keys: String) = keys.firstNotNullOfOrNull { k -> meta.getString(k)?.takeIf { it.isNotBlank() } }.orEmpty()
        val title = text(MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
        if (title.isEmpty()) return null
        return TrackInfo(
            title = title,
            artist = text(MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE),
            album = text(MediaMetadata.METADATA_KEY_ALBUM),
            durationMs = meta.getLong(MediaMetadata.METADATA_KEY_DURATION),
            positionMs = state.position.coerceAtLeast(0),
            positionAtMs = state.lastPositionUpdateTime,
            playing = isPlaying(state),
            artwork = jpeg(
                meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                    ?: meta.getBitmap(MediaMetadata.METADATA_KEY_ART)
                    ?: meta.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
            )
        )
    }

    /** 每次读到的都是新的 Bitmap 对象，内容没变就沿用上次的结果，避免重复压缩和发送。 */
    private fun jpeg(art: Bitmap?): ByteArray? {
        if (art == null) return null
        if (lastArt?.sameAs(art) == true) return lastJpeg
        val soft = if (art.config == Bitmap.Config.HARDWARE) art.copy(Bitmap.Config.ARGB_8888, false) else art
        val scale = ART_SIZE.toFloat() / maxOf(soft.width, soft.height)
        val scaled = if (scale < 1f) {
            Bitmap.createScaledBitmap(soft, (soft.width * scale).toInt().coerceAtLeast(1), (soft.height * scale).toInt().coerceAtLeast(1), true)
        } else {
            soft
        }
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 88, out)
        lastArt = art
        lastJpeg = out.toByteArray()
        return lastJpeg
    }
}
