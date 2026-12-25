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

import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.fatbee.FatbeeSelection.SelectedLine
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** 更新线路后选哪条、别人的线路不能被选中、点到作废的编号怎么办 */
class FatbeeSelectionTest {

    private fun line(name: String, server: String, port: String = "443", key: String = "旧密钥", sub: String = "会员订阅") =
        ProfileItem(configType = EConfigType.VLESS, remarks = name, server = server, serverPort = port, password = key, subscriptionId = sub)

    private val tokyo = line("🇯🇵 东京 01 🟢", "a.invalid")
    private val hongKong = line("🇭🇰 香港 01 🟢", "b.invalid")
    private val losAngeles = line("🇺🇸 洛杉矶 01", "c.invalid")
    private val stranger = line("别人的线路", "x.invalid", sub = "")

    /** 每次更新编号都是新的 */
    private fun fresh(vararg lines: ProfileItem): List<SavedLine> = lines.mapIndexed { i, p -> "新$i" to p }

    private val noGroup: (List<SavedLine>) -> String? = { null }
    /** 会员选了电信；这一组站长填的 1 是洛杉矶 */
    private val telecom: (List<SavedLine>) -> String? = { lines ->
        val groups = listOf(LineGroup("telecom", listOf("🇺🇸 洛杉矶 01", "🇭🇰 香港 01")))
        FatbeeLineGroups.ofGroup(groups, "telecom", lines) { it.second.remarks }.firstOrNull()?.first
    }

    /** 没选过运营商，面板给的专线名单是这些；null = 旧面板不给 */
    private fun premium(vararg names: String): (List<SavedLine>) -> String? = { FatbeeLineGroups.firstPremium(names.toList(), it) }
    private val oldPanel: (List<SavedLine>) -> String? = { FatbeeLineGroups.firstPremium(null, it) }

    private fun update(old: ProfileItem?, lines: List<SavedLine>, default: (List<SavedLine>) -> String? = noGroup, replaced: Boolean = true, originalUi: Boolean = false) =
        FatbeeSelection.afterUpdate(SelectedLine(old?.let { "旧" }, old, replaced), lines, originalUi, default)

    @Test
    fun removedLineWithoutCarrierUsesTheFirst() {
        assertEquals("新0", update(tokyo, fresh(hongKong, losAngeles)))
    }

    @Test
    fun removedLineWithCarrierUsesTheDefaultLine() {
        assertEquals("新1", update(tokyo, fresh(hongKong, losAngeles), telecom))
        // 那一组的线路一条都没有了：还是第一条
        assertEquals("新0", update(losAngeles, fresh(tokyo), telecom))
    }

    /** 刚登录、测速还没完就点连接，连的就是这条 */
    @Test
    fun firstLoginStartsOnAPremiumLine() {
        val lines = fresh(tokyo, hongKong, losAngeles)
        assertEquals("新2", update(null, lines, premium("🇺🇸 洛杉矶 01", "🇭🇰 香港 01 🟢")), "专线名单里的第一条，不是列表里的第一条")
        assertEquals("新1", update(null, lines, premium("已经下架的", "🇭🇰 香港 01 🔴")), "名单里手机上没有的跳过；只差标记也认")
        assertEquals("新0", update(null, lines, premium()), "一条专线都没有：列表第一条")
        assertEquals("新0", update(null, lines, premium("已经下架的")))
        assertEquals("新1", update(null, fresh(tokyo, line("🇭🇰 专-香港 02", "d.invalid")), oldPanel), "旧面板：看名字")
        assertEquals("新0", update(null, lines, oldPanel))
    }

    @Test
    fun removedLineMovesToAPremiumLine() {
        assertEquals("新1", update(tokyo, fresh(hongKong, losAngeles), premium("🇺🇸 洛杉矶 01")))
        // 会员挑的那条还在（普线也一样）：不动
        assertEquals("新0", update(hongKong, fresh(hongKong, losAngeles), premium("🇺🇸 洛杉矶 01")))
        val own = listOf("a" to tokyo, "b" to hongKong)
        val byPremium = premium("🇭🇰 香港 01 🟢")
        assertEquals("a", FatbeeSelection.keep("a", tokyo, own, "会员订阅", byPremium), "连接前再看一眼：选中的是自己的，不动")
        assertEquals("b", FatbeeSelection.keep(null, null, own, "会员订阅", byPremium))
        assertEquals("b", FatbeeSelection.keep("别人的", stranger, own, "会员订阅", byPremium))
    }

    /** 线路还在，不管改名、换密钥、换地址、换位置，都是原来那条；选过运营商也不会趁更新换走 */
    @Test
    fun sameLineIsFoundAgain() {
        val lines = listOf(hongKong, losAngeles)
        listOf(
            line("🇯🇵👑 日本 A 🔴", "a.invalid", key = "新密钥"),
            line("🇯🇵 东京 01 🔴", "搬家了.invalid", key = "新密钥"),
            line("🇯🇵 东京 01 🟢", "a.invalid", port = "20001"),
        ).forEach { now ->
            assertEquals("新2", update(tokyo, fresh(*lines.toTypedArray(), now)), now.remarks)
            assertEquals("新2", update(tokyo, fresh(*lines.toTypedArray(), now), telecom), now.remarks)
        }
    }

    /** 什么都没选、选着别人的线路：换成会员自己的 */
    @Test
    fun nothingSelectedOrStrangerSelected() {
        assertEquals("新0", update(null, fresh(hongKong, losAngeles)))
        assertEquals("新1", update(null, fresh(hongKong, losAngeles), telecom))
        assertEquals("新0", update(stranger, fresh(hongKong, losAngeles), replaced = false))
        // 管理员开着原版界面，选的是自己加的线路：不动
        assertNull(update(stranger, fresh(hongKong, losAngeles), replaced = false, originalUi = true))
    }

    /** 面板插进来的“剩余流量”这种假节点不能选；只剩假节点时先不动 */
    @Test
    fun infoRowsAreNeverPicked() {
        val info = line("剩余流量：10 GB", "a.invalid")
        assertEquals("新1", update(losAngeles, fresh(info, hongKong)))
        assertNull(update(losAngeles, fresh(info)))
    }

    private fun keep(selected: String?, config: ProfileItem?, own: List<SavedLine>, sub: String? = "会员订阅") =
        FatbeeSelection.keep(selected, config, own, sub, noGroup)

    @Test
    fun strangersLineIsNeverKept() {
        val own = listOf("a" to tokyo, "b" to hongKong)
        assertEquals("b", keep("b", hongKong, own))
        assertEquals("a", keep("别人的", stranger, own))
        assertEquals("a", keep(null, null, own))
        // 自己一条线路都没有：别人的清掉
        assertNull(keep("别人的", stranger, emptyList()))
        assertNull(keep("别人的", stranger, emptyList(), sub = null))
        // 是会员自己那条订阅里的，留着：续费后线路回来还认得
        assertEquals("旧", keep("旧", tokyo, emptyList()))
        assertNull(keep("内容都没了", null, emptyList()))
    }

    /** 点下去那一刻线路正好更新：编号作废了，按内容找回同一条 */
    @Test
    fun staleTapFindsTheSameLine() {
        val own = listOf("新a" to hongKong, "新b" to line("🇯🇵 东京 01 🔴", "a.invalid", key = "新密钥"))
        assertEquals("新a", FatbeeSelection.resolve("新a", null, own))
        assertEquals("新b", FatbeeSelection.resolve("旧", tokyo, own))
        assertNull(FatbeeSelection.resolve("旧", losAngeles, own))
        assertNull(FatbeeSelection.resolve("旧", null, own))
    }
}
