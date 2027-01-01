package com.homepodplus.app.airplay

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import com.homepodplus.app.airplay.AirplayCrypto.hkdfSha512
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.Collections
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * 投送到 HomePod 期间的遥控中转（实验功能）。
 *
 * 别的设备投送时，iPhone 只有在网络里找到这一组的控制者，才允许调 HomePod 的音量。
 * 这里在局域网里登记一个控制者，接受 iPhone 的遥控连接，再转给真正的 HomePod。
 * 只传遥控消息，不经过声音。思路来自 music-assistant/server#7445 和 pyatv 的 atvproxy。
 */
class ControlRelay(
    private val host: String,
    private val port: Int,
    private val groupId: String,
    private val volume: () -> Float,
    private val onVolume: (Float) -> Unit,
    private val advertise: (name: String, port: Int, txt: Map<String, String>) -> Closeable,
    private val log: (String) -> Unit
) : Closeable {
    private val random = SecureRandom()
    private val identifier = UUID.randomUUID().toString().uppercase()
    private val seed = ByteArray(32).also(random::nextBytes)
    private val publicKey = AirplayCrypto.ed25519PublicFromSeed(seed)
    private val mac = (listOf(0x02) + List(5) { random.nextInt(256) }).joinToString(":") { "%02X".format(it) }

    /** 关闭时要一起关掉的连接和监听。 */
    private val open = Collections.synchronizedSet(HashSet<Closeable>())
    private val clients = AtomicInteger()
    @Volatile private var closed = false
    private var receiverId = ""
    private var local: InetAddress? = null

    fun start() {
        thread(name = "relay", isDaemon = true) {
            try {
                run()
            } catch (e: PairingRequiredException) {
                close() // 需要 PIN 配对的音箱（如 HomeView）自己就能被 iPhone 调音量
            } catch (e: Exception) {
                if (!closed) log("HomePod 遥控中转不可用: ${e.message ?: e.javaClass.simpleName}")
                close()
            }
        }
    }

    override fun close() {
        closed = true
        val all = synchronized(open) { open.toList().also { open.clear() } }
        for (c in all) runCatching { c.close() }
    }

    private fun <T : Closeable> track(item: T): T {
        open.add(item)
        if (closed) {
            item.close()
            throw IOException("closed")
        }
        return item
    }

    private fun release(item: Closeable) {
        open.remove(item)
        runCatching { item.close() }
    }

    private fun run() {
        val txt = readReceiver() ?: return
        val server = track(ServerSocket(0, 8, local))
        track(advertise(NAME, server.localPort, advertised(txt)))
        log("HomePod 遥控中转已启动，端口 ${server.localPort}")
        while (!closed) {
            val socket = server.accept()
            if (clients.incrementAndGet() > MAX_CLIENTS) {
                clients.decrementAndGet()
                socket.close()
                continue
            }
            thread(name = "relay-client", isDaemon = true) {
                try {
                    Client(socket).serve()
                } catch (e: Exception) {
                    if (!closed) log("遥控连接断开: ${e.message ?: e.javaClass.simpleName}")
                } finally {
                    clients.decrementAndGet()
                }
            }
        }
    }

    /** 等 HomePod 加入本次投送的组，返回它公布的信息；不是 HomePod 时返回 null。 */
    private fun readReceiver(): Map<String, String>? {
        var txt = emptyMap<String, String>()
        for (attempt in 0 until 10) {
            if (closed) return null
            if (attempt > 0) Thread.sleep(1000)
            val upstream = Upstream()
            try {
                val info = upstream.info()
                txt = (info["txtAirPlay"] as? PValue.DataV)?.b?.let(::parseTxt) ?: emptyMap()
                val model = (info["model"] as? PValue.StrV)?.s ?: txt["model"].orEmpty()
                if (!model.startsWith("AudioAccessory")) return null
                local = upstream.link.socket.localAddress
            } finally {
                upstream.close()
            }
            val psi = txt["psi"]
            if (psi != null && txt["gid"].equals(groupId, true)) {
                receiverId = psi
                return txt
            }
        }
        throw IOException("HomePod 没有加入本次投送的遥控组 (gid=${txt["gid"]})")
    }

    private fun advertised(source: Map<String, String>): Map<String, String> = LinkedHashMap(source).apply {
        put("deviceid", mac)
        put("pi", identifier)
        put("psi", identifier)
        put("pk", AirplayCrypto.toHex(publicKey))
        put("gid", groupId)
        put("igl", "1")
        put("gcgl", "1")
        val flags = source["flags"]?.removePrefix("0x")?.toLongOrNull(16) ?: 0L
        put("flags", "0x%x".format(flags or RELAY_FLAG))
        if (containsKey("btaddr")) put("btaddr", mac)
    }

    /** 把 HomePod 的自我介绍换成本机的身份。 */
    private fun rewriteInfo(info: Map<String, PValue>, client: Socket): Map<String, PValue> =
        LinkedHashMap(info).apply {
            put("psi", PValue.StrV(identifier))
            put("pi", PValue.StrV(identifier))
            put("name", PValue.StrV(NAME))
            put("pk", PValue.DataV(publicKey))
            for (key in listOf("deviceID", "macAddress")) if (containsKey(key)) put(key, PValue.StrV(mac))
            val flags = (info["statusFlags"] as? PValue.IntV)?.v ?: 0L
            put("statusFlags", PValue.IntV(flags or RELAY_FLAG))
            if (containsKey("senderAddress")) {
                put("senderAddress", PValue.StrV("${client.inetAddress.hostAddress}:${client.port}"))
            }
            (info["txtAirPlay"] as? PValue.DataV)?.let {
                put("txtAirPlay", PValue.DataV(formatTxt(advertised(parseTxt(it.b)))))
            }
        }

    /** 本机到 HomePod 的遥控连接，每个 iPhone 连接对应一条。 */
    private inner class Upstream : Closeable {
        val link: RtspLink
        val sharedKey: ByteArray
        private var cseq = 0

        init {
            val socket = track(Socket())
            try {
                socket.connect(InetSocketAddress(host, port), 5000)
                socket.soTimeout = 10_000
                link = RtspLink(socket)
                sharedKey = pair()
                link.secure(control(sharedKey, "Write"), control(sharedKey, "Read"))
            } catch (e: Exception) {
                release(socket)
                throw e
            }
        }

        private fun pair(): ByteArray {
            fun post(vararg items: Pair<Int, ByteArray>): Map<Int, ByteArray> {
                val reply = link.request(
                    RtspMessage(
                        "POST /pair-setup HTTP/1.1",
                        listOf(
                            "CSeq" to "${cseq++}", "User-Agent" to "AirPlay/550.10", "Connection" to "keep-alive",
                            "X-Apple-HKP" to "4", "Content-Type" to "application/octet-stream"
                        ),
                        Tlv8.encode(items.toList())
                    )
                )
                val tlv = Tlv8.decode(reply.body)
                if (status(reply) == 470) throw PairingRequiredException("HTTP 470")
                if (status(reply) != 200 || Tlv8.ERROR in tlv) throw IOException("HomePod 拒绝了遥控配对 (HTTP ${status(reply)})")
                return tlv
            }

            val m2 = post(
                Tlv8.METHOD to byteArrayOf(0), Tlv8.STATE to byteArrayOf(1), Tlv8.FLAGS to byteArrayOf(0x10)
            )
            val srp = AirplayCrypto.SrpClient()
            srp.start(HapServer.TRANSIENT_PIN)
            val salt = m2[Tlv8.SALT] ?: ByteArray(0)
            if (!srp.process(salt, m2[Tlv8.PUBLIC_KEY] ?: ByteArray(0))) throw IOException("SRP 参数校验失败")
            val m4 = post(
                Tlv8.STATE to byteArrayOf(3), Tlv8.PUBLIC_KEY to srp.publicA(), Tlv8.PROOF to srp.proofM1()
            )
            if (!srp.verifyServerProof(m4[Tlv8.PROOF] ?: ByteArray(0))) throw IOException("服务端 SRP 证明校验失败")
            return srp.sessionKey()
        }

        fun info(): Map<String, PValue> {
            val reply = link.request(
                RtspMessage(
                    "GET /info RTSP/1.0",
                    listOf(
                        "CSeq" to "${cseq++}", "User-Agent" to "AirPlay/550.10",
                        "Content-Type" to "application/x-apple-binary-plist"
                    ),
                    Bplist.encode(PValue.DictV(listOf("qualifier" to PValue.ArrV(listOf(PValue.StrV("txtAirPlay"))))))
                )
            )
            return dict(reply.body) ?: throw IOException("HomePod 没有返回设备信息 (HTTP ${status(reply)})")
        }

        override fun close() = release(link.socket)
    }

    /** 一台 iPhone 的遥控连接。 */
    private inner class Client(private val socket: Socket) {
        private val link = RtspLink(track(socket))
        private val upstream = try {
            Upstream()
        } catch (e: Exception) {
            release(socket)
            throw e
        }
        private val pairing = HapServer(identifier, seed)
        private val channels = Collections.synchronizedList(ArrayList<Closeable>())
        private var sharedKey: ByteArray? = null
        private var logged = 0

        fun serve() {
            try {
                while (!closed) {
                    val request = RtspMessage.read(link.input) ?: break
                    var secret: ByteArray? = null
                    val path = request.first.split(' ').getOrElse(1) { "" }
                    val reply = when (path) {
                        "/pair-setup" -> {
                            // 瞬时配对：HKP 为 4，或 M1 带有瞬时标志
                            val flags = Tlv8.decode(request.body)[Tlv8.FLAGS]?.firstOrNull()?.toInt() ?: 0
                            val r = pairing.setup(request.body, request.header("X-Apple-HKP") == "4" || flags and 0x10 != 0)
                            secret = r.sharedKey
                            reply(request, 200, r.body)
                        }
                        "/pair-verify" -> if (request.header("X-Apple-HKP") == "3") {
                            val r = pairing.verify(request.body)
                            secret = r.sharedKey
                            reply(request, 200, r.body)
                        } else {
                            reply(request, 501)
                        }
                        "/pair-pin-start" -> reply(request, 200)
                        else -> forward(request, path)
                    }
                    if (logged++ < 20) log("遥控请求: ${request.first.substringBeforeLast(' ')} (${status(reply)})")
                    link.send(reply.encode())
                    secret?.let {
                        sharedKey = it
                        // 方向以 iPhone 为准，它写的正是本机要读的
                        link.secure(control(it, "Read"), control(it, "Write"))
                    }
                }
            } finally {
                release(socket)
                upstream.close()
                synchronized(channels) { channels.toList() }.forEach(::release)
            }
        }

        private fun reply(request: RtspMessage, code: Int, body: ByteArray = ByteArray(0)) = RtspMessage(
            "${request.first.substringAfterLast(' ')} $code ${if (code == 200) "OK" else "Error"}",
            listOf(
                "CSeq" to (request.header("CSeq") ?: "0"), "Server" to "AirTunes/550.10",
                "Content-Type" to "application/octet-stream"
            ),
            body
        )

        private fun forward(request: RtspMessage, path: String): RtspMessage {
            val method = request.first.substringBefore(' ')
            val target = if ("://" in path) {
                path.split('/').toMutableList().also { it[2] = host }.joinToString("/")
            } else {
                path
            }
            val first = "$method $target ${request.first.substringAfterLast(' ')}"
            if (method != "SETUP") {
                val reply = upstream.link.request(request.copy(first))
                val info = if (path == "/info") dict(reply.body) else null
                return if (info == null) reply else reply.copy(body = plist(rewriteInfo(info, socket)))
            }

            val key = sharedKey ?: return reply(request, 403)
            val body = dict(request.body) ?: return reply(request, 400)
            val streams = (body["streams"] as? PValue.ArrV)?.items?.map { (it as? PValue.DictV)?.pairs?.toMap().orEmpty() }
            if (streams == null) {
                val model = (body["model"] as? PValue.StrV)?.s ?: "?"
                log("遥控设备已连接: $model (${socket.inetAddress.hostAddress})")
                val session = LinkedHashMap(body)
                for (id in listOf("sessionUUID", "deviceID", "macAddress", "sessionCorrelationUUID")) {
                    (body[id] as? PValue.StrV)?.let { session[id] = PValue.StrV(RelayRewriter.shiftHex(it.s)) }
                }
                val reply = upstream.link.request(request.copy(first, plist(session)))
                val result = dict(reply.body) ?: return reply
                val eventPort = (result["eventPort"] as? PValue.IntV)?.v?.toInt() ?: return reply
                val changed = LinkedHashMap(result)
                changed["eventPort"] = PValue.IntV(openEvents(eventPort, key).toLong())
                (result["info"] as? PValue.DictV)?.let {
                    changed["info"] = PValue.DictV(rewriteInfo(it.pairs.toMap(), socket).toList())
                }
                return reply.copy(body = plist(changed))
            }

            // 只中转遥控，不接受声音
            if (streams.any { (it["type"] as? PValue.IntV)?.v != REMOTE_STREAM }) return reply(request, 400)
            val reply = upstream.link.request(request.copy(first))
            val result = dict(reply.body) ?: return reply
            val answers = (result["streams"] as? PValue.ArrV)?.items ?: return reply
            val changed = answers.mapIndexed { i, item ->
                val stream = LinkedHashMap((item as? PValue.DictV)?.pairs?.toMap().orEmpty())
                val dataPort = (stream["dataPort"] as? PValue.IntV)?.v?.toInt()
                val seed = (streams.getOrNull(i)?.get("seed") as? PValue.IntV)?.v
                if (dataPort != null && seed != null) {
                    stream["dataPort"] = PValue.IntV(openData(dataPort, seed, key).toLong())
                }
                PValue.DictV(stream.toList())
            }
            return reply.copy(body = plist(LinkedHashMap(result).apply { put("streams", PValue.ArrV(changed)) }))
        }

        /** 事件通道由 HomePod 主动发请求，密钥方向与控制连接相反。 */
        private fun openEvents(remotePort: Int, key: ByteArray): Int {
            fun derive(secret: ByteArray, way: String) = hkdfSha512("Events-Salt", "Events-$way-Encryption-Key", secret)
            return bridge(
                remotePort,
                derive(upstream.sharedKey, "Read"), derive(upstream.sharedKey, "Write"),
                derive(key, "Write"), derive(key, "Read"),
                toReceiver = { phone, pod ->
                    val buffer = ByteArray(4096)
                    while (true) {
                        val n = phone.input.read(buffer)
                        if (n < 0) break
                        pod.send(buffer.copyOf(n))
                    }
                },
                toClient = { pod, phone ->
                    while (true) {
                        val event = RtspMessage.read(pod.input) ?: break
                        val body = dict(event.body)
                        val info = (body?.get("value") as? PValue.DictV)?.pairs?.toMap()
                        if (info != null && (body["type"] as? PValue.StrV)?.s == "updateInfo") {
                            val changed = LinkedHashMap(body)
                            changed["value"] = PValue.DictV(rewriteInfo(info, socket).toList())
                            phone.send(event.copy(body = plist(changed)).encode())
                        } else {
                            phone.send(event.encode())
                        }
                    }
                }
            )
        }

        private fun openData(remotePort: Int, seed: Long, key: ByteArray): Int {
            fun derive(secret: ByteArray, way: String) =
                hkdfSha512("DataStream-Salt${seed.toULong()}", "DataStream-$way-Encryption-Key", secret)

            val rewriter = RelayRewriter(identifier, NAME, receiverId, groupId, volume, onVolume)
            // 本机发出的通知用单独的编号，iPhone 对它们的确认不转给 HomePod
            val own = Collections.synchronizedSet(HashSet<Long>())
            var sequence = random.nextLong() and Long.MAX_VALUE
            return bridge(
                remotePort,
                derive(upstream.sharedKey, "Output"), derive(upstream.sharedKey, "Input"),
                derive(key, "Input"), derive(key, "Output"),
                toReceiver = { phone, pod ->
                    while (true) {
                        val frame = DataFrame.read(phone.input) ?: break
                        if (frame.isReply && own.remove(frame.sequence)) continue
                        val changed = frame.rewrite { m -> rewriter.fromClient(m)?.let(::listOf) }
                        if (changed != null) pod.send(changed.encode()) else phone.send(frame.ack().encode())
                    }
                },
                toClient = { pod, phone ->
                    thread(name = "relay-volume", isDaemon = true) {
                        try {
                            while (!closed && !phone.socket.isClosed) {
                                Thread.sleep(250)
                                for (message in rewriter.volumeUpdates()) {
                                    own.add(++sequence)
                                    phone.send(DataFrame.of(message, sequence).encode())
                                }
                            }
                        } catch (_: IOException) {
                            // 连接断开由转发线程处理
                        }
                    }
                    while (true) {
                        val frame = DataFrame.read(pod.input) ?: break
                        phone.send((frame.rewrite(rewriter::fromReceiver) ?: frame).encode())
                    }
                }
            )
        }

        /** 开一个本地端口等 iPhone 连上，再连到 HomePod 的对应端口，双向转发。返回本地端口。 */
        private fun bridge(
            remotePort: Int,
            podOut: ByteArray, podIn: ByteArray, phoneOut: ByteArray, phoneIn: ByteArray,
            toReceiver: (RtspLink, RtspLink) -> Unit,
            toClient: (RtspLink, RtspLink) -> Unit
        ): Int {
            val server = track(ServerSocket(0, 1, socket.localAddress)).also(channels::add)
            server.soTimeout = 15_000
            thread(name = "relay-channel", isDaemon = true) {
                val sockets = ArrayList<Socket>()
                fun keep(s: Socket) = s.also {
                    sockets.add(it)
                    channels.add(it)
                    track(it)
                }
                try {
                    val accepted = keep(server.accept())
                    release(server)
                    if (accepted.inetAddress != socket.inetAddress) return@thread
                    val phone = RtspLink(accepted).apply { secure(phoneOut, phoneIn) }
                    val remote = keep(Socket())
                    remote.connect(InetSocketAddress(host, remotePort), 5000)
                    val pod = RtspLink(remote).apply { secure(podOut, podIn) }
                    thread(name = "relay-channel-in", isDaemon = true) {
                        pump { toClient(pod, phone) }
                        sockets.toList().forEach(::release)
                    }
                    pump { toReceiver(phone, pod) }
                } catch (e: Exception) {
                    if (!closed && !socket.isClosed) log("遥控通道没有接通: ${e.message ?: e.javaClass.simpleName}")
                } finally {
                    release(server)
                    sockets.toList().forEach(::release)
                }
            }
            return server.localPort
        }

        private fun pump(copy: () -> Unit) {
            try {
                copy()
            } catch (e: Exception) {
                if (!closed && !socket.isClosed) log("遥控通道断开: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    companion object {
        /** iPhone 会把它和音箱的名字显示在一起，所以尽量短。 */
        private const val NAME = "SoundFerry"

        /** 扫描音箱时跳过中转；重名时系统会自动加上编号。 */
        fun isRelay(serviceName: String) = Regex("SoundFerry( \\(\\d+\\))?").matches(serviceName)

        private const val MAX_CLIENTS = 8
        private const val REMOTE_STREAM = 130L
        private const val RELAY_FLAG = 1L shl 11

        private fun control(key: ByteArray, way: String) = hkdfSha512("Control-Salt", "Control-$way-Encryption-Key", key)
        private fun status(reply: RtspMessage) = reply.first.split(' ').getOrNull(1)?.toIntOrNull() ?: 0
        private fun dict(body: ByteArray) = (Bplist.decode(body) as? PValue.DictV)?.pairs?.toMap()
        private fun plist(map: Map<String, PValue>) = Bplist.encode(PValue.DictV(map.toList()))

        internal fun parseTxt(data: ByteArray): Map<String, String> {
            val out = LinkedHashMap<String, String>()
            var at = 0
            while (at < data.size) {
                val end = minOf(data.size, at + 1 + (data[at].toInt() and 0xFF))
                val item = String(data, at + 1, end - at - 1, Charsets.UTF_8)
                if ('=' in item) out[item.substringBefore('=')] = item.substringAfter('=')
                at = end
            }
            return out
        }

        internal fun formatTxt(txt: Map<String, String>): ByteArray {
            val out = ByteArrayOutputStream()
            for ((k, v) in txt) {
                val item = "$k=$v".toByteArray()
                out.write(item.size)
                out.write(item)
            }
            return out.toByteArray()
        }

        /** 用系统的服务发现在局域网里登记。 */
        fun nsd(context: Context, log: (String) -> Unit) = { name: String, port: Int, txt: Map<String, String> ->
            val manager = context.applicationContext.getSystemService(NsdManager::class.java)
            val listener = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(info: NsdServiceInfo) = log("遥控中转已在局域网公布: ${info.serviceName}")
                override fun onRegistrationFailed(info: NsdServiceInfo, code: Int) = log("遥控中转公布失败: code=$code")
                override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
                override fun onUnregistrationFailed(info: NsdServiceInfo, code: Int) = Unit
            }
            val info = NsdServiceInfo().apply {
                serviceName = name
                serviceType = "_airplay._tcp"
                setPort(port)
                for ((k, v) in txt) setAttribute(k, v)
            }
            manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
            Closeable { manager.unregisterService(listener) }
        }
    }
}

/** 遥控数据通道的一帧：32 字节头和一个 plist。 */
internal class DataFrame(private val head: ByteArray, private val payload: ByteArray) {
    val isReply: Boolean get() = String(head, 4, 4, Charsets.US_ASCII) == "rply"
    val sequence: Long get() = ByteBuffer.wrap(head).getLong(20)

    fun encode(): ByteArray {
        ByteBuffer.wrap(head).putInt(0, HEAD + payload.size)
        return head + payload
    }

    /** 替对方确认收到，用于没有转发的消息。 */
    fun ack(): DataFrame {
        val reply = ByteArray(HEAD)
        "rply".toByteArray().copyInto(reply, 4)
        head.copyInto(reply, 20, 20, 28)
        return DataFrame(reply, ByteArray(0))
    }

    /** 逐条改写消息；有一条不该转发时返回 null，看不懂的内容原样保留。 */
    fun rewrite(change: (ByteArray) -> List<ByteArray>?): DataFrame? {
        if (payload.isEmpty() || String(head, 4, 4, Charsets.US_ASCII) != "sync") return this
        val changed = try {
            val root = (Bplist.decode(payload) as? PValue.DictV)?.pairs?.toMap() ?: return this
            val params = (root["params"] as? PValue.DictV)?.pairs?.toMap() ?: return this
            val data = (params["data"] as? PValue.DataV)?.b ?: return this
            val before = RelayRewriter.split(data)
            val after = before.flatMap { change(it) ?: return null }
            if (before.size == after.size && before.indices.all { before[it].contentEquals(after[it]) }) return this
            val newParams = LinkedHashMap(params).apply { put("data", PValue.DataV(RelayRewriter.join(after))) }
            Bplist.encode(PValue.DictV(LinkedHashMap(root).apply { put("params", PValue.DictV(newParams.toList())) }.toList()))
        } catch (_: IllegalArgumentException) {
            return this
        }
        return DataFrame(head.copyOf(), changed)
    }

    companion object {
        private const val HEAD = 32
        private const val MAX_SIZE = 32 * 1024 * 1024

        fun of(message: ByteArray, sequence: Long): DataFrame {
            val head = ByteArray(HEAD)
            "sync".toByteArray().copyInto(head, 4)
            "comm".toByteArray().copyInto(head, 16)
            ByteBuffer.wrap(head).putLong(20, sequence)
            val data = PValue.DataV(RelayRewriter.join(listOf(message)))
            return DataFrame(head, Bplist.encode(PValue.DictV(listOf("params" to PValue.DictV(listOf("data" to data))))))
        }

        fun read(input: java.io.InputStream): DataFrame? {
            val first = input.read()
            if (first < 0) return null
            val head = byteArrayOf(first.toByte()) + input.readExactly(HEAD - 1)
            val size = ByteBuffer.wrap(head).getInt(0)
            if (size !in HEAD..MAX_SIZE) throw IOException("bad frame size $size")
            return DataFrame(head, input.readExactly(size - HEAD))
        }
    }
}
