/*
 * FatBeeProxy — Copyright (C) 2026 FatBeeCloud
 * https://github.com/Fatbeecloud/FatBeeProxy
 *
 * This file is part of FatBeeProxy, which is based on v2rayNG (https://github.com/2dust/v2rayNG).
 * Licensed under the GNU General Public License v3.0 with additional terms under Section 7
 * (see LICENSE and ADDITIONAL_TERMS.md).
 */
package com.v2ray.ang.fatbee

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 调面板接口时自报的名字。面板靠它记手机型号，格式要和面板那边对得上 */
class FatbeeUserAgentTest {

    private fun model(m: String?) = FatbeeUserAgent.build("1.4.0", "14", m)

    @Test
    fun `带上版本、系统和型号`() {
        assertEquals("FatbeeVPN-Android/1.4.0 (Linux; Android 14; SM-S928B)", model("SM-S928B"))
        assertEquals("FatbeeVPN-Android/1.4.0 (Linux; Android 14; Pixel 8 Pro)", model(" Pixel 8 Pro "))
    }

    @Test
    fun `取不到型号就不写型号`() {
        listOf(null, "", "  ", "小米手机", "();/", "K").forEach {
            assertEquals("FatbeeVPN-Android/1.4.0 (Linux; Android 14)", model(it), "$it")
        }
        assertEquals("FatbeeVPN-Android/0 (Linux; Android 0)", FatbeeUserAgent.build(null, null, null))
    }

    @Test
    fun `怪字符换掉，太长的截断，放进请求头不会报错`() {
        assertEquals("FatbeeVPN-Android/1.4.0 (Linux; Android 14; moto g 60 s)", model("moto g(60)s"))
        assertEquals("FatbeeVPN-Android/1.4.0 (Linux; Android 14; Redmi Note 9)", model("Redmi\r\nNote; 9 手机"))
        assertEquals("FatbeeVPN-Android/1.4.0 (Linux; Android 14; ${"A".repeat(60)})", model("A".repeat(300)))
        assertTrue(FatbeeUserAgent.build("1.4.0\n", "14；", "型号\u0000X\tY").all { it in ' '..'~' })
    }
}
