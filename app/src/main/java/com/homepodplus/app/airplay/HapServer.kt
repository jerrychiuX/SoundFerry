package com.homepodplus.app.airplay

import com.homepodplus.app.airplay.AirplayCrypto.chacha20Poly1305Encrypt
import com.homepodplus.app.airplay.AirplayCrypto.concat
import com.homepodplus.app.airplay.AirplayCrypto.hkdfSha512

/**
 * 配对的接受方：让 iPhone 连上本机的遥控中转。
 *
 * 只支持不需要用户输入的瞬时配对和凭据校验。对方的身份不做核对，
 * 与 HomePod 允许「同一网络中的任何人」控制时的效果相同。
 */
class HapServer(private val identifier: String, private val seed: ByteArray) {
    val publicKey: ByteArray = AirplayCrypto.ed25519PublicFromSeed(seed)

    /** [sharedKey] 不为空时，发完这条回复后连接就要改用加密。 */
    class Reply(val body: ByteArray, val sharedKey: ByteArray? = null)

    private var srp: AirplayCrypto.SrpServer? = null
    private var verified: ByteArray? = null

    fun setup(body: ByteArray, transient: Boolean): Reply {
        val tlv = Tlv8.decode(body)
        return when (tlv[Tlv8.STATE]?.firstOrNull()?.toInt()) {
            1 -> {
                if (!transient) return error(2, ERROR_UNAVAILABLE)
                val server = AirplayCrypto.SrpServer(TRANSIENT_PIN).also { srp = it }
                Reply(
                    Tlv8.encode(
                        listOf(
                            Tlv8.STATE to byteArrayOf(2),
                            Tlv8.SALT to server.salt,
                            Tlv8.PUBLIC_KEY to server.publicB()
                        )
                    )
                )
            }
            3 -> {
                val server = srp ?: return error(4, ERROR_AUTHENTICATION)
                srp = null
                val proof = server.process(
                    tlv[Tlv8.PUBLIC_KEY] ?: ByteArray(0), tlv[Tlv8.PROOF] ?: ByteArray(0)
                ) ?: return error(4, ERROR_AUTHENTICATION)
                Reply(
                    Tlv8.encode(listOf(Tlv8.STATE to byteArrayOf(4), Tlv8.PROOF to proof)),
                    server.sessionKey()
                )
            }
            else -> error(2, ERROR_UNAVAILABLE)
        }
    }

    fun verify(body: ByteArray): Reply {
        val tlv = Tlv8.decode(body)
        return when (tlv[Tlv8.STATE]?.firstOrNull()?.toInt()) {
            1 -> {
                val theirs = tlv[Tlv8.PUBLIC_KEY]?.takeIf { it.size == 32 } ?: return error(2, ERROR_AUTHENTICATION)
                val pair = AirplayCrypto.x25519Generate()
                val shared = AirplayCrypto.x25519SharedSecret(pair.priv, theirs) ?: return error(2, ERROR_AUTHENTICATION)
                val id = identifier.toByteArray()
                val inner = Tlv8.encode(
                    listOf(
                        Tlv8.IDENTIFIER to id,
                        Tlv8.SIGNATURE to AirplayCrypto.ed25519Sign(seed, concat(pair.pub, id, theirs))
                    )
                )
                val key = hkdfSha512("Pair-Verify-Encrypt-Salt", "Pair-Verify-Encrypt-Info", shared)
                verified = shared
                Reply(
                    Tlv8.encode(
                        listOf(
                            Tlv8.STATE to byteArrayOf(2),
                            Tlv8.PUBLIC_KEY to pair.pub,
                            Tlv8.ENCRYPTED_DATA to chacha20Poly1305Encrypt(key, "PV-Msg02".toByteArray(), inner)
                        )
                    )
                )
            }
            3 -> {
                val shared = verified ?: return error(4, ERROR_AUTHENTICATION)
                verified = null
                Reply(Tlv8.encode(listOf(Tlv8.STATE to byteArrayOf(4))), shared)
            }
            else -> error(2, ERROR_UNAVAILABLE)
        }
    }

    private fun error(state: Int, code: Int) =
        Reply(Tlv8.encode(listOf(Tlv8.STATE to byteArrayOf(state.toByte()), Tlv8.ERROR to byteArrayOf(code.toByte()))))

    companion object {
        const val TRANSIENT_PIN = "3939"
        private const val ERROR_AUTHENTICATION = 2
        private const val ERROR_UNAVAILABLE = 6
    }
}
