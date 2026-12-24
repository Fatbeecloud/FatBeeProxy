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

/** 一键反馈：不同意就不带诊断信息；带的也不能有邮箱、地址、密钥 */
class FatbeeDiagnosticsTest {

    @Test
    fun scrubsPrivateThings() {
        val dirty = listOf(
            "me.name+1@example.com", "https://panel.example.com/s/abc?token=1", "vless://uuid@1.2.3.4:443", "203.0.113.7", "203.0.113.7:8443",
            "2001:db8::1", "2001:db8:0:1:2:3:4:5", "node1.example.net:443", "3f2c1a9e-7b1d-4c7e-9f00-1234567890ab", "a1b2c3d4e5f6a7b8c9d0e1f2",
        )
        dirty.forEach { assertEquals("香港 *** 线", FatbeeDiagnostics.scrub("香港 $it 线"), it) }
    }

    @Test
    fun keepsUsefulThings() {
        listOf(
            "🇭🇰 香港 01 · 演示", "1.4.0 (9)", "samsung SM-S911B, Android 16, zh-Hans-CN", "US 08 (Premium)", "OK, 230 ms", "Xiaomi 23127PN0CC, Android 14, zh-CN",
            "12:30", "auto_start, auto_connect, failover, tray_speed",
        ).forEach { assertEquals(it, FatbeeDiagnostics.scrub(it)) }
    }

    @Test
    fun onlyWithConsent() {
        val d = Diagnostics(listOf("App" to "1.4.0", "香港 01" to FatbeeDiagnostics.result(86), "东京 01" to FatbeeDiagnostics.result(-1), "美国 01" to FatbeeDiagnostics.result(null)))
        assertEquals("连不上", FatbeeDiagnostics.message(" 连不上 ", null, "诊断信息"))
        assertEquals("连不上\n\n—— 诊断信息 ——\nApp: 1.4.0\n香港 01: 86 ms\n东京 01: ×\n美国 01: ×", FatbeeDiagnostics.message("连不上", d, "诊断信息"))
    }

    private class Fake(private val tickets: List<Ticket>) : TicketSource {
        val log = mutableListOf<String>()
        override fun list() = tickets
        override fun detail(id: Long) = tickets.first { it.id == id }
        override fun create(subject: String, message: String) { log += "新建 $subject $message" }
        override fun reply(id: Long, message: String) { log += "回复 $id $message" }
        override fun close(id: Long) { log += "结束 $id" }
    }

    private fun ticket(id: Long, status: Int) = Ticket(id, "s", status, 0, 0, 0)

    @Test
    fun repliesToOpenTicket() {
        val open = Fake(listOf(ticket(3, 1), ticket(5, 0)))
        FatbeeDiagnostics.send(open, "题目", "话")
        assertEquals(listOf("回复 5 话"), open.log)
        val none = Fake(listOf(ticket(3, 1)))
        FatbeeDiagnostics.send(none, "题目", "话")
        assertEquals(listOf("新建 题目 话"), none.log)
        assertTrue(none.log.isNotEmpty())
        assertFalse(none.log.any { it.startsWith("结束") })
    }
}
