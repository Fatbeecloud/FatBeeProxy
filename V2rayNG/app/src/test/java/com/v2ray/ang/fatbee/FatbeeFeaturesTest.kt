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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 后台的功能开关、文字，和“什么情况下替会员自动连” */
class FatbeeFeaturesTest {

    private val sample = """{"data":{"features":{
        "auto_start":{"show":true,"default":true},"failover":{"show":false,"default":true},
        "favorites":{"show":0},"tray_speed":{"default":"1"},"坏的":"x"},
        "texts":{"auto_start.title":{"zh":"开机就连","zh_hant":"","en":" Start with phone "}}}}"""

    @Test
    fun readsPanelSettings() {
        val c = FatbeeFeatures.parse(sample)!!
        assertTrue(c.show(Feature.AUTO_START))
        assertFalse(c.show(Feature.FAILOVER))
        assertFalse(c.show(Feature.FAVORITES))
        assertTrue(c.show(Feature.TRAY_SPEED))
        assertTrue("后台没写的功能照常显示", c.show(Feature.DIAGNOSTICS))
    }

    @Test
    fun switchOrder() {
        val c = FatbeeFeatures.parse(sample)!!
        assertTrue("没动过：用后台的初始值", c.isOn(Feature.AUTO_START, null))
        assertFalse("会员关过：听会员的", c.isOn(Feature.AUTO_START, false))
        assertTrue(c.isOn(Feature.TRAY_SPEED, null))
        assertFalse("后台关掉的功能，会员开着也停", c.isOn(Feature.FAILOVER, true))
        assertFalse("后台没写：默认关", c.isOn(Feature.AUTO_CONNECT, null))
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
    fun badAnswersMeanBuiltIn() {
        listOf("", "<html>", "[]", "{}", """{"data":null}""", """{"data":[]}""").forEach { assertNull(it, FatbeeFeatures.parse(it)) }
        // PHP 的空数组是 []，当成什么都没写
        val empty = FatbeeFeatures.parse("""{"data":{"features":[],"texts":[]}}""")!!
        Feature.entries.forEach {
            assertTrue(empty.show(it))
            assertFalse(empty.isOn(it, null))
        }
    }

    @Test
    fun splitAppsPausedAndGivenBack() {
        assertEquals("后台关掉：正在用的停掉", false, FatbeeFeatures.splitStep(show = false, on = true, paused = false))
        assertNull(FatbeeFeatures.splitStep(show = false, on = false, paused = true))
        assertEquals("后台重新打开：还给会员", true, FatbeeFeatures.splitStep(show = true, on = false, paused = true))
        assertNull("会员本来就没开：不替他开", FatbeeFeatures.splitStep(show = true, on = false, paused = false))
        assertNull(FatbeeFeatures.splitStep(show = true, on = true, paused = false))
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
        assertEquals("没允许过就不连，也不突然弹询问框", Verdict.NO_PERMISSION, decide(hasPermission = false))
        assertEquals("已经连着就不重复连", Verdict.ALREADY_RUNNING, decide(running = true))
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
        assertTrue(FatbeeAutoStart.usable(info(now + 60, 5, 10), now))
        assertFalse("到期", FatbeeAutoStart.usable(info(now, 5, 10), now))
        assertFalse("流量用完", FatbeeAutoStart.usable(info(now + 60, 10, 10), now))
        assertTrue("流量包会员没有到期日", FatbeeAutoStart.usable(info(null, 5, 10), now))
    }
}
