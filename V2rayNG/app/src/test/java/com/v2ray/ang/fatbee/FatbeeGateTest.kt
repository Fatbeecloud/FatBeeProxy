package com.v2ray.ang.fatbee

import com.google.gson.Gson
import com.v2ray.ang.fatbee.FatbeeGate.Verdict
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** 到期、用完、被封：怎么判断，点连接时怎么办 */
class FatbeeGateTest {

    private val now = 1_800_000_000L
    private fun info(status: String? = null, expiredAt: Long? = now + 60, used: Long = 5, banned: Boolean = false, fetchedAt: Long = 0) = SubscribeInfo(
        subscribeUrl = "", email = "", planName = null, upload = 0, download = used, total = 10, expiredAt = expiredAt, resetDay = null,
        status = status, banned = banned, fetchedAt = fetchedAt,
    )

    @Test
    fun panelDecides() {
        assertEquals(Blocked.BANNED, info("banned").blocked(now))
        assertEquals(Blocked.EXPIRED, info("expired").blocked(now))
        assertEquals(Blocked.EXHAUSTED, info("exhausted").blocked(now))
        assertNull(info("active", used = 10).blocked(now), "面板说能用就能用")
    }

    @Test
    fun ownClock() {
        assertEquals(Blocked.EXPIRED, info("active", expiredAt = now, fetchedAt = now - 100).blocked(now), "读到以后才到期的")
        assertNull(info("active", expiredAt = now - 50, fetchedAt = now - 10).blocked(now), "手机的钟快了：面板刚说能用")
        assertNull(info("active", expiredAt = null).blocked(now))
    }

    @Test
    fun withoutStatus() {
        listOf(null, "something_new").forEach {
            assertNull(info(it).blocked(now))
            assertEquals(Blocked.BANNED, info(it, expiredAt = now - 1, banned = true).blocked(now))
            assertEquals(Blocked.EXPIRED, info(it, expiredAt = now, used = 10).blocked(now))
            assertEquals(Blocked.EXHAUSTED, info(it, used = 10).blocked(now))
            assertEquals(Blocked.EXHAUSTED, info(it, expiredAt = null, used = 11).blocked(now))
        }
    }

    @Test
    fun readFromPanel() {
        val s = XboardApi.parseSubscribe("""{"data":{"subscribe_url":"x","u":0,"d":0,"transfer_enable":10,"subscription_status":"banned","banned":1,"banned_text":" 账号\n停用 "}}""")
        assertEquals("banned" to "账号 停用", s.status to s.bannedText)
        assertTrue(s.banned)
        assertEquals(200, XboardApi.parseSubscribe("""{"data":{"subscribe_url":"x","banned_text":"${"长".repeat(300)}"}}""").bannedText!!.length)
        val old = XboardApi.parseSubscribe("""{"data":{"subscribe_url":"x","u":0,"d":0,"transfer_enable":10,"banned_text":5}}""")
        assertNull(old.status)
        assertNull(old.bannedText, "没给或写错类型：用内置的")
        assertFalse(old.banned)
        // 以前版本存在手机里的信息
        assertNull(Gson().fromJson("""{"subscribeUrl":"x","email":"e","upload":0,"download":0,"total":10}""", SubscribeInfo::class.java).blocked(now))
    }

    private fun check(before: Blocked?, after: Blocked? = before, letThrough: () -> Unit = { fail<Unit>("面板回答了，不该记放行") }, answer: () -> Boolean? = { true }): Pair<Verdict, Int> {
        var state = before
        var asked = 0
        val verdict = runBlocking { FatbeeGate.check(2_000, { state }, { asked++; answer().also { state = after } }, letThrough) }
        return verdict to asked
    }

    @Test
    fun askOnlyWhenItLooksUnusable() {
        assertEquals(Verdict.GO to 0, check(null), "能用的直接连，不先问")
        Blocked.entries.forEach {
            assertEquals(Verdict.GO to 1, check(it, null), "刚付完款 $it")
            assertEquals(Verdict.BLOCKED to 1, check(it), "$it")
        }
        assertEquals(Verdict.SIGNED_OUT to 1, check(Blocked.EXPIRED, null) { false })
    }

    @Test
    fun doesNotWaitForever() {
        val never = CountDownLatch(1)
        val from = System.nanoTime()
        var passed = 0
        val verdict = runBlocking { FatbeeGate.check(200, { Blocked.EXPIRED }, { never.await(20, TimeUnit.SECONDS) }, { passed++ }) }
        never.countDown()
        assertEquals(Verdict.GO to 1, verdict to passed, "问不到就放行，并记下来")
        assertTrue(System.nanoTime() - from < 5_000_000_000L, "面板不回应，到点就不等了")
    }

    /** 断网、面板挂了、回来的看不懂：三种都放行，不拦刚续费的人 */
    @Test
    fun cannotAskMeansGo() = Blocked.entries.forEach {
        var passed = 0
        assertEquals(Verdict.GO to 1, check(it, letThrough = { passed++ }) { null }, "$it")
        assertEquals(1, passed)
    }

    @Test
    fun warnings() {
        fun i(days: Long?, used: Long) = info(expiredAt = days?.let { now + it * 86400 + 60 }, used = used)
        assertFalse(i(30, 5).hasWarning(now))
        assertFalse(i(null, 5).hasWarning(now))
        assertFalse(i(8, 9).hasWarning(now), "正好剩 10%、还有 8 天")
        assertTrue(i(7, 5).hasWarning(now))
        assertTrue(i(null, 10).hasWarning(now))
        assertTrue(info(banned = true).hasWarning(now))
        assertTrue(SubscribeInfo(subscribeUrl = "", email = "", planName = null, upload = 0, download = 95, total = 100, expiredAt = null, resetDay = null).hasWarning(now))
    }

    /** 内置的封号原话，三种语言照标准；繁体统一写“帳號” */
    @Test
    fun builtInBannedWords() {
        mapOf("values-zh-rCN" to "因账号涉嫌违规，已被巡察AI停用", "values-zh-rTW" to "因帳號涉嫌違規，已被巡察AI停用").forEach { (dir, words) ->
            val text = java.io.File("src/main/res/$dir/strings_fatbee.xml").readText()
            assertTrue("<string name=\"fatbee_banned_text\">$words</string>" in text, dir)
            assertFalse("賬" in text, dir)
        }
    }
}
