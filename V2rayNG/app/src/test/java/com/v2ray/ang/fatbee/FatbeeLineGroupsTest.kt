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

/** 线路页的推荐分组：照面板给的来，名字完全一样才算 */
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
        assertEquals("電信推薦", g[0].title.pick(FatbeeLang.Lang.ZH_TW))
        assertNull(g[0].desc.pick(FatbeeLang.Lang.ZH_CN), "面板没写说明就不显示")
        assertNull(g[1].title.pick(FatbeeLang.Lang.ZH_CN), "组名没写：用内置的")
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

    @Test
    fun remembersPickedGroup() {
        val shown = FatbeeLineGroups.match(FatbeeLineGroups.parse(sample)!!, listOf("东京 01", "香港 01")) { it }
        assertEquals("general", FatbeeLineGroups.current(shown, "general")?.group?.code)
        assertEquals("telecom", FatbeeLineGroups.current(shown, null)?.group?.code, "没选过：第一组")
        assertEquals("telecom", FatbeeLineGroups.current(shown, "unicom")?.group?.code, "选过的组没有了：第一组")
        assertNull(FatbeeLineGroups.current(emptyList<ShownGroup<String>>(), "telecom"))
    }

    @Test
    fun blockTitleFromPanel() {
        val head = FatbeeLineGroups.parseHead("""{"data":{"title":{"zh":"今天推荐","zh_hant":"","en":"Try these"},"desc":{"zh":"先试前两条","zh_hant":"","en":""},"groups":[]}}""")
        assertEquals("今天推荐", head.title.pick(FatbeeLang.Lang.ZH_CN))
        assertNull(head.title.pick(FatbeeLang.Lang.ZH_TW), "空着用内置的，不拿简体顶替")
        assertEquals("先试前两条", head.desc.pick(FatbeeLang.Lang.ZH_CN))
        assertNull(head.desc.pick(FatbeeLang.Lang.EN), "说明空着就不显示")
        listOf(sample, "", "[]", """{"data":[]}""").forEach { assertEquals(LineGroupsHead(), FatbeeLineGroups.parseHead(it), "面板没给：全用内置的") }
    }

    @Test
    fun nothingToShow() {
        assertEquals(emptyList<LineGroup>(), FatbeeLineGroups.parse("""{"data":{"groups":[]}}"""))
        listOf("", "<html>", "{}", """{"data":[]}""", """{"data":{}}""").forEach { assertNull(FatbeeLineGroups.parse(it), it) }
    }
}
