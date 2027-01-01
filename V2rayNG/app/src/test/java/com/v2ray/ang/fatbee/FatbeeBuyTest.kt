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

import com.google.gson.JsonParser
import com.v2ray.ang.fatbee.FatbeeLang.Lang
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/** “前往官网购买”：打开哪里、写什么；App 里不能再有下单、付款的接口 */
class FatbeeBuyTest {

    private val site = "https://fatbeecloud.com"
    private fun data(buy: String?) = JsonParser.parseString(if (buy == null) "{}" else """{"app_buy":$buy}""").asJsonObject

    @Test
    fun builtIn() {
        (listOf(null) + listOf(null, "null", "[]", "{}", "1", """{"text_zh":" ","text_en":"","url_zh":"","url_en":null}""").map(::data)).forEach {
            assertEquals("https://fatbeecloud.com/zh/#buy", FatbeeBuy.url(it, Lang.ZH_CN, site))
            assertEquals("https://fatbeecloud.com/zh/#buy", FatbeeBuy.url(it, Lang.ZH_TW, site))
            assertEquals("https://fatbeecloud.com/#buy", FatbeeBuy.url(it, Lang.EN, "$site/"))
            Lang.entries.forEach { lang -> assertNull(FatbeeBuy.text(it, lang)) }
        }
    }

    @Test
    fun panelCanChangeEachPart() {
        val d = data("""{"text_zh":"去官网选套餐","text_en":"","url_zh":"https://www.fatbeecloud.com/zh/plans#a","url_en":"http://fatbeecloud.com/x"}""")
        assertEquals("去官网选套餐", FatbeeBuy.text(d, Lang.ZH_CN))
        assertEquals("去官网选套餐", FatbeeBuy.text(d, Lang.ZH_TW))
        assertNull(FatbeeBuy.text(d, Lang.EN))
        assertNull(FatbeeBuy.text(data("""{"text_zh":12}"""), Lang.ZH_CN), "类型不对：用内置的")
        assertEquals("https://www.fatbeecloud.com/zh/plans#a", FatbeeBuy.url(d, Lang.ZH_CN, site))
        assertEquals("https://fatbeecloud.com/#buy", FatbeeBuy.url(d, Lang.EN, site), "不是 https：用内置的")
        assertEquals("https://fatbeecloud.com/zh/#buy", FatbeeBuy.url(data("""{"url_zh":"https://fatbeecloud.com.evil.com/"}"""), Lang.ZH_CN, site))
    }

    /** 内置的字照站长 2027-01-01 定的，一字不改；都算“长按钮”，到期提示里自己占一行 */
    @Test
    fun builtInWords() {
        mapOf("values-zh-rCN" to "套餐请前往官网购买", "values-zh-rTW" to "套餐請前往官網購買", "values" to "Buy plans on our website").forEach { (dir, words) ->
            assertTrue("<string name=\"fatbee_buy\">$words</string>" in File("src/main/res/$dir/strings_fatbee.xml").readText(), dir)
            assertTrue(com.v2ray.ang.fatbee.ui.isLongButton(words), words)
        }
        assertTrue(!com.v2ray.ang.fatbee.ui.isLongButton("去官网"))
    }

    /** 源代码里不许再出现下单、结账、注册的接口 */
    @Test
    fun noPurchaseOrSignupCalls() {
        val banned = listOf("/wallet/", "/user/order/", "/plan/fetch", "getPaymentMethod", "/checkout", "/passport/auth/register", "/passport/comm/sendEmailVerify", "/coupon/")
        val files = File("src/main/java/com/v2ray/ang").walk().filter { it.extension == "kt" }.toList()
        assertTrue(files.size > 100)
        files.forEach { f -> val text = f.readText(); banned.forEach { assertTrue(it !in text, "${f.name}: $it") } }
    }
}
