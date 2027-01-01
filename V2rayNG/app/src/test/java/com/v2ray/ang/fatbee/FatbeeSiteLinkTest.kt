package com.v2ray.ang.fatbee

import com.google.gson.JsonParser
import com.v2ray.ang.fatbee.FatbeeLang.Lang
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** 登录页“前往官网注册”两行：后台没这一项、写一半、写错时怎么办 */
class FatbeeSiteLinkTest {

    private val site = "https://fatbeecloud.com"
    private val builtIn = FatbeeSiteLink(null, "www.fatbeecloud.com", "https://www.fatbeecloud.com")

    private fun of(signup: String?, lang: Lang = Lang.ZH_CN) =
        FatbeeSiteLink.of(JsonParser.parseString(if (signup == null) """{"tos_url":null}""" else """{"app_signup":$signup}""").asJsonObject, lang, site)

    @Test
    fun builtInWhenPanelSaysNothing() {
        assertEquals(builtIn, FatbeeSiteLink.of(null, Lang.ZH_CN, site), "没网")
        listOf(null, "null", "[]", "{}", "\"\"", "1", """{"show":true,"text_zh":"","text_en":" ","label":"","url":""}""", """{"show":null,"text_zh":null,"label":[],"url":{}}""")
            .forEach { assertEquals(builtIn, of(it), "$it") }
        assertNull(FatbeeSiteLink.of(null, Lang.ZH_CN, ""), "没配官网的版本")
    }

    @Test
    fun hiddenOnlyWhenPanelSaysSo() {
        listOf("false", "0", "\"0\"", "\"false\"").forEach { assertNull(of("""{"show":$it,"text_zh":"去注册"}"""), it) }
    }

    @Test
    fun eachPartFallsBackAlone() {
        val s = """{"show":true,"text_zh":"去官网","text_en":"Join","label":"","url":"https://go.fatbeecloud.com/a?b=1"}"""
        assertEquals(FatbeeSiteLink("去官网", builtIn.label, "https://go.fatbeecloud.com/a?b=1"), of(s))
        assertEquals("去官网", of(s, Lang.ZH_TW)!!.text)
        assertEquals("Join", of(s, Lang.EN)!!.text)
        assertNull(of("""{"text_zh":"去官网"}""", Lang.EN)!!.text, "英文没写：用内置英文，不显示中文")
        assertEquals("fatbeecloud.com", of("""{"label":"fatbeecloud.com"}""")!!.label)
    }

    @Test
    fun onlyOurHttpsAddress() {
        listOf("https://fatbeecloud.com/", "https://WWW.FatBeeCloud.com/zh/").forEach {
            assertEquals(it.lowercase(), of("""{"url":"$it"}""")!!.url)
        }
        listOf(
            "http://fatbeecloud.com", "https://evilfatbeecloud.com", "https://fatbeecloud.com.evil.com", "https://fatbeecloud.com@evil.com",
            "https://evil.com#@fatbeecloud.com", "https://user:pw@fatbeecloud.com", "javascript:alert(1)", "intent://fatbeecloud.com", "fatbeecloud.com", "//fatbeecloud.com",
        ).forEach { assertEquals(builtIn.url, of("""{"url":"$it"}""")!!.url, it) }
    }

    @Test
    fun noteBelow() {
        val s = """{"note_zh":"说明","note_en":""}"""
        assertEquals("说明", of(s)!!.note)
        assertEquals("说明", of(s, Lang.ZH_TW)!!.note)
        assertNull(of(s, Lang.EN)!!.note)
        assertEquals(80, of("""{"note_zh":"${"长".repeat(90)}"}""")!!.note!!.length)
    }

    @Test
    fun plainShortText() {
        assertEquals("a b <b>c</b>", FatbeeSiteLink.plain(" a\n\tb <b>c</b>\u202E "))
        assertEquals("字".repeat(40), FatbeeSiteLink.plain("字".repeat(60)))
        assertEquals("🐝".repeat(40), FatbeeSiteLink.plain("🐝".repeat(41)))
    }
}
