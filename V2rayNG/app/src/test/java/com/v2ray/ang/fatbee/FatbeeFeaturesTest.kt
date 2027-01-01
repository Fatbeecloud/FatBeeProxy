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

import com.v2ray.ang.fatbee.FatbeeAutoStart.Verdict
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 后台的功能开关、文字，和“什么情况下替会员自动连” */
class FatbeeFeaturesTest {

    private val sample = """{"data":{"features":{
        "auto_start":{"show":true,"default":true},"failover":{"show":false,"default":true},
        "favorites":{"show":0},"tray_speed":{"default":"1"},"坏的":"x"},
        "texts":{"auto_start.title":{"zh":"开机就连","zh_hant":"","en":" Start with phone "}}}}"""

    /** 后台把文字写成了数字、开关、空值：当没写，用 App 内置的，不把“123”“true”显示给会员 */
    @Test
    fun wrongTypesFallBack() {
        val c = FatbeeFeatures.parse("""{"data":{"features":{},"texts":{"favorites.title":{"zh":123,"zh_hant":true,"en":null}}},"platform":"android"}""")!!
        FatbeeLang.Lang.entries.forEach { assertNull(c.text(Feature.FAVORITES, "title", it)) }
    }

    @Test
    fun readsPanelSettings() {
        val c = FatbeeFeatures.parse(sample)!!
        assertTrue(c.show(Feature.AUTO_START))
        assertFalse(c.show(Feature.FAILOVER))
        assertFalse(c.show(Feature.FAVORITES))
        assertTrue(c.show(Feature.TRAY_SPEED))
        assertTrue(c.show(Feature.DIAGNOSTICS), "后台没写的功能照常显示")
    }

    @Test
    fun switchOrder() {
        val c = FatbeeFeatures.parse(sample)!!
        assertTrue(c.isOn(Feature.AUTO_START, null), "没动过：用后台的初始值")
        assertFalse(c.isOn(Feature.AUTO_START, false), "会员关过：听会员的")
        assertTrue(c.isOn(Feature.TRAY_SPEED, null))
        assertFalse(c.isOn(Feature.FAILOVER, true), "后台关掉的功能，会员开着也停")
        assertFalse(c.isOn(Feature.AUTO_CONNECT, null), "后台没写：默认关")
        assertTrue(c.isOn(Feature.AUTO_CONNECT, true))
    }

    @Test
    fun emptyTextFallsBack() {
        val c = FatbeeFeatures.parse(sample)!!
        assertEquals("开机就连", c.text(Feature.AUTO_START, "title", FatbeeLang.Lang.ZH_CN))
        assertNull(c.text(Feature.AUTO_START, "title", FatbeeLang.Lang.ZH_TW))
        assertEquals("Start with phone", c.text(Feature.AUTO_START, "title", FatbeeLang.Lang.EN))
        assertNull(c.text(Feature.AUTO_START, "desc", FatbeeLang.Lang.EN))
    }

    @Test
    fun favoritesTitleFromPanel() {
        val c = FatbeeFeatures.parse("""{"data":{"features":{},"texts":{"favorites.title":{"zh":"我常用的","zh_hant":"","en":"My lines"}}},"platform":"android"}""")!!
        assertEquals("我常用的", c.text(Feature.FAVORITES, "title", FatbeeLang.Lang.ZH_CN))
        assertNull(c.text(Feature.FAVORITES, "title", FatbeeLang.Lang.ZH_TW), "繁体空着：用内置的繁体，不拿简体顶替")
        assertEquals("My lines", c.text(Feature.FAVORITES, "title", FatbeeLang.Lang.EN))
        assertNull(FatbeeFeatures.parse("""{"data":{"features":{},"texts":{}},"platform":"android"}""")!!.text(Feature.FAVORITES, "title", FatbeeLang.Lang.ZH_CN))
    }

    @Test
    fun placeholders() {
        val names = mapOf("from" to "香港 01", "to" to "东京 {from} 01")
        assertEquals("香港 01 断了，已换到 东京 {from} 01。", FatbeeFeatures.fill("{from} 断了，已换到 {to}。", names), "只换一遍，线路名里的代号不再换")
        assertEquals("东京 {from} 01 100% %s {别的} {app} { to }", FatbeeFeatures.fill("{to} 100% %s {别的} {app} { to }", names), "不认识的和 % 照原样，不出错")
        assertEquals("换好了", FatbeeFeatures.fill("换好了", names), "没写代号就不显示名字")
        assertEquals("\$1 价格\\", FatbeeFeatures.fill("{to} 价格\\", mapOf("to" to "\$1")), "名字里的特殊符号照原样")
        assertEquals("{to}", FatbeeFeatures.fill("{to}", emptyMap()))
    }

    @Test
    fun moreTextsFromPanel() {
        val c = FatbeeFeatures.parse("""{"data":{"features":{},"texts":{
            "favorites.recent":{"zh":"刚用过的","zh_hant":"","en":""},
            "kill_switch.steps":{"zh":"1. 点 {app}\n2. 打开","zh_hant":"","en":""},
            "failover.notice":{"zh":"","zh_hant":"{from} 斷了","en":""}}}}""")!!
        assertEquals("刚用过的", c.text(Feature.FAVORITES, "recent", FatbeeLang.Lang.ZH_CN))
        assertNull(c.text(Feature.FAVORITES, "recent", FatbeeLang.Lang.EN))
        assertEquals("1. 点 {app}\n2. 打开", c.text(Feature.KILL_SWITCH, "steps", FatbeeLang.Lang.ZH_CN), "换行留着")
        assertNull(c.text(Feature.FAILOVER, "notice", FatbeeLang.Lang.ZH_CN), "简体空着：用内置的，不拿繁体顶替")
        assertEquals("{from} 斷了", c.text(Feature.FAILOVER, "notice", FatbeeLang.Lang.ZH_TW))
        assertNull(c.text(Feature.SPLIT_APPS, "note", FatbeeLang.Lang.ZH_CN))
    }

    @Test
    fun badAnswersMeanBuiltIn() {
        listOf("", "<html>", "[]", "{}", """{"data":null}""", """{"data":[]}""").forEach { assertNull(FatbeeFeatures.parse(it), it) }
        // PHP 的空数组是 []，当成什么都没写
        val empty = FatbeeFeatures.parse("""{"data":{"features":[],"texts":[]}}""")!!
        Feature.entries.forEach {
            assertTrue(empty.show(it))
            assertFalse(empty.isOn(it, null))
        }
    }

    @Test
    fun splitAppsPausedAndGivenBack() {
        assertEquals(false, FatbeeFeatures.splitStep(show = false, on = true, paused = false), "后台关掉：正在用的停掉")
        assertNull(FatbeeFeatures.splitStep(show = false, on = false, paused = true))
        assertEquals(true, FatbeeFeatures.splitStep(show = true, on = false, paused = true), "后台重新打开：还给会员")
        assertNull(FatbeeFeatures.splitStep(show = true, on = false, paused = false), "会员本来就没开：不替他开")
        assertNull(FatbeeFeatures.splitStep(show = true, on = true, paused = false))
    }

    @Test
    fun splitAppsModeOnlyForNewUsers() {
        assertTrue(FatbeeFeatures.splitUntouched(on = false, modeChosen = false, selected = 0))
        assertFalse(FatbeeFeatures.splitUntouched(on = true, modeChosen = false, selected = 3), "正在用的会员不动")
        assertFalse(FatbeeFeatures.splitUntouched(on = false, modeChosen = false, selected = 3), "勾过软件的不动")
        assertFalse(FatbeeFeatures.splitUntouched(on = false, modeChosen = true, selected = 0), "选过模式的不动")
    }

    @Test
    fun killSwitchState() {
        assertEquals(FatbeeKillSwitch.State.LOCKDOWN, FatbeeKillSwitch.of(alwaysOn = true, lockdown = true))
        assertEquals(FatbeeKillSwitch.State.ALWAYS_ON, FatbeeKillSwitch.of(alwaysOn = true, lockdown = false))
        assertEquals(FatbeeKillSwitch.State.OFF, FatbeeKillSwitch.of(alwaysOn = false, lockdown = false))
    }

    private fun decide(
        on: Boolean = true, loggedIn: Boolean = true, hasLine: Boolean = true, hasPermission: Boolean = true,
        running: Boolean = false, usable: Boolean = true,
    ) = FatbeeAutoStart.decide(on, loggedIn, hasLine, hasPermission, running, usable)

    @Test
    fun autoStartNeedsEverything() {
        assertEquals(Verdict.START, decide())
        assertEquals(Verdict.OFF, decide(on = false))
        assertEquals(Verdict.NOT_LOGGED_IN, decide(loggedIn = false))
        assertEquals(Verdict.NO_LINE, decide(hasLine = false))
        assertEquals(Verdict.NO_PERMISSION, decide(hasPermission = false), "没允许过就不连，也不突然弹询问框")
        assertEquals(Verdict.ALREADY_RUNNING, decide(running = true), "已经连着就不重复连")
        assertEquals(Verdict.NO_SERVICE, decide(usable = false))
    }

    @Test
    fun usableService() {
        val now = 1_800_000_000L
        fun info(expiredAt: Long?, used: Long, total: Long) = SubscribeInfo(
            subscribeUrl = "", email = "", planName = null, upload = 0, download = used, total = total,
            expiredAt = expiredAt, resetDay = null, trial = false, planId = 1, addons = null,
        )
        assertTrue(FatbeeAutoStart.usable(null, now))
        // 开机、打开 App、系统自己拉起来：三处都先看手上的信息，不能用就不连（连上了整部手机会没网）
        val source = java.io.File("src/main/java/com/v2ray/ang/fatbee/FatbeeAutoStart.kt").readText()
        assertEquals(2, Regex("usable = usable\\(FatbeeSession.lastInfo\\(\\)").findAll(source).count())
        assertFalse("usable = true" in source)
        assertEquals(
            FatbeeAutoStart.Verdict.NO_SERVICE,
            FatbeeAutoStart.decide(on = true, loggedIn = true, hasLine = true, hasPermission = true, running = false, usable = false),
        )
        assertTrue(FatbeeAutoStart.usable(info(now + 60, 5, 10), now))
        assertFalse(FatbeeAutoStart.usable(info(now, 5, 10), now), "到期")
        assertFalse(FatbeeAutoStart.usable(info(now + 60, 10, 10), now), "流量用完")
        assertTrue(FatbeeAutoStart.usable(info(null, 5, 10), now), "流量包会员没有到期日")
    }
}
