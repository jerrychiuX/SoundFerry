package com.homepodplus.app

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.VolumeProvider
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import kotlin.math.roundToInt

/**
 * 把音箱音量交给系统：音量键和系统音量面板直接显示、调节音箱，而不是手机媒体音量。
 *
 * 系统把音量键发给最近一个进入播放状态的会话。音乐应用恢复播放后会排到前面，
 * 所以播放情况变化时要用 [claim] 重新排到最前。只在主线程使用。
 */
class RemoteVolume(private val context: Context) {
    companion object {
        const val STEP = 5
    }

    private val handler = Handler(Looper.getMainLooper())
    private val audio = context.getSystemService(AudioManager::class.java)
    private var session: MediaSession? = null
    private var provider: VolumeProvider? = null
    private var started = false

    private val claimRunnable = Runnable { claim() }
    private val reopenRunnable = Runnable { if (started) open() }
    private val playbackCallback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
            // 等音乐应用先更新完自己的会话状态
            handler.removeCallbacks(claimRunnable)
            handler.postDelayed(claimRunnable, 300)
        }
    }

    fun start() {
        if (started) return
        started = true
        open()
        audio.registerAudioPlaybackCallback(playbackCallback, handler)
    }

    fun stop() {
        if (!started) return
        started = false
        audio.unregisterAudioPlaybackCallback(playbackCallback)
        handler.removeCallbacks(claimRunnable)
        handler.removeCallbacks(reopenRunnable)
        close()
    }

    fun update(volume: Float) {
        val v = volume.roundToInt()
        provider?.let { if (it.currentVolume != v) it.currentVolume = v }
    }

    fun claim() {
        val s = session ?: return
        s.setPlaybackState(playback(PlaybackState.STATE_PAUSED))
        s.setPlaybackState(playback(PlaybackState.STATE_PLAYING))
    }

    private fun open() {
        if (session != null) return
        val p = object : VolumeProvider(VOLUME_CONTROL_ABSOLUTE, 100, CastController.state.value.volume.roundToInt()) {
            override fun onSetVolumeTo(volume: Int) = CastController.setVolume(volume.toFloat())

            override fun onAdjustVolume(direction: Int) {
                if (direction != 0) CastController.setVolume(CastController.state.value.volume + direction * STEP)
            }
        }
        provider = p
        session = MediaSession(context, "SpeakerVolume").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                    passToPlayer(mediaButtonIntent)
                    return true
                }
            }, handler)
            setPlaybackToRemote(p)
            isActive = true
        }
        claim()
    }

    private fun close() {
        session?.release()
        session = null
        provider = null
    }

    /** 本会话只管音量。播放键误发到这里时先让位，再把它转给真正的播放器。 */
    private fun passToPlayer(intent: Intent) {
        @Suppress("DEPRECATION")
        val event = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
        }
        if (event?.action != KeyEvent.ACTION_DOWN || event.repeatCount > 0) return
        sendKey(event.keyCode)
    }

    /**
     * 把媒体按键发给真正的播放器，发送前先让出自己的会话。
     * 要走系统按键：Apple Music 等应用不接受其他应用通过 MediaController 控制。
     */
    fun sendKey(keyCode: Int) {
        close()
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        handler.removeCallbacks(reopenRunnable)
        handler.postDelayed(reopenRunnable, 500)
    }

    private fun playback(state: Int) = PlaybackState.Builder()
        .setState(state, PlaybackState.PLAYBACK_POSITION_UNKNOWN, if (state == PlaybackState.STATE_PLAYING) 1f else 0f, SystemClock.elapsedRealtime())
        .build()
}
