package com.v2ray.ang.fatbee

import com.google.gson.JsonObject
import okio.ByteString.Companion.encodeUtf8
import java.security.MessageDigest

/**
 * 面板的自建无感人机验证（面板 App\Support\PowCaptcha，2026-12-11）。
 *
 * 面板出一道题：给 salt 和 sha256(salt + n)，n 在 0～maxnumber 之间；App 从 0 往上试出 n，
 * 把答案交回去就算通过。手机上原生算只要几十毫秒，所以不弹任何窗口，会员无感（站长 12-11 定：
 * 不要弹那个验证小窗）。
 */
object PowCaptcha {
    data class Challenge(val algorithm: String, val challenge: String, val salt: String, val maxNumber: Int, val signature: String)

    /** 试出答案；题不对（算法不认识、试完都没有）返回 null */
    fun solve(c: Challenge): Int? {
        if (c.algorithm != "SHA-256" || c.maxNumber < 0) return null
        val digest = MessageDigest.getInstance("SHA-256")
        val max = minOf(c.maxNumber, 10_000_000)
        for (n in 0..max) {
            val hash = digest.digest((c.salt + n).toByteArray(Charsets.UTF_8))
            if (hex(hash) == c.challenge) return n
        }
        return null
    }

    /** 交给面板的答案：base64(JSON)，和网页注册页交的一模一样 */
    fun token(c: Challenge, number: Int): String {
        val json = JsonObject().apply {
            addProperty("algorithm", c.algorithm)
            addProperty("challenge", c.challenge)
            addProperty("number", number)
            addProperty("salt", c.salt)
            addProperty("signature", c.signature)
        }
        return json.toString().encodeUtf8().base64()   // 不用 java.util.Base64：安卓 7 没有
    }

    private fun hex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xff
            sb.append("0123456789abcdef"[v ushr 4]).append("0123456789abcdef"[v and 0x0f])
        }
        return sb.toString()
    }
}
