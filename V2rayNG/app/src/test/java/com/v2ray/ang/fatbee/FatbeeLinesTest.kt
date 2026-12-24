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
import com.v2ray.ang.util.JsonUtil
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 收藏、最近用过：认线路本身，不怕改名；旧版只记了名字的自动转过来 */
class FatbeeLinesTest {

    private fun line(name: String, server: String, port: String = "443", password: String = "会员的密钥") =
        ProfileItem(configType = EConfigType.VLESS, remarks = name, server = server, serverPort = port, password = password, security = "reality")

    private fun marks(vararg lines: ProfileItem) = lines.map(FatbeeLines::mark)

    private val tokyo = line("🇯🇵东京 01 🟢", "a.invalid")
    private val hongKong = line("🇭🇰香港 01", "b.invalid")
    private val losAngeles = line("🇺🇸洛杉矶 01", "c.invalid")
    private val before = marks(tokyo, hongKong, losAngeles)

    private fun names(list: List<LineMark>, rows: List<LineMark>) = FatbeeLines.shown(list, emptyList(), rows, null) { it }.first.map { it.name }

    @Test
    fun followsRename() {
        val saved = FatbeeLines.toggled(emptyList(), before[0], before)
        // 名字完全换了，服务器没变
        val renamed = marks(hongKong, tokyo.copy(remarks = "🇯🇵日本 A"), losAngeles)
        assertEquals(listOf("🇯🇵日本 A"), names(saved, renamed))
        // 两条线路的名字对调：跟着线路走，不跟着名字走
        val swapped = marks(tokyo.copy(remarks = hongKong.remarks), hongKong.copy(remarks = tokyo.remarks))
        assertEquals(listOf("🇭🇰香港 01"), names(saved, swapped))
        // 搬了服务器，名字没变
        assertEquals(listOf(tokyo.remarks), names(saved, marks(hongKong, tokyo.copy(server = "new.invalid"))))
        // 搬了服务器，同一天流量档位也变了
        assertEquals(listOf("🇯🇵👑东京 01 🔴"), names(saved, marks(hongKong, tokyo.copy(server = "new.invalid", remarks = "🇯🇵👑东京 01 🔴"))))
    }

    @Test
    fun randomPortAndNewKey() {
        val saved = FatbeeLines.toggled(emptyList(), before[0], before)
        // 端口是一段范围的线路，每次更新端口都不一样；又改了名
        assertEquals(listOf("🇯🇵日本 A"), names(saved, marks(tokyo.copy(serverPort = "20123", remarks = "🇯🇵日本 A"), hongKong)))
        // 会员重置订阅后密钥变了，还是同一条
        assertEquals(before[0].id, FatbeeLines.mark(tokyo.copy(password = "新的密钥")).id)
        assertNotEquals(before[0].id, before[1].id)
    }

    @Test
    fun neverPicksTheWrongLine() {
        val saved = FatbeeLines.toggled(emptyList(), before[0], before)
        assertTrue(names(saved, marks(hongKong, losAngeles)).isEmpty(), "线路下架了：不显示")
        // 去掉标记后有两条同名的，分不清就不认
        assertTrue(names(saved, marks(line("东京 01 ⭐", "x.invalid"), line("东京 01 👑", "y.invalid"))).isEmpty())
        // 同一台服务器上有两条线路，都改了名：分不清就不认
        val twins = marks(line("甲", "a.invalid"), line("乙", "a.invalid"))
        assertTrue(names(saved, twins).isEmpty())
        assertEquals(saved, FatbeeLines.followed(saved, marks(hongKong)), "下架的收藏留着，回来了还在")
    }

    @Test
    fun oldNamesAreConverted() {
        // 旧版存的是一串名字
        val old = FatbeeLines.parse("""["🇯🇵东京 01 🟢","🇺🇸洛杉矶 01","早就没有的线路"]""")
        val converted = FatbeeLines.followed(old, before)
        assertEquals(listOf(before[0], before[2], LineMark("早就没有的线路")), converted, "一条不丢，对得上的补上记号")
        // 存下来再读出来一样；之后改名也跟得上
        val again = FatbeeLines.parse(JsonUtil.toJson(converted))
        assertEquals(converted, again)
        assertEquals(listOf("🇯🇵日本 A", "🇺🇸洛杉矶 01"), names(again, marks(tokyo.copy(remarks = "🇯🇵日本 A"), losAngeles)))
        // 升级前名字上的流量档位已经变了，也对得上
        assertEquals(before[0].copy(name = "🇯🇵东京 01 🔴"), FatbeeLines.followed(old, marks(tokyo.copy(remarks = "🇯🇵东京 01 🔴")))[0])
        listOf(null, "", "{}", "坏的", "[null,1.5,{}]").forEach { FatbeeLines.parse(it) }
        assertTrue(FatbeeLines.parse("""[null,{},{"id":"x"},""]""").isEmpty())
    }

    @Test
    fun starOnAndOff() {
        val one = FatbeeLines.toggled(emptyList(), before[1], before)
        val two = FatbeeLines.toggled(one, before[0], before)
        assertEquals(listOf(before[1], before[0]), two, "按收藏的先后")
        // 改名后再点一下就是取消，不会变成收藏两次
        val renamed = marks(tokyo.copy(remarks = "🇯🇵日本 A"), hongKong)
        assertEquals(one, FatbeeLines.toggled(two, renamed[0], renamed))
        // 旧版只有名字的也能取消
        assertTrue(FatbeeLines.toggled(listOf(LineMark(tokyo.remarks)), before[0], before).isEmpty())
    }

    @Test
    fun recentLines() {
        val used = before.fold(emptyList<LineMark>(), FatbeeLines::remembered)
        assertEquals(before.reversed(), used, "最近的在前")
        val renamed = before[0].copy(name = "🇯🇵日本 A")
        assertEquals(listOf(renamed, before[2], before[1]), FatbeeLines.remembered(used, renamed), "改了名再用一次，不会记成两条")
        assertEquals(FatbeeLines.MAX_RECENT, (1..20).fold(emptyList<LineMark>()) { l, i -> FatbeeLines.remembered(l, LineMark("$i", "$i")) }.size)
        val rows = listOf("a", "b", "c", "d", "e", "f").map { LineMark(it, "id-$it") }
        val (liked, recent) = FatbeeLines.shown(
            listOf(LineMark("c", "id-c"), LineMark("没有了")), listOf("a", "b", "c", "x", "d", "e", "f").map { LineMark(it) }, rows, current = rows[0],
        ) { it }
        assertEquals(listOf("c"), liked.map { it.name }, "不在套餐里的跳过")
        assertEquals(listOf("b", "d", "e"), recent.map { it.name }, "不列正在用的和已经收藏的，最多 3 条")
    }

    @Test
    fun saysWhatIsMissing() {
        assertEquals(com.v2ray.ang.R.string.fatbee_ticket_need_both, needed("", " \n"))
        assertEquals(com.v2ray.ang.R.string.fatbee_ticket_need_subject, needed(" ", "慢"))
        assertEquals(com.v2ray.ang.R.string.fatbee_ticket_need_message, needed("连接问题", ""))
        assertEquals(null, needed("连接问题", "慢"))
    }

    /** 同步后要不要重连：改名不用；密钥、地址变了要；只有端口变了的另算（面板可能每次随机给一个） */
    @Test
    fun reconnectOnlyWhenTheLineItselfChanged() {
        val using = line("香港 01 🟢", "a.example.com")
        assertEquals(LineChange.NONE, FatbeeLines.changeOf(using, line("香港 改名 🔴", "a.example.com").apply { addedTime = 1L; subscriptionId = "x" }))
        assertEquals(LineChange.PORT, FatbeeLines.changeOf(using, line("香港 01 🔴", "a.example.com", port = "20001")))
        // 同一台服务器上的另一条线路，不能当成“只换了端口”
        assertEquals(LineChange.OTHER, FatbeeLines.changeOf(using, line("香港 02 🟢", "a.example.com", port = "20001")))
        assertEquals(LineChange.OTHER, FatbeeLines.changeOf(using, line("香港 01 🟢", "a.example.com", password = "新的密钥")))
        assertEquals(LineChange.OTHER, FatbeeLines.changeOf(using, line("香港 01 🟢", "b.example.com")))
        assertEquals(LineChange.OTHER, FatbeeLines.changeOf(using, line("香港 01 🟢", "b.example.com", port = "20001")))
    }
}
