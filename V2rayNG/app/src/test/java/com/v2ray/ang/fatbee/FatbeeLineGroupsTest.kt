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
