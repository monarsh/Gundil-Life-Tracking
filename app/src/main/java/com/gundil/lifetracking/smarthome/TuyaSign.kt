package com.gundil.lifetracking.smarthome

import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Request signing for the Tuya Cloud OpenAPI (sign_method HMAC-SHA256).
 * stringToSign = METHOD \n SHA256(body) \n (no signed headers) \n path?sortedQuery
 * sign = HMAC-SHA256(clientId + accessToken + t + nonce + stringToSign, secret), upper-case hex.
 * The token request itself has no access token (empty string).
 */
object TuyaSign {
    fun sha256Hex(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    /** Path with query keys sorted, as Tuya expects in the string to sign. */
    fun canonicalUrl(path: String): String {
        val q = path.substringAfter('?', "")
        if (q.isEmpty()) return path.substringBefore('?')
        val sorted = q.split('&').filter { it.isNotEmpty() }.sortedBy { it.substringBefore('=') }
        return path.substringBefore('?') + "?" + sorted.joinToString("&")
    }

    fun stringToSign(method: String, path: String, body: String): String =
        method.uppercase() + "\n" + sha256Hex(body) + "\n" + "\n" + canonicalUrl(path)

    fun sign(clientId: String, secret: String, accessToken: String, t: String, nonce: String,
             method: String, path: String, body: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(), "HmacSHA256"))
        val msg = clientId + accessToken + t + nonce + stringToSign(method, path, body)
        return mac.doFinal(msg.toByteArray()).joinToString("") { "%02X".format(it) }
    }
}
