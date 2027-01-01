package com.homepodplus.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import com.homepodplus.app.airplay.AirplayDevice
import com.homepodplus.app.airplay.ControlRelay
import android.view.KeyEvent
import com.homepodplus.app.airplay.MediaRemote
import com.homepodplus.app.airplay.RaopSender
import com.homepodplus.app.airplay.SpeakerStatus
import com.homepodplus.app.audio.AudioCapture
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class CastService : Service() {

    companion object {
        const val ACTION_START = "com.homepodplus.app.action.START"
        const val ACTION_RETARGET = "com.homepodplus.app.action.RETARGET"
        const val ACTION_RECONNECT = "com.homepodplus.app.action.RECONNECT"
        const val EXTRA_INDEX = "index"
        const val ACTION_STOP = "com.homepodplus.app.action.STOP"
        const val ACTION_TEST_TONE = "com.homepodplus.app.action.TEST_TONE"
        const val ACTION_VOL_UP = "com.homepodplus.app.action.VOL_UP"
        const val ACTION_VOL_DOWN = "com.homepodplus.app.action.VOL_DOWN"
        const val EXTRA_RESULT_CODE = "resultCode"
        const val EXTRA_DATA = "data"
        const val EXTRA_HOST = "host"
        const val EXTRA_PORT = "port"
        const val EXTRA_NAME = "name"
        const val EXTRA_IS_DUAL = "isDual"
        private const val CHANNEL_ID = "cast"
        private const val NOTIF_ID = 1
    }

    @Volatile private var projection: MediaProjection? = null
    private var capture: AudioCapture? = null
    private val activeSenders = java.util.concurrent.CopyOnWriteArrayList<RaopSender>() // 切换音箱时采集线程仍在遍历
    @Volatile
    private var links = SpeakerLinks(0)
    private var savedTargetDevices: List<AirplayDevice> = emptyList()
    @Volatile private var streamingSeconds: Long = 0L
    val sender1: RaopSender? get() = activeSenders.getOrNull(0)
    val sender2: RaopSender? get() = activeSenders.getOrNull(1)
    private var stopping = false
    private var sessionGeneration = 0
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    @Volatile
    private var testToneOn = false
    private var testToneThread: Thread? = null

    // 手机外放自动静音与物理音量键监听
    private val uiHandler = Handler(Looper.getMainLooper())
    private var remoteVolume: RemoteVolume? = null

    // 左右声道分离缓冲区（复用 ShortArray，消除音频高频推流 GC 开销）
    private var splitLeftBuf = ShortArray(0)
    private var splitRightBuf = ShortArray(0)

    // 连接就绪与首包推流状态（确保 Live Update 仅在推流完全就绪后弹出）
    @Volatile private var hasCapturedPcm = false
    private var lastSoundAt = 0L // 只在采集线程使用
    @Volatile private var hasPushedFirstFrame = false

    // 观察 CastController 状态刷新通知
    @Volatile private var serviceScope: CoroutineScope? = null

    private val nowPlaying by lazy { NowPlaying(this) }

    /** 音乐应用在前台时，音量键会落到手机媒体音量上，这里转成一次音箱音量调节。 */
    private val phoneMute by lazy {
        PhoneMute(this) { step ->
            val st = CastController.state.value
            if (!stopping && st.connected && st.dualConfig.hardwareVolControl) {
                CastController.setVolume(st.volume + step * RemoteVolume.STEP)
                remoteVolume?.claim()
            }
        }
    }

    @Synchronized
    private fun syncRemoteVolume(st: CastController.UiState) {
        if (serviceScope == null) return
        if (st.connected && st.dualConfig.hardwareVolControl) {
            val remote = remoteVolume ?: RemoteVolume(this).also { remoteVolume = it }
            remote.start()
            remote.update(st.volume)
        } else {
            remoteVolume?.stop()
        }
    }

    /** 收尾可能发生在网络线程上，加锁避免会话被重新建出来。 */
    @Synchronized
    private fun releaseRemoteVolume() {
        remoteVolume?.stop()
        remoteVolume = null
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopCasting()
                stopSelf()
            }
            ACTION_VOL_UP -> {
                val cur = CastController.state.value.volume
                CastController.setVolume((cur + 10f).coerceIn(0f, 100f))
            }
            ACTION_VOL_DOWN -> {
                val cur = CastController.state.value.volume
                CastController.setVolume((cur - 10f).coerceIn(0f, 100f))
            }
            ACTION_TEST_TONE -> toggleTestTone()
            ACTION_START -> startCasting(intent)
            ACTION_RETARGET -> retarget()
            ACTION_RECONNECT -> reconnectSpeaker(intent.getIntExtra(EXTRA_INDEX, -1), sessionGeneration, manual = true)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        cleanup()
        super.onDestroy()
    }

    private fun startCasting(intent: Intent) {
        if (stopping) return
        stopping = false
        hasCapturedPcm = false
        hasPushedFirstFrame = false
        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        @Suppress("DEPRECATION")
        val data = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(EXTRA_DATA, Intent::class.java)
        } else {
            intent.getParcelableExtra(EXTRA_DATA)
        } ?: run {
            stopSelf()
            return
        }

        val isDual = intent.getBooleanExtra(EXTRA_IS_DUAL, true)
        val config = CastController.state.value.dualConfig

        val targetDevices: List<AirplayDevice>

        if (isDual && config.isConfigured) {
            val count = config.deviceCount.coerceIn(1, 4)
            targetDevices = config.speakers.take(count).mapIndexed { idx, spk ->
                AirplayDevice(
                    name = spk.name.ifBlank { "设备 ${idx + 1}" },
                    host = spk.host,
                    port = spk.port,
                    type = "_airplay._tcp.local"
                )
            }
        } else {
            val host = intent.getStringExtra(EXTRA_HOST) ?: run {
                stopSelf()
                return
            }
            val port = intent.getIntExtra(EXTRA_PORT, 7000)
            val name = intent.getStringExtra(EXTRA_NAME) ?: host
            targetDevices = listOf(
                AirplayDevice(name = name, host = host, port = port, type = "_airplay._tcp.local")
            )
        }

        savedTargetDevices = targetDevices
        streamingSeconds = 0L
        CastController.updateCurrentDuration(0L)

        startForegroundCompat()
        CastController.setConnecting(targetDevices)

        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val proj = mpm.getMediaProjection(resultCode, data) ?: run {
            CastController.addLog("无法创建屏幕捕获会话")
            CastController.resetConnection("无法创建屏幕捕获会话")
            stopSelf()
            return
        }
        projection = proj
        proj.registerCallback(
            object : MediaProjection.Callback() {
                override fun onStop() {
                    // 自己结束投送时也会收到回调，此时 projection 已清空
                    if (projection !== proj) return
                    CastController.addLog("屏幕捕获授权被系统撤销")
                    stopCasting()
                    CastController.resetConnection("共享被系统结束")
                    stopSelf()
                }
            },
            Handler(Looper.getMainLooper())
        )

        // 投送启动：自动静音手机外放，开启物理音量键联动
        phoneMute.start()

        // 启动反应式状态监听，当音量或配置变化时即时刷新通知；运行推流时长计数与定时重连
        serviceScope?.cancel()
        val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
        serviceScope = scope
        scope.launch {
            CastController.state.collect { st ->
                    if (!stopping) syncRemoteVolume(st)
                if (st.streaming && !stopping) {
                    updateLiveNotification()
                }
            }
        }
        scope.launch {
            AppSettings.state.map { it.homePodVolume }.distinctUntilChanged().collect { on ->
                for (sender in activeSenders.toList()) sender.useRelay(on)
            }
        }
        scope.launch {
            while (!stopping) {
                kotlinx.coroutines.delay(1000L)
                if (!stopping && links.isLive()) {
                    streamingSeconds++
                    CastController.updateCurrentDuration(streamingSeconds)
                    val cfg = CastController.state.value.dualConfig
                    if (cfg.autoReconnectEnabled && cfg.autoReconnectMinutes > 0) {
                        val limitSec = cfg.autoReconnectMinutes * 60L
                        if (streamingSeconds >= limitSec) {
                            reconnectSenders("已持续播放 ${cfg.autoReconnectMinutes} 分钟，达到定时重连阈值")
                        }
                    }
                }
            }
        }

        scope.launch(Dispatchers.Default) {
            while (!stopping) {
                kotlinx.coroutines.delay(1000L)
                if (!AppSettings.state.value.songInfo || !CastController.state.value.connected) continue
                val track = try {
                    nowPlaying.read()
                } catch (e: Exception) {
                    null // 权限可能刚被收回
                } ?: continue
                activeSenders.forEach { it.nowPlaying = track }
            }
        }

        val gen = ++sessionGeneration
        links = SpeakerLinks(targetDevices.size)
        publishLinks()
        activeSenders.clear()

        for (i in targetDevices.indices) {
            val snd = createSender(targetDevices[i], i, gen)
            snd.songInfo = AppSettings.state.value.songInfo
            activeSenders.add(snd)
        }
        CastController.setStreamingMulti(activeSenders)

        capture = AudioCapture(
            proj,
            { samples, rate ->
                hasCapturedPcm = true
                val allConnected = links.isLive()
                if (allConnected && !hasPushedFirstFrame) {
                    hasPushedFirstFrame = true
                    uiHandler.post { updateLiveNotification() }
                }
                trackSilence(samples, allConnected)
                if (!testToneOn) {
                    val count = activeSenders.size
                    if (count == 1) {
                        activeSenders.getOrNull(0)?.pushPcm(samples, rate)
                    } else {
                        val activeSpeakers = CastController.state.value.dualConfig.speakers.take(count)
                        val needsLeft = activeSpeakers.any { it.channel == SpeakerChannel.LEFT }
                        val needsRight = activeSpeakers.any { it.channel == SpeakerChannel.RIGHT }
                        val len = samples.size
                        if ((needsLeft || needsRight) && splitLeftBuf.size != len) {
                            splitLeftBuf = ShortArray(len)
                            splitRightBuf = ShortArray(len)
                        }
                        if (needsLeft || needsRight) {
                            var i = 0
                            while (i < len - 1) {
                                val l = samples[i]
                                val r = samples[i + 1]
                                if (needsLeft) {
                                    splitLeftBuf[i] = l
                                    splitLeftBuf[i + 1] = l
                                }
                                if (needsRight) {
                                    splitRightBuf[i] = r
                                    splitRightBuf[i + 1] = r
                                }
                                i += 2
                            }
                        }
                        for (idx in 0 until minOf(count, activeSenders.size)) {
                            val snd = activeSenders.getOrNull(idx) ?: break
                            val ch = activeSpeakers[idx].channel
                            when (ch) {
                                SpeakerChannel.STEREO -> snd.pushPcm(samples, rate)
                                SpeakerChannel.LEFT -> snd.pushPcm(splitLeftBuf, rate)
                                SpeakerChannel.RIGHT -> snd.pushPcm(splitRightBuf, rate)
                            }
                        }
                    }
                }
            },
            { msg -> CastController.addLog(msg) },
            { msg -> CastController.addLog(msg) }
        )
        capture!!.onRate = { rate ->
            for (snd in activeSenders) {
                snd.onCaptureRate(rate)
            }
        }

        if (!capture!!.start()) {
            CastController.addLog("无法捕获系统音频（请检查是否允许投射屏幕/音频）")
            CastController.resetConnection("无法捕获系统音频")
            cleanup()
            stopSelf()
            return
        }

        acquireNetworkLocks()
        for (snd in activeSenders) {
            snd.start()
        }
    }

    /** 连续 10 秒采集到的都是零才算没有声音，避免歌曲间隙误报。 */
    private fun trackSilence(samples: ShortArray, connected: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (!connected || testToneOn || samples.any { it != 0.toShort() }) lastSoundAt = now
        val silent = now - lastSoundAt > 10_000L
        if (silent != CastController.state.value.silent) CastController.setSilent(silent)
    }

    private var lastCommand: MediaRemote.Command? = null
    private var lastCommandAt = 0L

    /** 在主线程调用。音箱有时会把一次点按连发两遍，重复的忽略。 */
    private fun controlPlayer(command: MediaRemote.Command) {
        val now = SystemClock.elapsedRealtime()
        if (stopping || (command == lastCommand && now - lastCommandAt < 400)) return
        lastCommand = command
        lastCommandAt = now
        val key = when (command) {
            MediaRemote.Command.PLAY -> KeyEvent.KEYCODE_MEDIA_PLAY
            MediaRemote.Command.PAUSE -> KeyEvent.KEYCODE_MEDIA_PAUSE
            MediaRemote.Command.TOGGLE -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            MediaRemote.Command.NEXT -> KeyEvent.KEYCODE_MEDIA_NEXT
            MediaRemote.Command.PREVIOUS -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
        }
        (remoteVolume ?: RemoteVolume(this)).sendKey(key)
    }

    private fun createSender(device: AirplayDevice, index: Int, gen: Int): RaopSender {
        return RaopSender(
            device,
            KeystoreCredentialStore(this),
            object : RaopSender.Listener {
                private val volumeToken = Any()

                override fun requestPin(error: String?, password: Boolean): String? {
                    CastController.setStatus("等待输入 [${device.name}] 的${if (password) "密码" else " PIN"}...")
                    return CastController.requestPin(device.name, error, password)
                }

                override fun onState(state: RaopSender.State) {
                    if (gen != sessionGeneration) return
                    when (state) {
                        RaopSender.State.PAIRING -> CastController.setStatus("正在配对 [${device.name}]...")
                        RaopSender.State.HANDSHAKE -> CastController.setStatus("正在建立会话 [${device.name}]...")
                        else -> Unit
                    }
                }

                override fun onLog(message: String) = CastController.addLog("[${device.name}] $message")

                override fun onCommand(command: MediaRemote.Command) {
                    uiHandler.post { if (gen == sessionGeneration) controlPlayer(command) }
                }

                override fun onVolume(level: Float) {
                    uiHandler.post {
                        if (gen != sessionGeneration || stopping) return@post
                        CastController.adoptSpeakerVolume(index, level)
                        // 拖动时会连续报告，停下来再保存
                        uiHandler.removeCallbacksAndMessages(volumeToken)
                        uiHandler.postDelayed({
                            onLog("音箱上的音量改为 ${level.roundToInt()}%")
                            CastController.saveSpeakerVolumes()
                        }, volumeToken, 500)
                    }
                }

                override fun onStarted() {
                    if (gen != sessionGeneration) return
                    links.started(index, SystemClock.elapsedRealtime())
                    publishLinks()
                    val masterVol = CastController.state.value.volume
                    val config = CastController.state.value.dualConfig
                    val thisVol = config.calculateVolume(index, masterVol)
                    if (index < activeSenders.size) {
                        activeSenders[index].setVolume(thisVol.toDouble())
                    }
                }

                override fun onStopped(reason: String?) {
                    if (gen != sessionGeneration) return
                    CastController.addLog("[${device.name}] 已停止: $reason")
                    if (reason?.contains("被设备的访问控制拒绝") == true) {
                        CastController.triggerAccessDeniedAlert()
                    }
                    val next = links.stopped(index, reason?.contains("连接被关闭") == true, SystemClock.elapsedRealtime())
                    if (next == SpeakerLinks.Next.End) {
                        val dur = streamingSeconds
                        streamingSeconds = 0L
                        CastController.recordSessionFinished(dur)
                        CastController.resetConnection(reason)
                        cleanup()
                        stopSelf()
                        return
                    }
                    publishLinks()
                    if (next is SpeakerLinks.Next.Retry) {
                        CastController.addLog("[${device.name}] 其他音箱继续播放，${next.delayMs / 1000} 秒后自动重连")
                        uiHandler.postDelayed({ reconnectSpeaker(index, gen, manual = false) }, next.delayMs)
                    } else if (next is SpeakerLinks.Next.WaitIdle) {
                        CastController.addLog("[${device.name}] 其他音箱继续播放，等它空闲后自动重连")
                        waitIdle(device, index, gen, next.ticket)
                    } else {
                        CastController.addLog("[${device.name}] 其他音箱继续播放，可在投送页重新连接")
                    }
                }
            }
        ).apply {
            latencyMode = CastController.state.value.latencyMode
            customLatencyMs = CastController.state.value.customLatencyMs
            robustMode = CastController.state.value.robustMode
            alacOn = CastController.state.value.alacOn
            initialVolumePct = CastController.state.value.let { it.dualConfig.calculateVolume(index, it.volume) }.toDouble()
            openRelay = { group -> startRelay(device, index, gen, group) }
            useRelay(AppSettings.state.value.homePodVolume)
        }
    }

    /** 把各台音箱的连接情况反映到界面和通知上。 */
    private fun publishLinks() {
        CastController.setLostSpeakers(links.lost())
        if (!links.isLive()) return
        CastController.setStreamingMulti(activeSenders)
        CastController.setConnected(true)
        if (hasCapturedPcm) hasPushedFirstFrame = true
        uiHandler.post { updateLiveNotification() }
    }

    /** 只重连断开的那一台，其他音箱不受影响。 */
    private fun reconnectSpeaker(index: Int, gen: Int, manual: Boolean) {
        if (stopping || gen != sessionGeneration) return
        val device = savedTargetDevices.getOrNull(index) ?: return
        if (index >= activeSenders.size || !links.reconnect(index, manual)) return
        CastController.addLog("[${device.name}] 正在重新连接")
        val snd = createSender(device, index, gen)
        snd.songInfo = AppSettings.state.value.songInfo
        activeSenders[index] = snd
        publishLinks()
        snd.start()
    }

    /** 音箱被别的功能占用时定期查看，空闲后重连。 */
    private fun waitIdle(device: AirplayDevice, index: Int, gen: Int, ticket: Int) {
        val current = links
        thread(name = "wait-idle", isDaemon = true) {
            val watch = IdleWatch(SystemClock.elapsedRealtime())
            var verdict = IdleWatch.Verdict.WAIT
            SystemClock.sleep(IdleWatch.FIRST_READ_MS)
            while (!stopping && gen == sessionGeneration && current.isWaiting(index, ticket)) {
                verdict = watch.update(SpeakerStatus.isBusy(device.host, device.port), SystemClock.elapsedRealtime())
                if (verdict != IdleWatch.Verdict.WAIT) break
                SystemClock.sleep(IdleWatch.READ_EVERY_MS)
            }
            if (verdict == IdleWatch.Verdict.WAIT) return@thread
            uiHandler.post {
                if (stopping || gen != sessionGeneration || !current.isWaiting(index, ticket)) return@post
                if (verdict == IdleWatch.Verdict.RECONNECT) {
                    reconnectSpeaker(index, gen, manual = false)
                } else {
                    current.stopWaiting(index, ticket)
                    CastController.addLog("[${device.name}] 不再自动重连，可在投送页重新连接")
                    publishLinks()
                }
            }
        }
    }

    private fun startRelay(device: AirplayDevice, index: Int, gen: Int, group: String): ControlRelay {
        val log = { message: String -> CastController.addLog("[${device.name}] $message") }
        return ControlRelay(
            host = device.host,
            port = device.port,
            groupId = group,
            volume = { CastController.state.value.let { it.dualConfig.calculateVolume(index, it.volume) } / 100f },
            onVolume = { level ->
                uiHandler.post {
                    if (gen == sessionGeneration && !stopping) {
                        CastController.adoptSpeakerVolume(index, level)
                        CastController.saveSpeakerVolumes()
                    }
                }
            },
            advertise = ControlRelay.nsd(this, log),
            log = log
        ).also { it.start() }
    }

    private fun retarget() {
        if (stopping || activeSenders.isEmpty()) return
        val targets = CastController.state.value.dualConfig.activeSpeakers.map {
            AirplayDevice(name = it.name, host = it.host, port = it.port, type = "_airplay._tcp.local")
        }
        if (targets.isEmpty()) return
        savedTargetDevices = targets
        CastController.setConnecting(targets)
        reconnectSenders("切换音箱")
    }

    private fun reconnectSenders(reason: String) {
        if (stopping || savedTargetDevices.isEmpty()) return
        CastController.addLog("正在重连 ($reason)，正在快速重建音频会话...")
        val finishedDuration = streamingSeconds
        streamingSeconds = 0L
        CastController.recordSessionFinished(finishedDuration)
        CastController.setConnected(false)

        val gen = ++sessionGeneration
        val oldSenders = ArrayList(activeSenders)
        activeSenders.clear()
        links = SpeakerLinks(savedTargetDevices.size)
        publishLinks()

        for (snd in oldSenders) {
            try {
                snd.stop()
            } catch (_: Exception) {}
        }

        for (i in savedTargetDevices.indices) {
            val snd = createSender(savedTargetDevices[i], i, gen)
            snd.songInfo = AppSettings.state.value.songInfo
            activeSenders.add(snd)
        }
        CastController.setStreamingMulti(activeSenders)

        for (snd in activeSenders) {
            snd.start()
        }
    }

    private fun stopCasting() {
        if (stopping) return
        stopping = true
        CastController.addLog("正在停止投射...")
        val dur = streamingSeconds
        streamingSeconds = 0L
        CastController.recordSessionFinished(dur)
        stopTestTone()
        cleanup()
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun pauseMediaPlayback() {
        try {
            val am = getSystemService(AUDIO_SERVICE) as AudioManager
            val now = SystemClock.uptimeMillis()
            val down = android.view.KeyEvent(now, now, android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_MEDIA_PAUSE, 0)
            val up = android.view.KeyEvent(now, now, android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_MEDIA_PAUSE, 0)
            am.dispatchMediaKeyEvent(down)
            am.dispatchMediaKeyEvent(up)

            val req = android.media.AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(
                    android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .build()
            am.requestAudioFocus(req)
            uiHandler.postDelayed({
                try {
                    am.abandonAudioFocusRequest(req)
                } catch (_: Exception) {}
            }, 300)
        } catch (_: Exception) {}
    }

    private fun cleanup() {
        serviceScope?.cancel()
        serviceScope = null
        // 先让出会话，暂停键才能发到音乐应用
        releaseRemoteVolume()
        pauseMediaPlayback()
        val dur = streamingSeconds
        streamingSeconds = 0L
        if (dur > 0L) {
            CastController.recordSessionFinished(dur)
        }
        links = SpeakerLinks(0)
        hasCapturedPcm = false
        hasPushedFirstFrame = false
        phoneMute.stop()
        stopTestTone()
        for (snd in activeSenders) {
            snd.stop()
        }
        activeSenders.clear()
        CastController.resetConnection(null)
        capture?.stop()
        releaseNetworkLocks()
        capture = null
        val ending = projection
        projection = null
        try {
            ending?.stop()
        } catch (_: Exception) {
        }
    }

    private fun acquireNetworkLocks() {
        try {
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "HomePodPlus:cast").apply {
                setReferenceCounted(false)
                acquire(6L * 60 * 60 * 1000)
            }
        } catch (_: Exception) {
        }
        try {
            val wm = applicationContext.getSystemService(WIFI_SERVICE) as WifiManager
            try {
                wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "HomePodPlus:cast").apply {
                    setReferenceCounted(false)
                    acquire()
                }
            } catch (_: Exception) {
                // 部分机型不支持低延迟锁，退回高性能锁
                wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "HomePodPlus:cast").apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun releaseNetworkLocks() {
        try {
            wakeLock?.release()
        } catch (_: Exception) {
        }
        wakeLock = null
        try {
            wifiLock?.release()
        } catch (_: Exception) {
        }
        wifiLock = null
    }

    private fun buildConnectingNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val openPi = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = Intent(this, CastService::class.java).setAction(ACTION_STOP)
        val stopPi = PendingIntent.getService(
            this, 1, stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_boat)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.notif_connecting))
            .setContentIntent(openPi)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(0, getString(R.string.cancel), stopPi)
            .build()
    }

    private fun isReadyForLiveNotification(): Boolean {
        if (stopping) return false
        val st = CastController.state.value
        if (!st.streaming) return false
        return links.isLive() && hasPushedFirstFrame
    }

    private fun buildLiveNotification(volume: Int, config: DualConfig): Notification {
        val pct = volume.coerceIn(0, 100)

        val openIntent = Intent(this, MainActivity::class.java)
        val openPi = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        // 若用户在设置中关闭了常驻通知，使用极其精炼的静默后台前台通知（满足系统对投屏服务的要求）
        if (!config.showPersistentNotification) {
            val stopIntent = Intent(this, CastService::class.java).setAction(ACTION_STOP)
            val stopPi = PendingIntent.getService(
                this, 1, stopIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            return NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_boat)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(getString(R.string.notif_background))
                .setContentIntent(openPi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .addAction(0, getString(R.string.stop), stopPi)
                .build()
        }

        val stopIntent = Intent(this, CastService::class.java).setAction(ACTION_STOP)
        val stopPi = PendingIntent.getService(
            this, 1, stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val downIntent = Intent(this, CastService::class.java).setAction(ACTION_VOL_DOWN)
        val downPi = PendingIntent.getService(
            this, 2, downIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val upIntent = Intent(this, CastService::class.java).setAction(ACTION_VOL_UP)
        val upPi = PendingIntent.getService(
            this, 3, upIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        // 遵循 Android 官方「实时更新通知 (Live Update / Promoted Ongoing)」规范：
        // 1. 不使用任何 RemoteViews 自定义布局，交由系统原生高保真渲染（消除文字发暗、按键重复与排版拥挤问题）
        // 2. 仅保留最核心的「当前音量」与「三个按键」，去除一切冗余说明文字
        // 3. 接入 setShortCriticalText 与 Promoted Ongoing 标志，在顶部状态栏以独立实时动态胶囊标签呈现
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_boat)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.notif_volume_level, pct))
            .setProgress(100, pct, false)
            .setContentIntent(openPi)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .addAction(0, "- 10%", downPi)
            .addAction(0, "+ 10%", upPi)
            .addAction(0, getString(R.string.stop), stopPi)

        // 状态栏条状标签 (Status Chip) 与升级实时动态标记
        builder.extras.putBoolean("android.requestPromotedOngoing", true)
        builder.extras.putCharSequence("android.shortCriticalText", "$pct%")

        val notif = builder.build()
        try {
            notif.flags = notif.flags or Notification.FLAG_PROMOTED_ONGOING
        } catch (_: Exception) {}
        return notif
    }

    private fun updateLiveNotification() {
        if (stopping) return
        try {
            val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            val notif = if (isReadyForLiveNotification()) {
                buildLiveNotification(
                    CastController.state.value.volume.roundToInt(),
                    CastController.state.value.dualConfig
                )
            } else {
                buildConnectingNotification()
            }
            nm.notify(NOTIF_ID, notif)
        } catch (_: Exception) {}
    }

    private fun startForegroundCompat() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.channel_name),
            NotificationManager.IMPORTANCE_LOW
        )
        nm.createNotificationChannel(channel)
        val notif = buildConnectingNotification()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun toggleTestTone() {
        if (activeSenders.isEmpty()) {
            CastController.addLog("当前没有正在投射的会话")
            return
        }
        if (testToneOn) {
            stopTestTone()
            CastController.setTestTone(false)
        } else {
            testToneOn = true
            CastController.setTestTone(true)
            testToneThread = Thread({ testToneLoop() }, "test-tone").also { it.start() }
        }
    }

    private fun stopTestTone() {
        testToneOn = false
        testToneThread?.interrupt()
        testToneThread = null
    }

    private fun testToneLoop() {
        val rate = 44100
        val freq = 440.0
        val buf = ShortArray(2048)
        val sleepMs = (buf.size / 2) * 1000L / rate
        var phase = 0.0
        while (testToneOn) {
            var i = 0
            while (i < buf.size) {
                val v = (Math.sin(phase) * 8000.0).toInt().toShort()
                buf[i] = v
                buf[i + 1] = v
                phase += 2.0 * Math.PI * freq / rate
                if (phase > 2.0 * Math.PI) phase -= 2.0 * Math.PI
                i += 2
            }
            for (snd in activeSenders) {
                snd.pushPcm(buf, rate)
            }
            try {
                Thread.sleep(sleepMs)
            } catch (e: InterruptedException) {
                break
            }
        }
    }
}
