package com.homepodplus.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat

/**
 * 投送时让手机外放静音，并识别落到手机媒体音量上的音量键。
 *
 * 音乐应用在前台时，系统会把音量键交给手机媒体音量，而不是 [RemoteVolume]。
 * 如果把音量压到 0，再按减小不会有任何变化，也就收不到通知；
 * 所以保留一个很低的刻度并静音，这样加和减都能识别。
 */
class PhoneMute(private val context: Context, private val onStep: (Int) -> Unit) {
    companion object {
        const val HOLD = 2
        private const val TOP = 4
        private const val ACTION = "android.media.VOLUME_CHANGED_ACTION"
        private const val EXTRA_TYPE = "android.media.EXTRA_VOLUME_STREAM_TYPE"
        private const val EXTRA_VALUE = "android.media.EXTRA_VOLUME_STREAM_VALUE"
        private const val EXTRA_PREV = "android.media.EXTRA_PREV_VOLUME_STREAM_VALUE"
        private const val STREAM = AudioManager.STREAM_MUSIC

        /** 刻度到了边缘，需要放回 [HOLD]。 */
        fun atEdge(index: Int) = index <= 0 || index >= TOP

        /** 1 为增大，-1 为减小，0 为没有变化或是自己放回 [HOLD]。 */
        fun stepOf(prev: Int, value: Int): Int = when {
            prev < 0 || value < 0 || prev == value -> 0
            value == HOLD && atEdge(prev) -> 0
            value > prev -> 1
            else -> -1
        }
    }

    private val audio = context.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    @Volatile private var saved = -1

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            if (saved < 0 || intent.getIntExtra(EXTRA_TYPE, -1) != STREAM) return
            val value = intent.getIntExtra(EXTRA_VALUE, -1)
            val step = stepOf(intent.getIntExtra(EXTRA_PREV, -1), value)
            if (step == 0) return
            if (atEdge(value)) hold() else mute()
            onStep(step)
        }
    }

    // 切换耳机等情况会让声音重新出来
    private val poller = object : Runnable {
        override fun run() {
            if (saved < 0) return
            val index = audio.getStreamVolume(STREAM)
            if (index != 0) if (atEdge(index)) hold() else mute()
            handler.postDelayed(this, 100)
        }
    }

    @Synchronized
    fun start() {
        if (saved >= 0) return
        saved = audio.getStreamVolume(STREAM)
        hold()
        ContextCompat.registerReceiver(context, receiver, IntentFilter(ACTION), ContextCompat.RECEIVER_NOT_EXPORTED)
        handler.postDelayed(poller, 100)
    }

    @Synchronized
    fun stop() {
        val volume = saved
        if (volume < 0) return
        saved = -1
        handler.removeCallbacks(poller)
        runCatching { context.unregisterReceiver(receiver) }
        // 静音时读到的是 0；不是 0 说明用户刚自己调过
        runCatching { if (audio.getStreamVolume(STREAM) <= HOLD) audio.setStreamVolume(STREAM, volume, 0) }
    }

    private fun hold() {
        runCatching { audio.setStreamVolume(STREAM, HOLD, 0) }
        mute()
    }

    private fun mute() {
        runCatching { audio.adjustStreamVolume(STREAM, AudioManager.ADJUST_MUTE, 0) }
        // 个别设备不支持静音，退回到音量 0
        runCatching { if (audio.getStreamVolume(STREAM) != 0) audio.setStreamVolume(STREAM, 0, 0) }
    }
}
