/*
 * FatBeeProxy — Copyright (C) 2026 FatBeeCloud
 * https://github.com/Fatbeecloud/FatBeeProxy
 *
 * This file is part of FatBeeProxy, which is based on v2rayNG (https://github.com/2dust/v2rayNG).
 * Licensed under the GNU General Public License v3.0 with additional terms under Section 7
 * (see LICENSE and ADDITIONAL_TERMS.md): modified versions must keep this notice and the
 * "Based on FatBeeProxy by FatBeeCloud" attribution in the app's About screen, and must not
 * use the FatBeeCloud / FatBeeProxy names or bee logo or present themselves as FatBeeCloud.
 */
package com.v2ray.ang.fatbee

import com.v2ray.ang.fatbee.FatbeeGifts.Redeemed
import com.v2ray.ang.fatbee.FatbeeGifts.Refusal
import com.v2ray.ang.fatbee.FatbeeGifts.State
import com.v2ray.ang.fatbee.FatbeeGifts.Step
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.w3c.dom.Element
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.concurrent.thread

/** “我的背包/返佣”：读面板、入口显示、用重置卡的每一步、推荐码和返佣概况 */
class FatbeeGiftsTest {

    /** 面板 GiftOffer::forMember 回的样子 */
    private val sample = """{"data":{"id":7,"name":{"zh":"流量重置卡","en":"Data reset card"},"reset":true,
        "description":{"zh":"","en":""},"expires_on":"2028-12-23","used":53687091200,"needs_renew":false,"wait":null,
        "total":2,"left":2,"low":false,"extend_days":0,"home":"both"}}"""

    private val card = (FatbeeGifts.parse(sample) as State.On).card!!

    @Test
    fun readsCard() {
        assertEquals(7L, card.id)
        assertEquals("流量重置卡", card.name.pick(FatbeeLang.Lang.ZH_TW), "繁体用中文那份")
        assertEquals("Data reset card", card.name.pick(FatbeeLang.Lang.EN))
        assertNull(card.description.pick(FatbeeLang.Lang.ZH_CN))
        assertEquals("2028-12-23", card.expiresOn)
        assertEquals(2, card.left)
        assertNull(card.wait)
        assertTrue(card.usable)
        assertFalse(card.copy(needsRenew = true).usable)
        assertFalse(card.copy(wait = "还要等 3 天").usable)
    }

    @Test
    fun noCardIsNotAnError() {
        assertEquals(State.On(null), FatbeeGifts.parse("""{"data":null}"""))
        assertEquals(State.On(null), FatbeeGifts.parse(sample.replace("\"left\":2", "\"left\":0")))
        listOf("", "<html>", "[]", "{}", """{"data":[]}""", """{"data":{"id":7}}""", """{"data":{"left":1}}""").forEach {
            assertThrows(XboardException::class.java, { FatbeeGifts.parse(it) }, it)
        }
    }

    @Test
    fun unseenCount() {
        assertEquals(2, FatbeeGifts.parseUnseen("""{"status":"success","data":{"email":"a@example.com","backpack_new":2}}"""))
        assertEquals(0, FatbeeGifts.parseUnseen("""{"data":{"email":"a@example.com"}}"""), "“我的背包”关着时面板不给")
        assertTrue(FatbeeGifts.parseSeen("""{"data":true}"""))
        assertFalse(FatbeeGifts.parseSeen("""{"data":false}"""))
        assertTrue(FatbeeGifts.shouldMarkSeen(card, 1))
        assertFalse(FatbeeGifts.shouldMarkSeen(card, 0))
        assertTrue(FatbeeGifts.shouldMarkSeen(card.copy(wait = "x"), 0), "还不能用的没有数字，看到了也记一笔")
    }

    @Test
    fun entryFollowsPanel() {
        fun config(gifts: Boolean?, invite: Boolean?) = AppFeatureConfig(mapOf("gifts" to FeatureRule(show = gifts), "invite" to FeatureRule(show = invite)))
        val none = State.On(null)
        assertTrue(FatbeeGifts.entryShown(AppFeatureConfig(), none), "没有卡也有入口，里面还有推荐码")
        assertTrue(FatbeeGifts.entryShown(config(false, null), State.On(card)), "只关重置卡：还有返佣")
        assertFalse(FatbeeGifts.cardsShown(config(false, null), State.On(card)))
        assertTrue(FatbeeGifts.entryShown(config(null, false), none))
        assertFalse(FatbeeGifts.entryShown(config(false, false), State.On(card)))
        assertTrue(FatbeeGifts.entryShown(AppFeatureConfig(), State.Off), "旧面板没有重置卡，推荐码照样有")
        assertFalse(FatbeeGifts.entryShown(config(true, false), State.Off), "只剩重置卡时，要真的读到了才有入口")
        assertFalse(FatbeeGifts.cardsShown(config(true, true), State.Off))
    }

    /** “我的背包”关着、手里又没有卡：不显示空的卡块（Mac、iPhone、Windows 也这样）；有卡一定显示 */
    @Test
    fun backpackOffHidesOnlyTheEmptyCard() {
        val nobody = AppFeatureConfig()
        fun config(backpack: Boolean?, invite: Boolean = true) =
            AppFeatureConfig(mapOf("gifts" to FeatureRule(backpack = backpack), "invite" to FeatureRule(show = invite)))
        assertTrue(FatbeeGifts.cardsShown(nobody, State.On(null)), "旧一点的面板不说：照旧显示")
        assertTrue(FatbeeGifts.cardsShown(nobody, State.On(null, true)))
        assertFalse(FatbeeGifts.cardsShown(nobody, State.On(null, false)))
        assertTrue(FatbeeGifts.cardsShown(nobody, State.On(card, false)))
        assertFalse(FatbeeGifts.cardsShown(config(false), State.On(null)), "gift-offer 没说，听 app-config 的")
        assertTrue(FatbeeGifts.cardsShown(config(false), State.On(null, true)), "两边不一样，听跟卡一起读到的")
        assertFalse(FatbeeGifts.entryShown(config(false, invite = false), State.On(null, false)), "两块都没有：入口也没有")
        assertTrue(FatbeeGifts.entryShown(config(false, invite = false), State.On(card, false)))
        // 第一次打开还没读到：先留着位置，除非已经知道背包关着
        assertTrue(FatbeeGifts.blockShown(nobody, State.Off, waiting = true))
        assertFalse(FatbeeGifts.blockShown(nobody, State.Off, waiting = false))
        assertFalse(FatbeeGifts.blockShown(config(false), State.Off, waiting = true))
    }

    @Test
    fun readsBackpackSwitch() {
        assertEquals(State.On(null, false), FatbeeGifts.parse("""{"data":null,"backpack":false}"""))
        assertEquals(State.On(null, true), FatbeeGifts.parse("""{"data":null,"backpack":true}"""))
        assertEquals(State.On(card, false), FatbeeGifts.parse(sample.dropLast(1) + ""","backpack":false}"""))
        val config = FatbeeFeatures.parse("""{"data":{"features":{"gifts":{"show":true,"backpack":false}},"texts":{}}}""")!!
        assertEquals(FeatureRule(show = true, backpack = false), config.features["gifts"])
    }

    @Test
    fun stepsBeforeUsing() {
        assertEquals(Step.CONFIRM, FatbeeGifts.nextStep(card, card))
        assertEquals(Step.LOW, FatbeeGifts.nextStep(card, card.copy(low = true)))
        assertEquals(Step.GONE, FatbeeGifts.nextStep(card, null))
        assertEquals(Step.CHANGED, FatbeeGifts.nextStep(card, card.copy(left = 1)), "别的设备刚用过一张：不弹确认")
        assertEquals(Step.CHANGED, FatbeeGifts.nextStep(card, card.copy(id = 8)))
        assertEquals(Step.WAIT, FatbeeGifts.nextStep(card, card.copy(left = 1, wait = "还要等 7 天")))
        assertEquals(Step.RENEW, FatbeeGifts.nextStep(card, card.copy(needsRenew = true)))
    }

    @Test
    fun resultOfUsing() {
        fun refused(code: String?, message: String = "m") = XboardException(message, 400, code)
        fun why(code: String?, after: State? = State.On(card)) = (FatbeeGifts.outcome(refused(code), card, after) as Redeemed.Refused).why
        assertEquals(Redeemed.Done, FatbeeGifts.outcome(null, card, null))
        assertEquals(Refusal.EXPIRED, why("gift.expired"))
        assertEquals(Refusal.UNAVAILABLE, why("gift.unavailable"))
        assertEquals(Refusal.NO_GAIN, why("gift.no_gain"))
        assertEquals(Refusal.CYCLE, why("gift.cycle"))
        assertEquals(Refusal.CHANGED, why("gift.changed", State.On(card.copy(left = 1))), "面板说没用，就是没用")
        assertEquals(Refusal.ERROR, why("gift.error"))
        assertEquals(Refusal.ERROR, why(null))
        assertEquals("还要等 7 天", (FatbeeGifts.outcome(refused("gift.wait", "还要等 7 天"), card, null) as Redeemed.Refused).message)
        assertNull((FatbeeGifts.outcome(refused("gift.error", "内部错误"), card, null) as Redeemed.Refused).message)
    }

    @Test
    fun timeoutAfterUsing() {
        val timeout = IOException("timeout")
        assertEquals(Redeemed.Done, FatbeeGifts.outcome(timeout, card, State.On(card.copy(left = 1))), "没等到回话，但已经少了一张")
        assertEquals(Redeemed.Done, FatbeeGifts.outcome(timeout, card.copy(left = 1), State.On(null)))
        assertEquals(Redeemed.Refused(Refusal.ERROR, null), FatbeeGifts.outcome(timeout, card, State.On(card)))
        assertEquals(Redeemed.Refused(Refusal.ERROR, null), FatbeeGifts.outcome(timeout, card, null), "重新读也没读到")
        assertEquals(Redeemed.Refused(Refusal.ERROR, null), FatbeeGifts.outcome(timeout, card, State.On(null)), "两张一起没了：是站长关了，不是用掉")
    }

    /** 同一条连接上先读后用，用卡那次服务器收到了却没回话就断开：不能自己再发一遍 */
    @Test
    fun usingIsSentOnlyOnce() {
        val form = FormBody.Builder().add("id", "9").add("left", "2").build()
        val once = FatbeeGifts.SendOnce(form)
        assertTrue(once.isOneShot(), "网络库看这个决定发出去以后还能不能重发")
        assertEquals(form.contentType(), once.contentType())
        assertEquals(form.contentLength(), once.contentLength())
        assertEquals(1, redeemHits(once))
    }

    private fun redeemHits(body: RequestBody): Int {
        val hits = AtomicInteger()
        ServerSocket(0, 50, InetAddress.getByName("127.0.0.1")).use { server ->
            thread(isDaemon = true) {
                while (!server.isClosed) {
                    val c = runCatching { server.accept() }.getOrNull() ?: break
                    thread(isDaemon = true) { runCatching { c.use { serve(it, hits) } } }
                }
            }
            val client = OkHttpClient.Builder().readTimeout(5, TimeUnit.SECONDS).build()
            val base = "http://127.0.0.1:${server.localPort}"
            client.newCall(Request.Builder().url("$base/read").build()).execute().use { it.body?.string() }
            assertThrows(IOException::class.java) {
                client.newCall(Request.Builder().url("$base/redeem").post(body).build()).execute().close()
            }
        }
        return hits.get()
    }

    private fun serve(c: Socket, hits: AtomicInteger) {
        val reader = c.getInputStream().bufferedReader(Charsets.ISO_8859_1)
        while (true) {
            val line = reader.readLine() ?: return
            var length = 0
            while (true) {
                val h = reader.readLine() ?: return
                if (h.isEmpty()) break
                if (h.startsWith("Content-Length:", true)) length = h.substringAfter(':').trim().toInt()
            }
            repeat(length) { reader.read() }
            if (line.startsWith("POST")) {
                hits.incrementAndGet()
                return   // 收到了，不回话就断开
            }
            c.getOutputStream().apply {
                write("HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\n{}".toByteArray())
                flush()
            }
        }
    }

    @Test
    fun datesAndTraffic() {
        assertEquals("2028 年 12 月 23 日", FatbeeGifts.date("2028-12-23", FatbeeLang.Lang.ZH_CN))
        assertEquals("Dec 3, 2028", FatbeeGifts.date("2028-12-03", FatbeeLang.Lang.EN))
        assertEquals("soon", FatbeeGifts.date("soon", FatbeeLang.Lang.EN))
        assertEquals("50 GB", FatbeeGifts.gb(card.used))
        assertEquals("1.5 GB", FatbeeGifts.gb(1610612736L))
        assertEquals("151 GB", FatbeeGifts.gb(161598144512L))
        assertEquals("0 GB", FatbeeGifts.gb(0L))
    }

    /** 三种语言的每一句都在，代号也一样：漏一个会员就会看到 {days} 或者看不到数字 */
    @Test
    fun everyLanguageHasTheSameCodes() {
        fun read(dir: String, prefix: String): Map<String, Set<String>> {
            val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/$dir/strings_fatbee.xml")).getElementsByTagName("string")
            return (0 until nodes.length).map { nodes.item(it) as Element }.filter { it.getAttribute("name").startsWith(prefix) }
                .associate { e -> e.getAttribute("name") to Regex("\\{[a-z]+\\}").findAll(e.textContent).map { it.value }.toSet() }
        }
        mapOf("fatbee_gifts_" to GiftText.entries.map { it.part }, "fatbee_referral_" to ReferralText.entries.map { it.part }).forEach { (prefix, parts) ->
            val zh = read("values-zh-rCN", prefix)
            assertEquals(parts.map { prefix + it }.toSet(), zh.keys)
            assertEquals(zh, read("values-zh-rTW", prefix))
            assertEquals(zh, read("values", prefix))
        }
    }

    @Test
    fun readsReferral() {
        val invite = """{"status":"success","data":{"codes":[{"code":"Ab12Cd34","pv":3,"status":0},{"code":"Used0000","pv":1,"status":1}],"stat":[4,12050,300.5,15,9900]}}"""
        val r = FatbeeReferral.parse(invite, """{"data":{"invite_single_link":0,"commission_confirm_days":7,"commission_rules":{"zh":" 规则 ","en":""},
            "commission_distribution_enable":1,"commission_distribution_l1":"50","commission_distribution_l2":30,"commission_distribution_l3":null}}""")
        assertEquals(listOf("Ab12Cd34"), r.codes)
        assertEquals(listOf(4L, 12050L, 300L, 15L, 9900L), listOf(r.invited, r.earned, r.pending, r.rate, r.available))
        assertFalse(r.single)
        assertEquals(7, r.confirmDays)
        assertEquals(listOf("7.5%", "4.5%", "0%"), r.levels)
        assertEquals("规则", r.rules.pick(FatbeeLang.Lang.ZH_TW))
        assertNull(r.rules.pick(FatbeeLang.Lang.EN))
        val old = FatbeeReferral.parse("""{"data":{"codes":[],"stat":[0,0,0,10,0]}}""", """{"data":{"invite_single_link":1}}""")
        assertTrue(old.single)
        assertNull(old.confirmDays)
        assertEquals(emptyList<String>(), old.levels)
        assertTrue(FatbeeReferral.link("Ab12Cd34").endsWith("/#/register?code=Ab12Cd34"))
    }
}
