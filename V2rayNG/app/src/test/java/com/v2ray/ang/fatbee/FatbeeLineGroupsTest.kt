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

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 节点页的分组和每日推荐：照面板给的来 */
class FatbeeLineGroupsTest {

    private val sample = """{"data":{"groups":[
        {"code":"telecom","title":{"zh":"电信推荐","zh_hant":"電信推薦","en":"China Telecom"},"desc":{"zh":"","zh_hant":"","en":""},
         "lines":[{"id":26,"name":"香港 01"},{"id":27,"name":"东京 01"},{"id":28,"name":"香港 01"}]},
        {"code":"general","title":[],"lines":[{"id":27,"name":"东京 01"},{"id":30},{"id":31,"name":""}]},
        {"code":"mobile","lines":[{"id":9,"name":"香港 01 "}]},
        {"title":{"zh":"没有代码"},"lines":[]}, 5]}}"""

    @Test
    fun readsGroupsInPanelOrder() {
        val g = FatbeeLineGroups.parse(sample)!!
        assertEquals(listOf("telecom", "general", "mobile"), g.map { it.code })
        assertEquals(listOf("香港 01", "东京 01"), g[0].lines, "重复的名字只留一个")
        assertEquals(listOf("东京 01"), g[1].lines, "没有名字的线路跳过")
    }

    @Test
    fun matchesExactNamesOnly() {
        val shown = FatbeeLineGroups.match(FatbeeLineGroups.parse(sample)!!, listOf("东京 01", "香港 01", "洛杉矶 01")) { it }
        assertEquals(listOf("telecom", "general"), shown.map { it.group.code }, "多一个空格也不算一样，整组对不上就不显示")
        assertEquals(listOf("香港 01", "东京 01"), shown[0].rows, "组里的顺序照面板")
        assertEquals(listOf("东京 01"), shown[1].rows, "同一条线可以在几个组里")
        assertTrue(FatbeeLineGroups.match(FatbeeLineGroups.parse(sample)!!, emptyList<String>()) { it }.isEmpty())
    }

    @Test
    fun keepsPanelOrder() {
        // 面板已经按站长填的优先级排好；App 不看 rank，也不自己排。旧面板没有 rank，一样照顺序
        val ranked = FatbeeLineGroups.parse("""{"data":{"groups":[{"code":"telecom","lines":[
            {"id":3,"name":"东京 01","rank":1},{"id":1,"name":"香港 01","rank":2},{"id":2,"name":"洛杉矶 01","rank":50}]},
            {"code":"mobile","lines":[{"id":1,"name":"香港 01","rank":1},{"id":3,"name":"东京 01","rank":7}]}]}}""")!!
        val phone = listOf("香港 01", "洛杉矶 01", "东京 01")
        assertEquals(listOf("东京 01", "香港 01", "洛杉矶 01"), FatbeeLineGroups.ofGroup(ranked, "telecom", phone) { it })
        assertEquals(listOf("香港 01", "东京 01"), FatbeeLineGroups.ofGroup(ranked, "mobile", phone) { it }, "同一条线在两组里名次可以不同")
    }

    @Test
    fun defaultLineIsFirstOneOnThePhone() {
        val groups = FatbeeLineGroups.parse("""{"data":{"groups":[{"code":"telecom","lines":[{"name":"东京 01"},{"name":"香港 01"}]},{"code":"mobile","lines":[{"name":"首尔 01"}]}]}}""")!!
        fun first(code: String?, vararg phone: String) = FatbeeLineGroups.ofGroup(groups, code, phone.toList()) { it }.firstOrNull()
        assertEquals("东京 01", first("telecom", "香港 01", "东京 01"))
        assertEquals("香港 01", first("telecom", "香港 01", "洛杉矶 01"), "第一条手机上没有：用下一条")
        assertNull(first("telecom", "洛杉矶 01"), "一条都没有：不换")
        assertNull(first("mobile", "香港 01"))
        assertNull(first(null, "东京 01"), "没选过运营商")
        assertNull(first("unicom", "东京 01"), "选过的那一组没有了")
        assertNull(FatbeeLineGroups.ofGroup(emptyList(), "telecom", listOf("东京 01")) { it }.firstOrNull(), "没有分组")
    }

    @Test
    fun marksInNamesDoNotSkipTheFirstLine() {
        // 面板每天换流量标记、加减级别标记；手机里存的分组和线路不是同一刻读的
        val groups = FatbeeLineGroups.parse("""{"data":{"groups":[{"code":"telecom","lines":[{"name":"🇭🇰👑香港01 🟢"},{"name":"🇯🇵日本02"}]}]}}""")!!
        fun rows(vararg phone: String) = FatbeeLineGroups.ofGroup(groups, "telecom", phone.toList()) { it }
        assertEquals(listOf("🇭🇰👑⭐香港01 🟡", "🇯🇵日本02"), rows("🇯🇵日本02", "🇭🇰👑⭐香港01 🟡"), "只差标记：还是第一条")
        assertEquals(listOf("🇯🇵日本02"), rows("🇯🇵日本02", "🇭🇰香港01 A", "🇭🇰香港011"), "字不一样就不是")
        assertEquals(listOf("🇯🇵日本02"), rows("🇯🇵日本02", "🇭🇰香港01 🟡", "🇭🇰⭐香港01"), "去掉标记后有两条一样：说不准，不认")
        assertEquals(listOf("🇭🇰👑香港01 🟢"), rows("🇭🇰香港01", "🇭🇰👑香港01 🟢"), "完全一样的优先")
        val two = FatbeeLineGroups.parse("""{"data":{"groups":[{"code":"telecom","lines":[{"name":"👑香港01"},{"name":"香港01"},{"name":"👑🟢"}]}]}}""")!!
        assertEquals(listOf("香港01"), FatbeeLineGroups.ofGroup(two, "telecom", listOf("香港01", "⭐")) { it }, "名字已经是另一条的，不顶替；只有标记没有字的不认")
    }

    private val groupsJson = """"groups":[
        {"code":"telecom","title":{"zh":"电信推荐"},"lines":[{"name":"香港 01"},{"name":"东京 01"}]},
        {"code":"unicom","lines":[{"name":"东京 01"}]},
        {"code":"general","lines":[{"name":"洛杉矶 01"}]},
        {"code":"mobile","lines":[{"name":"新加坡 01"}]}]"""

    private val dailyJson = """{"data":{$groupsJson,"daily":{"title":{"zh":"线路推荐","zh_hant":"線路推薦","en":"Recommended lines"},"updated_at":0,"items":[
        {"code":"unicom","title":{"zh":"联通","zh_hant":"聯通","en":"China Unicom"},"line":{"id":3,"name":"东京 01"}},
        {"code":"telecom","title":[],"line":{"id":1,"name":"香港 01"}},
        {"code":"mobile","title":{"zh":"移动"},"line":null},
        {"code":"unicom","line":{"id":9,"name":"洛杉矶 01"}}, {"line":{"name":"x"}}, 7]},"premium":["香港 01",5,null,{"a":1},""]}}"""

    @Test
    fun dailyLinesFromPanel() {
        val d = FatbeeLineGroups.parseDaily(dailyJson)!!
        assertEquals("線路推薦", d.title.pick(FatbeeLang.Lang.ZH_TW))
        assertEquals(listOf("unicom" to "东京 01", "telecom" to "香港 01"), d.items.map { it.code to it.line }, "先后照面板；没有线路的那家、重复的、看不懂的跳过")
        assertEquals("China Unicom", d.items[0].title.pick(FatbeeLang.Lang.EN))
        assertNull(d.items[1].title.pick(FatbeeLang.Lang.ZH_CN), "没写名字：用内置的")
    }

    @Test
    fun ownerTurnedDailyOff() {
        assertNull(FatbeeLineGroups.parseDaily("""{"data":{$groupsJson,"daily":null}}"""), "关掉了：不拿分组顶替")
        assertNull(FatbeeLineGroups.parseDaily("""{"data":{$groupsJson,"daily":{"items":[]}}}"""))
        assertNull(FatbeeLineGroups.parseDaily("""{"data":{$groupsJson,"daily":[]}}"""))
        assertEquals(4, FatbeeLineGroups.parse("""{"data":{$groupsJson,"daily":null}}""")!!.size, "分组还在，选过运营商的照样跟着走")
    }

    @Test
    fun oldPanelUsesFirstLineOfEachCarrier() {
        val d = FatbeeLineGroups.parseDaily("""{"data":{$groupsJson}}""")!!
        assertEquals(listOf("telecom" to "香港 01", "mobile" to "新加坡 01", "unicom" to "东京 01"), d.items.map { it.code to it.line }, "电信、移动、联通的先后；通用不算")
        assertTrue(d.items.all { it.title.pick(FatbeeLang.Lang.ZH_CN) == null }, "名字用内置的“电信”，不用旧的“电信推荐”")
        listOf("""{"data":{"groups":[]}}""", """{"data":{"groups":[{"code":"general","lines":[{"name":"a"}]}]}}""", "", "<html>", """{"data":[]}""")
            .forEach { assertNull(FatbeeLineGroups.parseDaily(it), it) }
    }

    private fun tabs(json: String, vararg phone: String) =
        FatbeeLineGroups.tabs(FatbeeLineGroups.parse(json)!!, FatbeeLineGroups.parseDaily(json), phone.toList()) { it }
    private fun view(json: String, vararg phone: String) = tabs(json, *phone).map { it.code to it.rows }

    @Test
    fun nodeTabs() {
        val all = arrayOf("洛杉矶 01", "香港 01", "新加坡 01", "东京 01")
        assertEquals(
            listOf("telecom" to listOf("香港 01", "东京 01"), "unicom" to listOf("东京 01"), "general" to listOf("洛杉矶 01"), "mobile" to listOf("新加坡 01"), "all" to all.toList()),
            view(dailyJson, *all), "先后照面板，所有节点最后、照订阅的顺序",
        )
        assertEquals(listOf("general" to listOf("洛杉矶 01"), "all" to listOf("洛杉矶 01")), view(dailyJson, "洛杉矶 01"), "没有可用线路的组不显示")
        assertEquals(listOf("all" to listOf("别的")), view(dailyJson, "别的"), "一组都没有")
        assertEquals(listOf("all" to emptyList<String>()), view(dailyJson), "一条线路都没有，所有节点也在")
    }

    @Test
    fun dailyLineGoesFirst() {
        fun json(groups: String, daily: String) = """{"data":{"groups":[$groups],"daily":{"items":[$daily]}}}"""
        val telecom = """{"code":"telecom","lines":[{"name":"a"},{"name":"b"}]}"""
        fun pick(line: String, code: String = "telecom") = """{"code":"$code","title":{"zh":"电信"},"line":{"name":"$line"}}"""
        assertEquals(listOf("b", "a"), view(json(telecom, pick("b")), "a", "b", "c").first().second)
        assertEquals(listOf("c", "a", "b"), view(json(telecom, pick("c")), "a", "b", "c").first().second, "组里没有也加进去")
        assertEquals(listOf("a", "b"), view(json(telecom, pick("没有")), "a", "b").first().second)
        val only = tabs(json("", pick("a")), "a", "b")
        assertEquals(listOf("telecom", "all"), only.map { it.code }, "只有每日推荐")
        assertNull(only[0].title.pick(FatbeeLang.Lang.ZH_CN), "名字用内置的“电信优化节点”，不用每日推荐的短名字")
        assertEquals(listOf("telecom", "all"), view(json("""{"code":"telecom","lines":[]}""", pick("a")), "a").map { it.first }, "空组加每日推荐")
    }

    @Test
    fun panelRenamesReordersAndUnknownCodes() {
        val t = tabs("""{"data":{"groups":[{"code":"ai","title":{"zh":"AI 专用","zh_hant":5,"en":""},"lines":[{"name":"a"}]},
            {"code":"cable","title":{"zh":"广电"},"lines":[{"name":"a"}]},{"code":"all","lines":[{"name":"a"}]},{"code":"telecom","lines":[{"name":"a"}]}],"daily":null}}""", "a", "b")
        assertEquals(listOf("ai", "telecom", "all"), t.map { it.code }, "认不出的跳过；接口里冒出来的 all 不算")
        assertEquals("AI 专用", t[0].title.pick(FatbeeLang.Lang.ZH_CN))
        assertNull(t[0].title.pick(FatbeeLang.Lang.ZH_TW), "类型不对：用内置的")
        assertNull(t[0].title.pick(FatbeeLang.Lang.EN))
        assertEquals(listOf("a", "b"), t.last().rows)
    }

    @Test
    fun tabsPerRow() {
        fun c(n: Int, wide: Boolean = false) = com.v2ray.ang.fatbee.ui.tabColumns(n, wide)
        assertEquals(listOf(1, 2, 3, 2, 3, 3), (1..6).map { c(it) })
        assertEquals((1..6).toList(), (1..6).map { c(it, wide = true) })
    }

    @Test
    fun remembersTheChosenTab() {
        val t = tabs(dailyJson, "香港 01", "东京 01")
        assertEquals("telecom", FatbeeLineGroups.openTab(t, null).code, "第一次：第一个有线路的组")
        assertEquals("unicom", FatbeeLineGroups.openTab(t, "unicom").code)
        assertEquals("all", FatbeeLineGroups.openTab(t, "all").code)
        assertEquals("telecom", FatbeeLineGroups.openTab(t, "mobile").code, "记住的那组没了")
        assertEquals("all", FatbeeLineGroups.openTab(tabs(dailyJson, "别的"), "telecom").code, "一组都没有")
    }

    @Test
    fun premiumLines() {
        assertEquals(listOf("香港 01"), FatbeeLineGroups.parsePremium(dailyJson), "不是文字的跳过")
        assertEquals(emptyList<String>(), FatbeeLineGroups.parsePremium("""{"data":{"groups":[],"premium":[]}}"""))
        assertNull(FatbeeLineGroups.parsePremium(sample), "旧面板没给，跟一条都没有不一样")
        val phone = listOf("香港 01 🟡", "🇯🇵专-东京", "洛杉矶 01")
        assertEquals(listOf("香港 01 🟡"), FatbeeLineGroups.premiumOf(listOf("香港 01"), phone) { it }, "只差标记也认")
        assertEquals(emptyList<String>(), FatbeeLineGroups.premiumOf(emptyList(), phone) { it }, "面板说没有专线：不从名字里猜")
        assertEquals(listOf("🇯🇵专-东京"), FatbeeLineGroups.premiumOf(null, phone) { it }, "旧面板：看名字")
    }

    @Test
    fun nothingToShow() {
        assertEquals(emptyList<LineGroup>(), FatbeeLineGroups.parse("""{"data":{"groups":[]}}"""))
        listOf("", "<html>", "{}", """{"data":[]}""", """{"data":{}}""").forEach { assertNull(FatbeeLineGroups.parse(it), it) }
    }
}
