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

import com.v2ray.ang.fatbee.FatbeeAppNotices.Mark
import com.v2ray.ang.fatbee.FatbeeAppNotices.Outcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.ZoneOffset

class FatbeeAppNoticesTest {

    /** 接口说明里的示例回复 */
    private val sample = """
        {"data":[
          {"id":7,"title":"周末限时 8 折","body":"**本周末下单 8 折**\n\n- 在购买页填促销码\n- 周日 23:59 截止",
           "html":"<p>…</p>","rev":2,"published_at":1797238800,"updated_at":1797242400},
          {"id":5,"title":"","body":"新版已经可以下载。","html":"<p>…</p>","rev":1,
           "published_at":1797094800,"updated_at":1797094800}
        ],"platform":"android","now":1797244200}
    """.trimIndent()

    private fun n(id: Long, rev: Int = 1, published: Long = 1_000L) = AppNotice(id, "", "", rev, published, published)

    @Test
    fun sampleParsed() {
        val (list, now) = FatbeeAppNotices.parse(sample)!!
        assertEquals(1797244200L, now)
        assertEquals(listOf(7L, 5L), list.map { it.id })
        val first = list[0]
        assertEquals("周末限时 8 折", first.title)
        assertTrue(first.body.startsWith("**本周末下单 8 折**"))
        assertEquals(2, first.rev)
        assertEquals(1797238800L, first.publishedAt)
        assertEquals(1797242400L, first.updatedAt)
        assertEquals("", list[1].title)   // 没填标题：空字符串，只显示正文
    }

    @Test
    fun newestFirstEvenIfThePanelSendsThemMixed() {
        val text = """{"data":[
            {"id":1,"body":"a","rev":1,"published_at":100},
            {"id":3,"body":"c","rev":1,"published_at":300},
            {"id":2,"body":"b","rev":1,"published_at":300}],"now":400}"""
        // 同一秒发的，id 大的在前
        assertEquals(listOf(3L, 2L, 1L), FatbeeAppNotices.parse(text)!!.first.map { it.id })
    }

    @Test
    fun oddItemsAreSkippedOrFilledIn() {
        val text = """{"data":[
            {"title":"没有 id"},
            {"id":0,"body":"id 是 0"},
            {"id":"abc","body":"id 不是数字"},
            "一段文字",
            {"id":9,"body":"没有 rev 和时间"},
            {"id":10,"body":"rev 写成 0","rev":0,"published_at":50}]}"""
        val (list, now) = FatbeeAppNotices.parse(text)!!
        assertEquals(listOf(10L, 9L), list.map { it.id })
        assertEquals(1, list[0].rev)
        assertEquals(1, list[1].rev)
        assertEquals(50L, list[0].updatedAt)   // 没给更新时间：等于发布时间
        assertEquals(0L, now)                  // 没给 now：之后显示日期
    }

    @Test
    fun unreadableRepliesAreNull() {
        for (bad in listOf("", "not json", "[]", "null", "{}", """{"data":{}}""", "<html>502</html>")) {
            assertNull(FatbeeAppNotices.parse(bad), bad)
        }
        assertEquals(0, FatbeeAppNotices.parse("""{"data":[],"now":5}""")!!.first.size)   // 空列表是正常的
    }

    @Test
    fun errorsMapToTheAgreedHandling() {
        assertEquals(Outcome.NOT_AVAILABLE, FatbeeAppNotices.classify(404))   // 面板还没这个功能：当作没有公告
        assertEquals(Outcome.UNAUTHORIZED, FatbeeAppNotices.classify(403))    // 登录过期：没有公告、不亮红点
        for (code in listOf(0, 422, 429, 500, 502, 503)) assertEquals(Outcome.KEEP_LAST, FatbeeAppNotices.classify(code), "$code")
    }

    @Test
    fun redDotFollowsSeenRevisions() {
        val list = listOf(n(7, rev = 2), n(5))
        assertTrue(FatbeeAppNotices.hasUnseen(list, emptyMap()))          // 新装的 App：都算新的
        assertEquals(Mark.NEW, FatbeeAppNotices.mark(list[0], emptyMap()))
        val seen = mapOf("7" to 1, "5" to 1)
        assertEquals(Mark.UPDATED, FatbeeAppNotices.mark(list[0], seen))   // 站长改过
        assertEquals(Mark.SEEN, FatbeeAppNotices.mark(list[1], seen))
        assertTrue(FatbeeAppNotices.hasUnseen(list, seen))
        assertFalse(FatbeeAppNotices.hasUnseen(list, mapOf("7" to 2, "5" to 1)))
        assertFalse(FatbeeAppNotices.hasUnseen(emptyList(), emptyMap()))   // 没有公告：没有红点
        // 看过的 rev 比现在的还大（面板回退过）：不算新的
        assertEquals(Mark.SEEN, FatbeeAppNotices.mark(n(5), mapOf("5" to 3)))
    }

    @Test
    fun openingThePageMarksEverythingSeenAndKeepsOlderRecords() {
        val seen = FatbeeAppNotices.markAllSeen(emptyMap(), listOf(n(7, rev = 3), n(5)))
        assertEquals(mapOf("7" to 3, "5" to 1), seen)
        // 面板临时回 404（列表空了）时打开过页面：以前的记录不丢，公告回来后不会全变“新”
        val afterEmpty = FatbeeAppNotices.markAllSeen(seen, emptyList())
        assertEquals(seen, afterEmpty)
        assertFalse(FatbeeAppNotices.hasUnseen(listOf(n(7, rev = 3), n(5)), afterEmpty))
        // 改过的那条记成新的一版；列表里没有的 5 也还记着
        assertEquals(mapOf("7" to 4, "5" to 1), FatbeeAppNotices.markAllSeen(seen, listOf(n(7, rev = 4))))
    }

    @Test
    fun seenRecordStaysSmall() {
        val old = (1L..400L).associate { FatbeeAppNotices.key(it) to 1 }
        val seen = FatbeeAppNotices.markAllSeen(old, listOf(n(3, rev = 2)))
        assertEquals(FatbeeAppNotices.MAX_SEEN, seen.size)
        assertEquals(2, seen["3"])          // 列表里的那条一定留着
        assertEquals(1, seen["400"])        // 其余先留编号大的
        assertNull(seen["4"])
    }

    @Test
    fun seenRecordSurvivesBadData() {
        assertEquals(mapOf("7" to 2, "5" to 1), FatbeeAppNotices.decodeSeen("""{"7":2,"5":1}"""))
        assertEquals(mapOf("7" to 2), FatbeeAppNotices.decodeSeen("""{"7":2,"5":"x","6":{}}"""))
        for (bad in listOf(null, "", "乱码", "[]", "1")) assertEquals(emptyMap<String, Int>(), FatbeeAppNotices.decodeSeen(bad), "$bad")
    }

    @Test
    fun editedNoticesShowTheUpdateTime() {
        val edited = AppNotice(1, "", "", 2, 1000, 5000)
        assertTrue(FatbeeAppNotices.isEdited(edited))
        assertEquals(5000L, FatbeeAppNotices.shownTime(edited))
        val fresh = AppNotice(1, "", "", 1, 1000, 1000)
        assertFalse(FatbeeAppNotices.isEdited(fresh))
        assertEquals(1000L, FatbeeAppNotices.shownTime(fresh))
    }

    @Test
    fun agoUsesThePanelClock() {
        val now = 1_797_244_200L
        val zh = FatbeeLang.Lang.ZH_CN
        assertEquals("刚刚", FatbeeAppNotices.ago(now - 30, now, zh))
        assertEquals("5 分钟前", FatbeeAppNotices.ago(now - 300, now, zh))
        assertEquals("3 小时前", FatbeeAppNotices.ago(now - 3 * 3600 - 59, now, zh))
        assertEquals("2 天前", FatbeeAppNotices.ago(now - 2 * 86400, now, zh))
        assertEquals("3 小時前", FatbeeAppNotices.ago(now - 3 * 3600, now, FatbeeLang.Lang.ZH_TW))
        assertEquals("剛剛", FatbeeAppNotices.ago(now, now, FatbeeLang.Lang.ZH_TW))
        val en = FatbeeLang.Lang.EN
        assertEquals("just now", FatbeeAppNotices.ago(now - 1, now, en))
        assertEquals("1 minute ago", FatbeeAppNotices.ago(now - 60, now, en))
        assertEquals("2 hours ago", FatbeeAppNotices.ago(now - 7200, now, en))
        assertEquals("1 day ago", FatbeeAppNotices.ago(now - 86400, now, en))
        // 超过 30 天、面板没给 now、时间在 now 之后：写日期
        val utc = ZoneOffset.UTC
        assertEquals("2026-12-13", FatbeeAppNotices.ago(1_797_120_000L, 1_797_120_000L + 31 * 86400, zh, utc))
        assertEquals("2026-12-13", FatbeeAppNotices.ago(1_797_120_000L, 0, zh, utc))
        assertEquals("2026-12-13", FatbeeAppNotices.ago(1_797_120_000L, 1_797_120_000L - 10, en, utc))
        assertEquals("", FatbeeAppNotices.ago(0, now, zh))
    }
}
