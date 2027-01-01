package com.v2ray.ang.fatbee

import com.v2ray.ang.ui.AppSelection
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 分应用：改勾选时什么时候顺手打开功能。最要紧的是不能让会员没点到的软件悄悄变成直接上网 */
class SplitAppsTest {

    private val installed = setOf("bank", "chat", "video", "browser")

    private data class Split(val on: Boolean, val bypass: Boolean, val checked: Set<String>)

    /** 直接上网（不走线路）的软件，规矩跟 CoreVpnService.configurePerAppProxy 一样 */
    private fun direct(s: Split): Set<String> = when {
        !s.on || s.checked.isEmpty() -> emptySet()
        s.bypass -> s.checked
        else -> installed - s.checked
    }

    private fun change(s: Split, after: Set<String>) =
        s.copy(on = s.on || AppSelection.turnsOnByItself(s.on, s.bypass, s.checked, after), checked = after)

    private fun tap(s: Split, app: String) = change(s, AppSelection.toggle(s.checked, app))

    @Test
    fun toggleAddsAndRemoves() {
        assertEquals(setOf("bank", "chat"), AppSelection.toggle(setOf("bank"), "chat"))
        assertEquals(setOf("bank"), AppSelection.toggle(setOf("bank", "chat"), "chat"))
        assertEquals(emptySet<String>(), AppSelection.toggle(setOf("chat"), "chat"))
    }

    // ---------- 两种模式 × 勾 / 取消 × 功能开 / 关 ----------

    @Test
    fun bypassModeOffCheckTurnsOn() {
        val s = tap(Split(on = false, bypass = true, checked = emptySet()), "bank")
        assertTrue(s.on)
        assertEquals(setOf("bank"), direct(s))
    }

    @Test
    fun bypassModeOffUncheckStaysOff() {
        assertFalse(tap(Split(false, true, setOf("bank")), "bank").on)
        assertFalse(tap(Split(false, true, setOf("bank", "chat")), "bank").on)
    }

    @Test
    fun bypassModeOffWithOldChecksStaysOff() {
        // 会员自己关掉的，以前勾的 bank 还留着：再勾 chat 不能把 bank 也带成直接上网
        val s = tap(Split(false, true, setOf("bank")), "chat")
        assertFalse(s.on)
        assertEquals(emptySet<String>(), direct(s))
    }

    @Test
    fun onlyModeOffNeverTurnsOn() {
        assertFalse(tap(Split(false, false, emptySet()), "bank").on, "勾第一个")
        assertFalse(tap(Split(false, false, setOf("bank")), "chat").on, "再勾一个")
        assertFalse(tap(Split(false, false, setOf("bank", "chat")), "bank").on, "取消一个，还剩一个：旧问题就在这里")
        assertFalse(tap(Split(false, false, setOf("bank")), "bank").on, "取消最后一个")
    }

    @Test
    fun alreadyOnStaysOn() {
        for (bypass in listOf(true, false)) {
            assertTrue(tap(Split(true, bypass, emptySet()), "bank").on)
            assertTrue(tap(Split(true, bypass, setOf("bank", "chat")), "bank").on)
            assertTrue(tap(Split(true, bypass, setOf("bank")), "bank").on)
        }
    }

    // ---------- 全选、反选、整份名单 ----------

    @Test
    fun selectAllAndInvertFollowTheSameRule() {
        val none = emptySet<String>()
        // 反选：一个没勾时等于全勾上
        assertTrue(change(Split(false, true, none), AppSelection.invert(none, installed)).on)
        assertFalse(change(Split(false, true, setOf("bank")), AppSelection.invert(setOf("bank"), installed)).on)
        assertFalse(change(Split(false, false, none), AppSelection.invert(none, setOf("bank"))).on, "只搜出一个再反选")
        assertFalse(change(Split(false, false, setOf("bank")), AppSelection.invert(setOf("bank"), installed)).on)
        // 全选
        assertTrue(change(Split(false, true, none), installed).on)
        assertFalse(change(Split(false, false, none), setOf("bank", "chat")).on, "搜出两个再全选")
        // 再点一次全选 = 全不选
        assertFalse(change(Split(false, true, installed), none).on)
        assertFalse(change(Split(false, false, installed), none).on)
    }

    /** 不管从哪种勾选改成哪种：功能没开时，新变成直接上网的只能是这次刚勾上的 */
    @Test
    fun nothingElseGoesDirect() {
        val apps = installed.toList()
        val all = (0 until (1 shl apps.size)).map { bits -> apps.filterIndexed { i, _ -> bits shr i and 1 == 1 }.toSet() }
        for (bypass in listOf(true, false)) for (before in all) for (after in all) {
            val s = Split(on = false, bypass = bypass, checked = before)
            val leaked = direct(change(s, after)) - (after - before)
            assertEquals(emptySet<String>(), leaked, "bypass=$bypass $before -> $after")
        }
    }

    /** “勾选的不走线路”下一下子全勾上才要先问；另一种模式、取消勾选、只多勾几个都不问 */
    @Test
    fun askBeforeEverythingGoesDirect() {
        val apps = listOf("a", "b", "c")
        fun asks(bypass: Boolean, before: Set<String>, change: (Set<String>, List<String>) -> Set<String>) =
            AppSelection.allWouldGoDirect(bypass, before, change(before, apps), apps)
        assertTrue(asks(true, emptySet(), AppSelection::selectAll))
        assertTrue(asks(true, setOf("a"), AppSelection::selectAll))
        assertTrue(asks(true, emptySet(), AppSelection::invert))
        assertFalse(asks(true, setOf("a"), AppSelection::invert))
        assertFalse(asks(true, apps.toSet(), AppSelection::selectAll))
        assertFalse(asks(false, emptySet(), AppSelection::selectAll))
        assertEquals(setOf("x"), AppSelection.selectAll(setOf("x", "a", "b", "c"), apps))
    }

    /** 菜单里只有全选、反选：导入、导出、自动选中在默认模式下意思会反过来 */
    @Test
    fun menuHasNoListImport() {
        assertEquals(listOf("SelectAll", "InvertSelection"), com.v2ray.ang.ui.perappproxy.PerAppMenuAction.entries.map { it.name })
    }
}
