package com.homepodplus.app

import android.content.Context

/**
 * 日志跟随应用语言。
 *
 * 日志在内部始终是中文，因为出错提示要靠这些文字判断原因；只在显示、复制、导出时换成英文。
 * 新增日志时要在 [TABLE] 里补上英文，LogTextTest 会检查有没有遗漏。
 */
object LogText {
    fun localized(context: Context, line: String): String =
        if (context.resources.getBoolean(R.bool.log_in_chinese)) line else english(line)

    fun localizedFileLine(context: Context, line: String): String =
        if (context.resources.getBoolean(R.bool.log_in_chinese)) line else englishFileLine(line)

    /** 没有对应译文时原样返回。括号里的变量部分会继续翻译，因为常常嵌着另一条错误信息。 */
    fun english(text: String): String {
        if (!hasChinese(text)) return text
        for (rule in RULES) {
            // 先用最长的固定文字筛一遍，避免每行都跑上百个正则
            if (rule.key !in text) continue
            val m = rule.pattern.matchEntire(text) ?: continue
            return buildString {
                rule.english.forEachIndexed { i, part ->
                    if (i > 0) append(english(m.groupValues[i]))
                    append(part)
                }
            }
        }
        return text
    }

    /** 详细日志文件里的一行：可能带时间和线程前缀，或是「中文 (English) : 值」这样的双语标题。 */
    fun englishFileLine(line: String): String {
        if (!hasChinese(line)) return line
        PREFIXED.matchEntire(line)?.let { return it.groupValues[1] + english(it.groupValues[2]) }
        BILINGUAL.matchEntire(line)?.let { m ->
            val (indent, label, rest) = m.destructured
            val value = VALUE.matchEntire(rest)
            return indent + label + if (value == null) rest else value.groupValues[1] + english(value.groupValues[2])
        }
        return english(line)
    }

    internal fun hasChinese(text: String) = text.any { it in '\u4e00'..'\u9fff' }

    private class Rule(val key: String, val pattern: Regex, val english: List<String>, val weight: Int)

    private val PREFIXED = Regex("""((?:\[[^\]]*] ){3}|\d\d-\d\d \S+ \w/[^(]*\(\s*\d+\): )(.*)""", RegexOption.DOT_MATCHES_ALL)
    private val BILINGUAL = Regex("""([\s-]*)[A-Za-z\s]*[\u4e00-\u9fff][^()]*\(([^()]+)\)(.*)""")
    private val VALUE = Regex("""(\s*: )(.*)""")

    private val RULES: List<Rule> by lazy {
        TABLE.trim().lines().map { line ->
            val (zh, en) = line.trim().split(" => ")
            val literals = zh.split("{}")
            Rule(
                literals.maxBy { it.length },
                Regex(literals.joinToString("(.*?)") { Regex.escape(it) }, RegexOption.DOT_MATCHES_ALL),
                en.split("{}"),
                literals.sumOf { it.length }
            )
        }.sortedByDescending { it.weight } // 先试文字最多、最具体的
    }

    private const val TABLE = """
        [{}] {} => [{}] {}
        设备 {} => Speaker {}
        {} 分钟 => {} min
        {} ({} 分钟) => {} ({} min)
        {} 秒 => {} s
        {} 台 => {}
        {}分{}秒 => {} min {} s
        {}秒 => {} s
        未连接 => Not connected
        正在连接... => Connecting...
        正在投送 => Casting
        未投送 => Not casting
        自动 => auto
        手动 => manual
        关 => off
        风暴暂停 => paused (heavy loss)
        正在扫描局域网 AirPlay 设备... => Scanning for AirPlay devices on the local network...
        发现设备: {} ({}) => Found: {} ({})
        已手动添加 {} ({}) => Added manually: {} ({})
        已删除 {} ({}) => Removed: {} ({})
        延迟模式: {} => Latency mode: {}
        设置极速直通延迟: {}ms => Custom latency set to {} ms
        已开启网络稳健模式（冗余发包） => Robust network mode on (redundant packets)
        已关闭网络稳健模式 => Robust network mode off
        已开启压缩 ALAC（减小音频包） => ALAC compression on (smaller packets)
        已关闭压缩 ALAC（使用未压缩帧） => ALAC compression off (uncompressed frames)
        已断开: {} => Disconnected: {}
        已断开 => Disconnected
        等待输入密码超时 => Timed out waiting for the password
        等待输入 PIN 超时 => Timed out waiting for the PIN
        已更新配置 ({}台设备): {} => Settings updated ({} speaker(s)): {}
        无法创建屏幕捕获会话 => Could not create the screen capture session
        屏幕捕获授权被系统撤销 => The system revoked screen capture permission
        共享被系统结束 => The system ended sharing
        已持续播放 {} 分钟，达到定时重连阈值 => Played for {} min, scheduled reconnect is due
        无法捕获系统音频（请检查是否允许投射屏幕/音频） => Could not capture system audio (check that screen/audio casting is allowed)
        无法捕获系统音频 => Could not capture system audio
        等待输入 [{}] 的{}... => Waiting for [{}]: {}...
        密码 => password
        正在配对 [{}]... => Pairing with [{}]...
        正在建立会话 [{}]... => Opening a session with [{}]...
        已停止: {} => Stopped: {}
        切换音箱 => switching speakers
        正在重连 ({})，正在快速重建音频会话... => Reconnecting ({}), rebuilding the audio session...
        正在停止投射... => Stopping...
        当前没有正在投射的会话 => Nothing is being cast
        未获得屏幕/音频捕获授权 => Screen/audio capture was not allowed
        未获得共享授权 => Sharing was not allowed
        没有附近设备权限 => Nearby devices permission is missing
        已达到最长记录上限（10分钟），自动结束并保存 => reached the 10 minute limit, saved automatically
        已开启详细日志记录（最长 10 分钟，支持随时手动结束） => Detailed logging started (up to 10 min, stop any time)
        手动结束 => stopped by user
        详细日志已结束: {} (已更新最近 3 次存档) => Detailed logging ended: {} (last 3 recordings kept)
        [当前投送与系统配置] => [Casting and system settings]
        [配置的音箱列表] => [Speakers]
        [网络接口及局域网状态] => [Network interfaces]
        {} [声道: {}] [偏移: {}%] => {} [channel: {}] [offset: {}%]
        {}接口 {} (mtu={}): {} => {}Interface {} (mtu={}): {}
        {}无法读取网络接口: {} => {}Could not read network interfaces: {}
        会话清单: => Recordings:
        {}文件: {} => {}File: {}
        {}时间: {} => {}Time: {}
        {}时长: {} => {}Length: {}
        {}大小: {} => {}Size: {}
        说明：该 ZIP 文件包含近 3 次记录的详细音频推流、时钟同源对齐、系统 Logcat 及错误诊断信息， => This ZIP holds the last 3 recordings: audio streaming, clock sync, system logcat and error details.
        可直接发送给开发者或 AI 助手进行精准故障排查与原因分析。 => Send it to the developer or an AI assistant to help find the cause of a problem.
        (Logcat 缓冲区为空或无新条目) => (Logcat is empty)
        无法抓取 Logcat: {} => Could not read logcat: {}
        {} 返回 HTTP {} => {} returned HTTP {}
        {} 返回 HTTP {} {} => {} returned HTTP {} {}
        SRP 参数校验失败 => SRP parameter check failed
        服务端 SRP 证明校验失败 => Server SRP proof check failed
        服务端证明 => server proof
        设备长期公钥长度无效 => Invalid device public key length
        设备长期公钥 => device public key
        设备标识 => device identifier
        设备签名 => device signature
        加密数据 => encrypted data
        X25519 密钥交换失败 => X25519 key exchange failed
        没有此设备的配对凭据 => No saved pairing for this device
        设备签名与已保存的凭据不符 => Device signature does not match the saved pairing
        认证失败 => authentication failed
        尝试过于频繁，请稍后再试 => too many attempts, try again later
        尝试次数过多，请重启设备后再试 => too many attempts, restart the device and try again
        设备当前不接受配对 => the device is not accepting pairing now
        设备正忙 => the device is busy
        未知错误 => unknown error
        {} 被拒绝：{} (error={}) => {} rejected: {} (error={})
        配对数据解密失败 ({}) => Could not decrypt pairing data ({})
        配对响应缺少服务端证明 M2 => Pairing response has no server proof M2
        配对响应缺少 {} => Pairing response has no {}
        配对响应缺少{} => Pairing response has no {}
        Nsd 发现已启动: {} => Nsd discovery started: {}
        Nsd 发现启动失败: {} (code={}) => Nsd discovery failed to start: {} (code={})
        NsdManager 不可用: {} => NsdManager unavailable: {}
        Nsd 解析失败 {}: code={} => Nsd could not resolve {}: code={}
        Nsd 解析异常: {} => Nsd resolve error: {}
        mDNS 套接字创建失败: {} => Could not create the mDNS socket: {}
        mDNS: 5353 端口被占用，使用单播回退模式 => mDNS: port 5353 is in use, falling back to unicast
        mDNS: 组播模式 => mDNS: multicast mode
        MR 歌曲 => MR song
        MR 设备 => MR device
        MR 控制 => MR controls
        MR 状态 => MR state
        MR 应用 => MR app
        文字 => text
        封面 {}KB => artwork {} KB
        进度 => progress
        AirPlay 2 会话建立失败: {} => AirPlay 2 session failed: {}
        回退到 AirPlay 1 模式... => Falling back to AirPlay 1...
        歌曲信息[{}] 音箱回应 {} => Song info [{}]: speaker replied {}
        歌曲信息发送失败: {} => Could not send song info: {}
        会话失败: {} => Session failed: {}
        {}，改用一次性 PIN 配对 => {}; switching to one-time PIN pairing
        {}，改用密码连接 => {}; switching to password
        配对完成，开始 AirPlay 2 会话 => Paired, starting the AirPlay 2 session
        密码保存失败，下次需重新输入: {} => Could not save the password, it will be asked again next time: {}
        密码未被接受: {} => Password not accepted: {}
        密码不正确 => Wrong password
        密码多次未被接受，请稍后重试 => Password rejected several times, try again later
        请输入「家庭」中设置的密码 => Enter the password set in the Home app
        已取消密码输入 => Password entry cancelled
        AirPlay 1 模式: {} => AirPlay 1 mode: {}
        AP1 SETUP 尝试[{}] => AP1 SETUP trying [{}]
        AP1 SETUP 未返回 server_port => AP1 SETUP returned no server_port
        AP1 SETUP [{}] 无响应，重新连接后重试下一种变体 => AP1 SETUP [{}]: no response, reconnecting to try the next variant
        AP1 SETUP [{}] 失败: {} => AP1 SETUP [{}] failed: {}
        AP1 SETUP 无响应（已尝试 4 种变体） => AP1 SETUP: no response (4 variants tried)
        连接 {} ({}) ... => Connecting to {} ({}) ...
        TCP 已连接 => TCP connected
        本机地址: socket={}, 选定={} => Local address: socket={}, chosen={}
        设备要求密码 => The device requires a password
        设备要求密码 (HTTP 401) => The device requires a password (HTTP 401)
        设备不接受瞬时配对 (HTTP 470) => The device does not accept transient pairing (HTTP 470)
        配对被设备拒绝 (error={}) => The device rejected pairing (error={})
        设备不接受默认 PIN (error=2) => The device does not accept the default PIN (error=2)
        配对 PIN 未被接受 (error={}) => Pairing PIN not accepted (error={})
        瞬时配对成功 (M4) => Transient pairing succeeded (M4)
        已使用保存的配对凭据连接 => Connected with the saved pairing
        已保存的凭据不可用: {} => The saved pairing cannot be used: {}
        密码配对成功 => Password pairing succeeded
        PIN 配对成功 => PIN pairing succeeded
        配对凭据保存失败，下次需重新输入: {} => Could not save the pairing, it will be asked again next time: {}
        配对凭据校验成功 => Pairing verified
        请输入设备屏幕上显示的 PIN => Enter the PIN shown on the device
        已取消 PIN 配对 => PIN pairing cancelled
        PIN 未被接受: {} => PIN not accepted: {}
        PIN 不正确，请输入屏幕上最新显示的 PIN => Wrong PIN, enter the one shown on the screen now
        PIN 多次未被接受，请稍后重试 => PIN rejected several times, try again later
        会话已停止 => Session stopped
        完整字段 {} => all fields {}
        最小字段 {} => minimal fields {}
        SETUP session 尝试[{}] {} => SETUP session trying [{}] {}
        不支持设备要求的密码认证方式 => The device uses an unsupported password method
        SETUP [{}] 无响应，连接已错位，回退 AirPlay 1 => SETUP [{}]: no response, connection out of step, falling back to AirPlay 1
        SETUP session 无响应 => SETUP session: no response
        SETUP [{}] 失败: {} => SETUP [{}] failed: {}
        SETUP session 无响应（已尝试 {} 种变体） => SETUP session: no response ({} variants tried)
        警告: 设备未提供 eventPort，继续（部分设备会拒绝） => Warning: the device gave no eventPort, continuing (some devices will refuse)
        事件通道已打开 -> {} => Event channel open -> {}
        RECORD 返回 {}（继续） => RECORD returned {} (continuing)
        SETUP stream 未返回 dataPort => SETUP stream returned no dataPort
        正在推流: 44.1kHz 16bit 立体声 -> {}（预缓冲 {}s） => Streaming: 44.1kHz 16bit stereo -> {} (buffer {}s)
        ALAC 压缩编码已启用（逐包自校验，失败自动回退未压缩） => ALAC compression enabled (every packet is checked, falls back to uncompressed)
        音量设置失败: {} => Could not set the volume: {}
        SETUP 请求前 180 字节: {} => First 180 bytes of the SETUP request: {}
        丢弃过期响应 cseq={} (期望 {}) => Dropped an outdated response cseq={} (expected {})
        readControlResponse 返回 code={} => readControlResponse returned code={}
        readControlResponse: 缓冲={} => readControlResponse: buffer={}
        等待响应超时，已收到 {} 个加密字节 => Timed out waiting for a response, {} encrypted bytes received
        超时诊断: 明文={} 字节, headEnd={} => Timeout details: plaintext={} bytes, headEnd={}
        超时诊断(可打印前300): {} => Timeout details (first 300 printable): {}
        超时诊断(响应头): {} => Timeout details (headers): {}
        控制通道缓冲过大 => Control channel buffer too large
        控制连接被关闭 => Control connection closed
        控制响应过大 => Control response too large
        控制响应头不完整 => Incomplete control response headers
        收到加密帧: 明文长度={} => Encrypted frame received: plaintext length={}
        控制通道解密失败 => Could not decrypt the control channel
        解密帧成功: {} 字节 => Frame decrypted: {} bytes
        连接被关闭 => Connection closed
        parseControlResponse: 找到响应头, 缓冲={} => parseControlResponse: headers found, buffer={}
        解析: 响应头完整但 body 不完整 (需要 {}, 已有 {}) => Parsing: headers complete but body incomplete (need {}, have {})
        parseControlResponse: 消费响应 code={} body={} 剩余={} => parseControlResponse: consumed code={} body={} left={}
        （设备要求 PIN 配对） => (the device requires PIN pairing)
        （被设备的访问控制拒绝） => (refused by the device's access control)
        被设备的访问控制拒绝 => refused by the device's access control
        事件帧长度异常 len={}，重置事件通道 => Bad event frame length len={}, resetting the event channel
        事件帧解密失败 len={} ctr={} {} => Could not decrypt event frame len={} ctr={} {}
        事件密钥方向相反，已交换 => Event keys were reversed, swapped
        事件计数器实际从 -1 开始 => Event counter actually starts at -1
        事件计数器实际从 +1 开始 => Event counter actually starts at +1
        事件帧无法解密，跳过该帧 => Event frame cannot be decrypted, skipped
        事件通道明文缓冲过大，断开 => Event channel buffer too large, closing
        事件帧解密成功 len={} => Event frame decrypted len={}
        音箱操作: {} => Speaker control: {}
        音箱上的音量改为 {}% => Volume changed on the speaker to {}%
        HomePod 遥控中转已启动，端口 {} => HomePod remote relay started on port {}
        HomePod 遥控中转不可用: {} => HomePod remote relay unavailable: {}
        HomePod 没有加入本次投送的遥控组 (gid={}) => The HomePod did not join this cast's remote group (gid={})
        HomePod 拒绝了遥控配对 (HTTP {}) => The HomePod refused remote pairing (HTTP {})
        HomePod 没有返回设备信息 (HTTP {}) => The HomePod returned no device info (HTTP {})
        遥控请求: {} => Remote request: {}
        遥控连接断开: {} => Remote connection closed: {}
        遥控通道没有接通: {} => Remote channel did not connect: {}
        遥控通道断开: {} => Remote channel closed: {}
        遥控设备已连接: {} => Remote device connected: {}
        遥控中转已在局域网公布: {} => Remote relay published on the network: {}
        遥控中转公布失败: {} => Could not publish the remote relay: {}
        其他音箱继续播放，{} 秒后自动重连 => The other speakers keep playing, reconnecting in {} s
        其他音箱继续播放，等它空闲后自动重连 => The other speakers keep playing, reconnecting when this one is free
        不再自动重连，可在投送页重新连接 => No longer reconnecting automatically, reconnect from the Cast page
        其他音箱继续播放，可在投送页重新连接 => The other speakers keep playing, reconnect from the Cast page
        正在重新连接 => Reconnecting
        音箱发来其他事件: {} => Other event from the speaker: {}
        事件通道断开: {} => Event channel closed: {}
        发送时钟已锁定: 捕获={} Hz 主时钟={} Hz => Send clock locked: capture={} Hz master={} Hz
        发送时钟参考: 标称 44100 Hz（捕获/主时钟均未锁定） => Send clock: nominal 44100 Hz (capture and master clocks not locked)
        音频发送失败: {} => Could not send audio: {}
        手机卡顿，已快速补发积压的音频 {} 次 => The phone stalled, queued audio was sent faster to catch up ({} times)
        丢包率过高，临时关闭冗余以降低链路负载 => Packet loss too high, redundancy paused to reduce load
        丢包率回落，恢复冗余 => Packet loss is down, redundancy resumed
        网络丢包较多，已自动启用延时冗余（延迟 {}ms） => Packets are being lost, delayed redundancy turned on automatically ({} ms)
        网络恢复，已自动关闭延时冗余 => Network recovered, delayed redundancy turned off automatically
        {} 次, 已重发={}, 已失效={}, 丢包帧={} => {} requests, resent={}, expired={}, lost frames={}
        {}, 截流={} => {}, throttled={}
        音频节奏: 缓冲={} 周期={}ms 欠载={} 补静音={} 重排={} 缺口>20ms={} 最大间隔={}ms 溢出={} 发送丢弃={} ALAC均值={}B 回退={} 捕获={}Hz 主时钟={}Hz 冗余={} => Audio pacing: buffer={} period={}ms underruns={} silence={} reordered={} gaps>20ms={} longest={}ms overflow={} dropped={} ALAC average={}B fallback={} capture={}Hz master={}Hz redundancy={}
        {} 丢包[{} 次, 已重发={}, 已失效={}, 丢包帧={}]{} => {} loss[{} requests, resent={}, expired={}, lost frames={}]{}
        {} 丢包[{}]{} => {} loss[{}]{}
        {} 冗余发送={} => {} redundant sent={}
        {} 冗余丢弃={} => {} redundant dropped={}
        收到 0x55 丢包重发请求: {} => 0x55 resend request: {}
        0xD4 NTP同步包: {} => 0xD4 NTP sync packet: {}
        音频捕获已启动: {}Hz, 最小缓冲={}, 实际缓冲={} => Audio capture started: {}Hz, minimum buffer={}, actual buffer={}
        音频捕获初始化失败 ({} Hz): {} => Could not start audio capture ({} Hz): {}
        音频捕获状态: 采样率={}Hz 实测速率={}Hz 最大单包等待={}ms >50ms延迟次数={} => Audio capture: sample rate={}Hz measured={}Hz longest wait={}ms waits>50ms={}
        捕获节奏: 平均每包={}ms 最大单包等待={}ms >50ms次数={} => Capture pacing: average={}ms longest wait={}ms waits>50ms={}
        主时钟不可用: {} => Master clock unavailable: {}
        主时钟创建失败: {} => Could not create the master clock: {}
        主时钟启动失败: {} => Could not start the master clock: {}
        主时钟写入失败: {} => Master clock write failed: {}
        检查更新失败: {} => Update check failed: {}
        下载更新失败: {} => Update download failed: {}
        存储不可用 => Storage unavailable
        文件不完整 ({}) => Incomplete file ({})
        SHA-256 不一致 => SHA-256 mismatch
        下载任务已被移除 => The download was removed
        系统下载失败 ({}) => System download failed ({})
        无法解析安装包 => Could not read the package
        包名不一致: {} => Package name mismatch: {}
        版本不高于当前版本 => Not newer than the installed version
        签名不一致 => Signature mismatch
    """
}
