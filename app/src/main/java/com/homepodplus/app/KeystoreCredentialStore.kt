package com.homepodplus.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.homepodplus.app.airplay.AirplayCrypto
import com.homepodplus.app.airplay.HapCredentialStore
import com.homepodplus.app.airplay.HapCredentials
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** 配对凭据含长期私钥，用 Android Keystore 中不可导出的密钥加密后保存。 */
class KeystoreCredentialStore(context: Context) : HapCredentialStore {
    private val prefs = context.applicationContext
        .getSharedPreferences("airplay_credentials", Context.MODE_PRIVATE)
    private val passwords = context.applicationContext
        .getSharedPreferences("airplay_passwords", Context.MODE_PRIVATE)

    override fun isEmpty(): Boolean = prefs.all.isEmpty()

    /** 无法解密时（例如从备份恢复到新手机）视为未配对。 */
    override fun find(accessoryId: ByteArray): HapCredentials? =
        decrypt(prefs.getString(AirplayCrypto.toHex(accessoryId), null))?.let { HapCredentials.decode(it) }

    override fun save(credentials: HapCredentials) {
        prefs.edit().putString(AirplayCrypto.toHex(credentials.accessoryId), encrypt(credentials.encode())).apply()
    }

    override fun findPassword(deviceId: String): String? =
        decrypt(passwords.getString(deviceId, null))?.toString(Charsets.UTF_8)

    override fun savePassword(deviceId: String, password: String) {
        passwords.edit().putString(deviceId, encrypt(password.toByteArray(Charsets.UTF_8))).apply()
    }

    private fun decrypt(text: String?): ByteArray? = runCatching {
        val raw = Base64.decode(text!!, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw, 0, IV_SIZE))
        cipher.doFinal(raw, IV_SIZE, raw.size - IV_SIZE)
    }.getOrNull()

    private fun encrypt(data: ByteArray): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        return Base64.encodeToString(cipher.iv + cipher.doFinal(data), Base64.NO_WRAP)
    }

    private fun key(): SecretKey = synchronized(LOCK) {
        val ks = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).run {
            init(
                KeyGenParameterSpec.Builder(
                    ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build()
            )
            generateKey()
        }
    }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val ALIAS = "airplay_credentials"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
        val LOCK = Any()
    }
}
