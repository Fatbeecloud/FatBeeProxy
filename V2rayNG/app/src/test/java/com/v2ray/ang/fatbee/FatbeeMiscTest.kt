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
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class FatbeeMiscTest {

    // 暗号原文不写进任何文件，这里只测“错的、太短的都不算”
    @Test
    fun wrongOrShortAdminCodeIsRejected() {
        assertFalse(FatbeePrefs.isAdminCode(""))
        assertFalse(FatbeePrefs.isAdminCode("12345"))
        assertFalse(FatbeePrefs.isAdminCode("japan"))
        assertFalse(FatbeePrefs.isAdminCode("fatbeecloud"))
    }

    @Test
    fun quickLoginUrlUsesAppPanelAddress() {
        assertEquals(
            "https://panel.example.com/#/login?verify=abc&redirect=plan",
            XboardApi.rewriteQuickLoginUrl("https://app.example.com/#/login?verify=abc&redirect=plan", "https://panel.example.com/")
        )
    }

    @Test
    fun quickLoginUrlWithoutHashIsKept() {
        assertEquals("https://x.com/login", XboardApi.rewriteQuickLoginUrl("https://x.com/login", "https://panel.example.com"))
    }

    @Test
    fun quickLoginParse() {
        assertEquals(
            "https://p/#/login?verify=1&redirect=plan",
            XboardApi.parseQuickLoginUrl("""{"status":"success","data":"https://p/#/login?verify=1&redirect=plan"}""")
        )
        assertThrows<XboardException> { XboardApi.parseQuickLoginUrl("""{"status":"fail","message":"未登录","data":null}""") }
    }

    @Test
    fun fastestServerIgnoresFailedAndUntested() {
        assertEquals("b", com.v2ray.ang.fatbee.ui.pickFastest(listOf("a" to 420L, "b" to 190L, "c" to -1L, "d" to 0L)))
        assertEquals(null, com.v2ray.ang.fatbee.ui.pickFastest(listOf("a" to -1L, "b" to 0L)))
        assertEquals(null, com.v2ray.ang.fatbee.ui.pickFastest(emptyList()))
    }

    @Test
    fun firstPickPrefersPremium() {
        val lines = listOf("普线" to 50L, "专线A" to 180L, "专线B" to 120L, "专线C" to -1L)
        fun pick(vararg premium: String) = com.v2ray.ang.fatbee.ui.pickAuto(lines, premium.toSet())
        assertEquals("专线B", pick("专线A", "专线B", "专线C"), "普线再快也先用专线")
        assertEquals("普线", pick("专线C"), "专线测不通：在全部里选")
        assertEquals("普线", pick(), "没有专线")
        assertEquals(null, com.v2ray.ang.fatbee.ui.pickAuto(listOf("a" to -1L, "b" to 0L), setOf("a")), "一条都没测通：先不选")
    }

    @Test
    fun cancelCountsOnlyForTheConnectionJustStarted() {
        assertTrue(FatbeePrefs.isJustCancelled(at = 1_000, now = 1_000))
        assertTrue(FatbeePrefs.isJustCancelled(at = 1_000, now = 30_999))
        assertFalse(FatbeePrefs.isJustCancelled(at = 1_000, now = 31_000), "过了一会儿：系统自己拉起来的连接不能被挡住")
        assertFalse(FatbeePrefs.isJustCancelled(at = 0, now = 5_000), "没取消过")
        assertFalse(FatbeePrefs.isJustCancelled(at = 90_000, now = 5_000), "手机重启过")
    }

    @Test
    fun usageLeftFraction() {
        assertEquals(0.5f, com.v2ray.ang.fatbee.ui.usageLeftFraction(50, 100))
        assertEquals(0f, com.v2ray.ang.fatbee.ui.usageLeftFraction(150, 100))
        assertEquals(1f, com.v2ray.ang.fatbee.ui.usageLeftFraction(0, 100))
        assertEquals(0f, com.v2ray.ang.fatbee.ui.usageLeftFraction(10, 0))
    }

    @Test
    fun lockedServersParseAndFilter() {
        val list = XboardApi.parseLockedServers("""{"status":"success","data":[{"name":"Premium LA","type":"vless"},{"name":" ","type":"vless"},{"name":"Trial line","type":"vless"},{"name":"Premium LA","type":"vless"}]}""")
        assertEquals(listOf("Premium LA", "Trial line", "Premium LA"), list.map { it.name })
        val shown = com.v2ray.ang.fatbee.ui.lockedToShow(list, listOf("Trial line"), "")
        assertEquals(listOf("Premium LA"), shown.map { it.name })
        assertEquals(emptyList<String>(), com.v2ray.ang.fatbee.ui.lockedToShow(list, listOf("Trial line"), "tokyo").map { it.name })
        assertEquals(emptyList<LockedServer>(), XboardApi.parseLockedServers("""{"data":null}"""))
    }

    @Test
    fun relayOnlyMapsOurOwnHosts() {
        val hosts = setOf("panel.example.test", "example.test")
        assertEquals(listOf(203, 0, 113, 7), FatbeeRelay.relayFor("Panel.Example.Test", hosts, "203.0.113.7")!!.map { it.toInt() and 0xff })
        assertEquals(true, FatbeeRelay.relayFor("challenges.cloudflare.com", hosts, "203.0.113.7") == null)
        assertEquals(true, FatbeeRelay.relayFor("evil-panel.example.test.attacker.test", hosts, "203.0.113.7") == null)
        // 地址没配、写成域名、写错：都当作没有备用节点
        for (bad in listOf("", "relay.example.test", "203.0.113", "203.0.113.256", "1.2.3.4.5", "1.2.3.-4", " 1.2.3.x"))
            assertEquals(true, FatbeeRelay.parseIpv4(bad) == null)
        assertEquals("panel.example.test", FatbeeRelay.hostOf("https://PANEL.example.test/api/v1/x?y=1"))
        assertEquals(true, FatbeeRelay.hostOf("not a url") == null)
    }
}
