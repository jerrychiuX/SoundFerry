package com.homepodplus.app.airplay

import java.security.MessageDigest

/** 设了密码的音箱在建立会话时要求的 HTTP 摘要认证（RFC 2069，用户名为空）。 */
class DigestAuth(private val realm: String, private val nonce: String, private val password: String, private val user: String = "") {

    fun header(method: String, uri: String): String {
        val response = md5("${md5("$user:$realm:$password")}:$nonce:${md5("$method:$uri")}")
        return "Digest username=\"$user\", realm=\"$realm\", nonce=\"$nonce\", uri=\"$uri\", response=\"$response\""
    }

    companion object {
        /** 解析 WWW-Authenticate；不是摘要认证时返回 null。 */
        fun parse(challenge: String?, password: String): DigestAuth? {
            if (challenge == null || !challenge.trim().startsWith("Digest", ignoreCase = true)) return null
            fun field(name: String) =
                Regex("\\b$name=\"([^\"]*)\"", RegexOption.IGNORE_CASE).find(challenge)?.groupValues?.get(1)
            return DigestAuth(field("realm") ?: return null, field("nonce") ?: return null, password)
        }

        private fun md5(s: String): String =
            MessageDigest.getInstance("MD5").digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }
}
