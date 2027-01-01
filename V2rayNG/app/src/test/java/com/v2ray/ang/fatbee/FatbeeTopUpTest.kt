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
import com.v2ray.ang.fatbee.FatbeeTopUp.Words
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** “充值”页：字、按钮打开哪里；后台写错的一项不影响别的 */
class FatbeeTopUpTest {

    private val site = "https://fatbeecloud.com"
    private val panel = "https://panel.fatbeecloud.com"
    private val zhUrl = "https://panel.fatbeecloud.com/?lang=zh#/?topup=1"
    private val enUrl = "https://panel.fatbeecloud.com/?lang=en#/?topup=1"

    private fun data(topUp: String?) = JsonParser.parseString(if (topUp == null) "{}" else """{"app_topup":$topUp}""").asJsonObject
    private fun url(topUp: String?, lang: Lang) = FatbeeTopUp.url(data(topUp), lang, site, panel)

    private fun assertBuiltIn(topUp: String?) {
        Lang.entries.forEach { lang ->
            assertEquals(Words(), FatbeeTopUp.words(data(topUp), lang), "$topUp $lang")
            assertEquals(if (lang == Lang.EN) enUrl else zhUrl, url(topUp, lang), "$topUp $lang")
        }
    }

    @Test
    fun builtInWhenPanelSaysNothing() {
        assertEquals(Words(), FatbeeTopUp.words(null, Lang.ZH_CN), "没网")
        assertEquals(zhUrl, FatbeeTopUp.url(null, Lang.ZH_TW, site, "$panel/"))
        listOf(null, "null", "[]", "{}", "\"\"", "1", "true").forEach(::assertBuiltIn)
    }

    private fun every(value: String) =
        listOf("title", "text", "button", "url").flatMap { listOf("${it}_zh", "${it}_en") }.joinToString(",", "{", "}") { "\"$it\":$value" }

    @Test
    fun emptyOrWrongType() =
        listOf("\"\"", "\"  \"", "\"\\n\"", "null", "0", "12", "true", "false", "[]", "[\"a\"]", "{}", "{\"zh\":\"a\"}").forEach { assertBuiltIn(every(it)) }

    @Test
    fun tooLong() {
        val ok = "字".repeat(200)
        assertEquals(Words(ok, ok, ok), FatbeeTopUp.words(data(every("\"$ok\"")), Lang.ZH_CN), "正好 200 字")
        assertBuiltIn(every("\"${ok}多\""))
        val base = "https://fatbeecloud.com/"
        val long = base + "a".repeat(200 - base.length)
        assertEquals(long, url("""{"url_zh":"$long"}""", Lang.ZH_CN))
        assertEquals(zhUrl, url("""{"url_zh":"${long}a"}""", Lang.ZH_CN))
    }

    @Test
    fun onlyOurHttpsAddress() {
        listOf(
            "http://panel.fatbeecloud.com/", "https://fatbeecloud.com.evil.com/", "https://evilfatbeecloud.com/", "https://user:pw@fatbeecloud.com/",
            "https://fatbeecloud.com:8443/", "javascript:alert(1)", "intent://fatbeecloud.com", "//fatbeecloud.com", "fatbeecloud.com", "充值",
        ).forEach { bad ->
            assertEquals(zhUrl, url("""{"url_zh":"$bad"}""", Lang.ZH_CN), bad)
            assertEquals(enUrl, url("""{"url_en":"$bad"}""", Lang.EN), bad)
        }
    }

    /** “#/?topup=1”一个字都不能变：少了、转了码，官网就打不开充值 */
    @Test
    fun hashPartIsKept() {
        listOf(zhUrl, enUrl, "https://fatbeecloud.com/zh/?a=1&b=2#/?topup=1&x=%20").forEach {
            assertEquals(it, url("""{"url_zh":"$it"}""", Lang.ZH_TW))
        }
    }

    @Test
    fun eachPartFallsBackAlone() {
        val d = """{"title_zh":"充值中心","title_en":5,"text_zh":"","text_en":"Go to our site","button_zh":"去充值","url_zh":"https://go.fatbeecloud.com/t","url_en":""}"""
        assertEquals(Words("充值中心", null, "去充值"), FatbeeTopUp.words(data(d), Lang.ZH_CN))
        assertEquals(Words("充值中心", null, "去充值"), FatbeeTopUp.words(data(d), Lang.ZH_TW), "繁体用中文那份")
        assertEquals(Words(null, "Go to our site", null), FatbeeTopUp.words(data(d), Lang.EN), "英文没写：用内置英文，不显示中文")
        assertEquals("https://go.fatbeecloud.com/t", url(d, Lang.ZH_CN))
        assertEquals(enUrl, url(d, Lang.EN))
    }

    /** 内置的字照站长定的标准，一字不改 */
    @Test
    fun builtInWords() {
        mapOf(
            "values-zh-rCN" to listOf("充值", "充值请去官网", "前往官网充值"),
            "values-zh-rTW" to listOf("充值", "充值請去官網", "前往官網充值"),
            "values" to listOf("Top up", "Please top up on our website", "Top up on our website"),
        ).forEach { (dir, words) ->
            val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/$dir/strings_fatbee.xml")).getElementsByTagName("string")
            val all = (0 until nodes.length).map { nodes.item(it) as Element }.associate { it.getAttribute("name") to it.textContent }
            assertEquals(words, listOf("fatbee_topup", "fatbee_topup_text", "fatbee_topup_button").map { all[it] }, dir)
        }
    }

    /** 网址里不带会员信息；这一页别的软件打不开 */
    @Test
    fun carriesNothingAboutTheMember() {
        val source = File("src/main/java/com/v2ray/ang/fatbee/FatbeeTopUp.kt").readText()
        listOf("authData", "FatbeeSession", "getQuickLoginUrl").forEach { assertFalse(it in source, it) }
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/AndroidManifest.xml")).getElementsByTagName("activity")
        val page = (0 until nodes.length).map { nodes.item(it) as Element }.single { it.getAttribute("android:name") == ".fatbee.TopUpActivity" }
        assertEquals("false", page.getAttribute("android:exported"))
        assertNull(page.getElementsByTagName("intent-filter").item(0))
        assertTrue(source.contains("FatbeeSiteLink.open("))
    }
}
