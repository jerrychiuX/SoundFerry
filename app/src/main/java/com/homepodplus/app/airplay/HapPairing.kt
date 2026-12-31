package com.homepodplus.app.airplay

import com.homepodplus.app.airplay.AirplayCrypto.chacha20Poly1305Decrypt
import com.homepodplus.app.airplay.AirplayCrypto.chacha20Poly1305Encrypt
import com.homepodplus.app.airplay.AirplayCrypto.concat
import com.homepodplus.app.airplay.AirplayCrypto.hkdfSha512
import java.io.IOException
import java.security.SecureRandom
import java.util.UUID

/** 一次性 PIN 配对后得到的长期凭据，之后凭它免 PIN 连接。 */
class HapCredentials(
    val accessoryId: ByteArray,
    val accessoryPublicKey: ByteArray,
    val clientId: ByteArray,
    val clientSeed: ByteArray
) {
    fun encode(): ByteArray = Tlv8.encode(
        listOf(1 to accessoryId, 2 to accessoryPublicKey, 3 to clientId, 4 to clientSeed)
    )

    companion object {
        fun decode(data: ByteArray): HapCredentials? {
            val t = Tlv8.decode(data)
            return HapCredentials(
                t[1] ?: return null,
                t[2]?.takeIf { it.size == 32 } ?: return null,
                t[3] ?: return null,
                t[4]?.takeIf { it.size == 32 } ?: return null
            )
        }
    }
}

interface HapCredentialStore {
    fun isEmpty(): Boolean
    fun find(accessoryId: ByteArray): HapCredentials?
    fun save(credentials: HapCredentials)

    /** 「家庭」中设置的密码；每次连接都要用，按设备标识保存。 */
    fun findPassword(deviceId: String): String?
    fun savePassword(deviceId: String, password: String)
}

/** 设备要求先完成一次性配对（HTTP 470）。 */
class PairingRequiredException(message: String) : IOException(message)

/** 设备在「家庭」中设置了密码，默认的瞬时配对不会被接受。 */
class PasswordRequiredException(message: String) : IOException(message)

/** 输入或保存的密码不正确。 */
class WrongPasswordException(message: String) : IOException(message)

/** 从 /info 的 statusFlags 判断是否只能用密码配对；同时要求屏幕 PIN 时以 PIN 为准。 */
fun needsPassword(info: ByteArray): Boolean {
    val pairs = (Bplist.decode(info) as? PValue.DictV)?.pairs?.toMap() ?: return false
    val flags = (pairs["statusFlags"] as? PValue.IntV)?.v ?: return false
    return flags and 0x80L != 0L && flags and 0x208L == 0L
}

/** 设备明确拒绝了配对或凭据；网络错误不属于此类。 */
class PairingRejectedException(message: String, val wrongPin: Boolean = false) : IOException(message)

/**
 * HomeKit 一次性 PIN 配对（pair-setup）与凭据校验（pair-verify）。
 * HomeView 和 Apple TV 等带屏设备不接受瞬时配对，需要走这里。
 */
class HapPairing(private val transport: Transport) {

    class Reply(val code: Int, val body: ByteArray)

    fun interface Transport {
        fun post(uri: String, body: ByteArray): Reply
    }

    private var salt = ByteArray(0)
    private var serverPublic = ByteArray(0)

    /**
     * 开始配对，[showPin] 让设备在屏幕上显示 PIN；用密码配对时不需要。
     * 之后必须在同一条连接上调用 [finishSetup]。
     */
    fun startSetup(showPin: Boolean = true) {
        if (showPin) {
            val start = transport.post("/pair-pin-start", ByteArray(0))
            if (start.code !in 200..299) {
                throw PairingRejectedException("/pair-pin-start 返回 HTTP ${start.code}")
            }
        }
        val m2 = exchange(
            "/pair-setup", "M1",
            listOf(Tlv8.METHOD to byteArrayOf(0), Tlv8.STATE to byteArrayOf(1))
        )
        salt = m2.need(Tlv8.SALT, "salt")
        serverPublic = m2.need(Tlv8.PUBLIC_KEY, "public key")
    }

    fun finishSetup(pin: String, clientName: String): HapCredentials {
        val srp = AirplayCrypto.SrpClient()
        srp.start(pin)
        if (!srp.process(salt, serverPublic)) throw IOException("SRP 参数校验失败")
        val m4 = exchange(
            "/pair-setup", "M3",
            listOf(
                Tlv8.STATE to byteArrayOf(3),
                Tlv8.PUBLIC_KEY to srp.publicA(),
                Tlv8.PROOF to srp.proofM1()
            ),
            checksPin = true
        )
        if (!srp.verifyServerProof(m4.need(Tlv8.PROOF, "服务端证明"))) {
            throw IOException("服务端 SRP 证明校验失败")
        }

        val k = srp.sessionKey()
        val key = hkdfSha512("Pair-Setup-Encrypt-Salt", "Pair-Setup-Encrypt-Info", k)
        val seed = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val publicKey = AirplayCrypto.ed25519PublicFromSeed(seed)
        val clientId = UUID.randomUUID().toString().toByteArray(Charsets.US_ASCII)
        val signKey = hkdfSha512("Pair-Setup-Controller-Sign-Salt", "Pair-Setup-Controller-Sign-Info", k)
        val inner = Tlv8.encode(
            listOf(
                Tlv8.IDENTIFIER to clientId,
                Tlv8.PUBLIC_KEY to publicKey,
                Tlv8.SIGNATURE to AirplayCrypto.ed25519Sign(seed, concat(signKey, clientId, publicKey)),
                Tlv8.NAME to opackName(clientName)
            )
        )
        val m6 = exchange(
            "/pair-setup", "M5",
            listOf(
                Tlv8.STATE to byteArrayOf(5),
                Tlv8.ENCRYPTED_DATA to chacha20Poly1305Encrypt(key, nonce("PS-Msg05"), inner)
            )
        )
        // 密文由 PIN 派生的密钥认证；设备是否持有对应私钥由随后的 pair-verify 验证。
        val accessory = decrypt(key, "PS-Msg06", m6)
        val ltpk = accessory.need(Tlv8.PUBLIC_KEY, "设备长期公钥")
        if (ltpk.size != 32) throw IOException("设备长期公钥长度无效")
        return HapCredentials(accessory.need(Tlv8.IDENTIFIER, "设备标识"), ltpk, clientId, seed)
    }

    /**
     * 校验凭据并返回会话共享密钥。设备在 M2 中报出自己的标识，
     * 因此按标识而不是 IP 查找凭据，设备换地址后仍然有效。
     */
    fun verify(lookup: (ByteArray) -> HapCredentials?): ByteArray {
        val pair = AirplayCrypto.x25519Generate()
        val m2 = exchange(
            "/pair-verify", "M1",
            listOf(Tlv8.STATE to byteArrayOf(1), Tlv8.PUBLIC_KEY to pair.pub)
        )
        val theirs = m2.need(Tlv8.PUBLIC_KEY, "public key")
        val shared = AirplayCrypto.x25519SharedSecret(pair.priv, theirs)
            ?: throw IOException("X25519 密钥交换失败")
        val key = hkdfSha512("Pair-Verify-Encrypt-Salt", "Pair-Verify-Encrypt-Info", shared)
        val accessory = decrypt(key, "PV-Msg02", m2)
        val id = accessory.need(Tlv8.IDENTIFIER, "设备标识")
        val cred = lookup(id) ?: throw PairingRejectedException("没有此设备的配对凭据")
        val signature = accessory.need(Tlv8.SIGNATURE, "设备签名")
        if (!AirplayCrypto.ed25519Verify(cred.accessoryPublicKey, concat(theirs, id, pair.pub), signature)) {
            throw PairingRejectedException("设备签名与已保存的凭据不符")
        }
        val inner = Tlv8.encode(
            listOf(
                Tlv8.IDENTIFIER to cred.clientId,
                Tlv8.SIGNATURE to AirplayCrypto.ed25519Sign(
                    cred.clientSeed, concat(pair.pub, cred.clientId, theirs)
                )
            )
        )
        exchange(
            "/pair-verify", "M3",
            listOf(
                Tlv8.STATE to byteArrayOf(3),
                Tlv8.ENCRYPTED_DATA to chacha20Poly1305Encrypt(key, nonce("PV-Msg03"), inner)
            )
        )
        return shared
    }

    private fun exchange(
        uri: String,
        step: String,
        items: List<Pair<Int, ByteArray>>,
        checksPin: Boolean = false
    ): Map<Int, ByteArray> {
        val reply = transport.post(uri, Tlv8.encode(items))
        if (reply.code !in 200..299) {
            throw PairingRejectedException("$uri $step 返回 HTTP ${reply.code}", checksPin && reply.code == 470)
        }
        val tlv = Tlv8.decode(reply.body)
        val error = tlv[Tlv8.ERROR]?.firstOrNull()?.toInt() ?: return tlv
        val hint = when (error) {
            2 -> "认证失败"
            3 -> "尝试过于频繁，请稍后再试"
            5 -> "尝试次数过多，请重启设备后再试"
            6 -> "设备当前不接受配对"
            7 -> "设备正忙"
            else -> "未知错误"
        }
        throw PairingRejectedException("$uri $step 被拒绝：$hint (error=$error)", checksPin && error == 2)
    }

    private fun decrypt(key: ByteArray, nonce: String, tlv: Map<Int, ByteArray>): Map<Int, ByteArray> {
        val plain = chacha20Poly1305Decrypt(key, nonce(nonce), tlv.need(Tlv8.ENCRYPTED_DATA, "加密数据"))
            ?: throw IOException("配对数据解密失败 ($nonce)")
        return Tlv8.decode(plain)
    }

    private fun nonce(s: String) = s.toByteArray(Charsets.US_ASCII)

    private fun Map<Int, ByteArray>.need(tag: Int, what: String): ByteArray =
        this[tag] ?: throw IOException("配对响应缺少$what")

    /** OPACK 编码的 {"name": name}；短字符串的标记字节为 0x40 + 长度。 */
    private fun opackName(name: String): ByteArray {
        val value = name.toByteArray(Charsets.UTF_8)
        require(value.size <= 0x20)
        return concat(
            byteArrayOf(0xE1.toByte(), 0x44), "name".toByteArray(Charsets.US_ASCII),
            byteArrayOf((0x40 + value.size).toByte()), value
        )
    }
}
