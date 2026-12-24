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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
        assertEquals("重复的名字只留一个", listOf("香港 01", "东京 01"), g[0].lines)
        assertEquals("没有名字的线路跳过", listOf("东京 01"), g[1].lines)
        assertEquals("電信推薦", g[0].title.pick(FatbeeLang.Lang.ZH_TW))
        assertNull("面板没写说明就不显示", g[0].desc.pick(FatbeeLang.Lang.ZH_CN))
        assertNull("组名没写：用内置的", g[1].title.pick(FatbeeLang.Lang.ZH_CN))
    }

    @Test
    fun matchesExactNamesOnly() {
        val shown = FatbeeLineGroups.match(FatbeeLineGroups.parse(sample)!!, listOf("东京 01", "香港 01", "洛杉矶 01")) { it }
        assertEquals("多一个空格也不算一样，整组对不上就不显示", listOf("telecom", "general"), shown.map { it.group.code })
        assertEquals("组里的顺序照面板", listOf("香港 01", "东京 01"), shown[0].rows)
        assertEquals("同一条线可以在几个组里", listOf("东京 01"), shown[1].rows)
        assertTrue(FatbeeLineGroups.match(FatbeeLineGroups.parse(sample)!!, emptyList<String>()) { it }.isEmpty())
    }

    @Test
    fun remembersPickedGroup() {
        val shown = FatbeeLineGroups.match(FatbeeLineGroups.parse(sample)!!, listOf("东京 01", "香港 01")) { it }
        assertEquals("general", FatbeeLineGroups.current(shown, "general")?.group?.code)
        assertEquals("没选过：第一组", "telecom", FatbeeLineGroups.current(shown, null)?.group?.code)
        assertEquals("选过的组没有了：第一组", "telecom", FatbeeLineGroups.current(shown, "unicom")?.group?.code)
        assertNull(FatbeeLineGroups.current(emptyList<ShownGroup<String>>(), "telecom"))
    }

    @Test
    fun nothingToShow() {
        assertEquals(emptyList<LineGroup>(), FatbeeLineGroups.parse("""{"data":{"groups":[]}}"""))
        listOf("", "<html>", "{}", """{"data":[]}""", """{"data":{}}""").forEach { assertNull(it, FatbeeLineGroups.parse(it)) }
    }
}
