package com.v2ray.ang.fatbee

import com.google.gson.JsonParser
import com.v2ray.ang.fatbee.FatbeeLang.Lang
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** 登录页“前往官网注册”两行：后台没这一项、写一半、写错时怎么办 */
class FatbeeSiteLinkTest {

    private val site = "https://fatbeecloud.com"
    private val zh = FatbeeSiteLink(null, "www.fatbeecloud.com", "https://fatbeecloud.com/zh/")
    private val en = zh.copy(url = "https://fatbeecloud.com/")

    private fun of(signup: String?, lang: Lang = Lang.ZH_CN) =
        FatbeeSiteLink.of(JsonParser.parseString(if (signup == null) """{"tos_url":null}""" else """{"app_signup":$signup}""").asJsonObject, lang, site)

    @Test
    fun builtInWhenPanelSaysNothing() {
        assertEquals(zh, FatbeeSiteLink.of(null, Lang.ZH_CN, site), "没网")
        assertEquals(zh, FatbeeSiteLink.of(null, Lang.ZH_TW, site))
        assertEquals(en, FatbeeSiteLink.of(null, Lang.EN, "$site/"))
        listOf(
            null, "null", "[]", "{}", "\"\"", "1", """{"show":true,"text_zh":"","text_en":" ","label":"","url_zh":"","url_en":""}""",
            """{"show":null,"text_zh":null,"label":[],"url_zh":{}}""", """{"text_zh":5,"label":true,"url_zh":1,"note_zh":0}""",
            """{"url":"https://go.fatbeecloud.com/"}""",
        ).forEach { assertEquals(zh, of(it), "$it") }
        assertNull(FatbeeSiteLink.of(null, Lang.ZH_CN, ""), "没配官网的版本")
    }

    @Test
    fun hiddenOnlyByRealFalse() {
        assertNull(of("""{"show":false,"text_zh":"去注册"}"""))
        listOf("0", "\"0\"", "\"false\"", "null", "[]", "true").forEach { assertEquals("去注册", of("""{"show":$it,"text_zh":"去注册"}""")!!.text, it) }
    }

    @Test
    fun eachPartFallsBackAlone() {
        val s = """{"show":true,"text_zh":"去官网","text_en":"Join","label":"","url_zh":"https://go.fatbeecloud.com/a?b=1","url_en":"http://fatbeecloud.com/"}"""
        assertEquals(FatbeeSiteLink("去官网", zh.label, "https://go.fatbeecloud.com/a?b=1"), of(s))
        assertEquals(of(s), of(s, Lang.ZH_TW), "繁体用中文那一格")
        assertEquals(en.copy(text = "Join"), of(s, Lang.EN))
        assertNull(of("""{"text_zh":"去官网"}""", Lang.EN)!!.text, "英文没写：用内置英文，不显示中文")
        assertEquals("fatbeecloud.com", of("""{"label":"fatbeecloud.com"}""")!!.label)
    }

    private fun url(text: String) = FatbeeSiteLink.safeUrl(text, site)

    @Test
    fun onlyOurHttpsAddress() {
        listOf("https://fatbeecloud.com/", "https://WWW.FatBeeCloud.com/zh/", "https://fatbeecloud.com/zh/?a=b&c=%20#buy").forEach { assertEquals(it.replace("WWW.FatBeeCloud", "www.fatbeecloud"), url(it)) }
        assertEquals("https://a.b.fatbeecloud.com/", url("https://a.b.fatbeecloud.com:443"))
        listOf(
            "", "http://fatbeecloud.com", "https://evilfatbeecloud.com", "https://fatbeecloud.com.evil.com", "https://fatbeecloud.com@evil.com",
            "https://evil.com#@fatbeecloud.com", "https://evil.com/.fatbeecloud.com", "https://user:pw@fatbeecloud.com", "https://@fatbeecloud.com",
            "javascript:alert(1)", "intent://fatbeecloud.com", "fatbeecloud.com", "//fatbeecloud.com", "https:fatbeecloud.com", "https:///fatbeecloud.com",
            "https://fatbeecloud.com:8443/", "https://fatbeecloud.com:/", "https://fatbeecloud.com./", "https://fat_bee.fatbeecloud.com/", "https://%66atbeecloud.com/",
            "https://evil.com\\.fatbeecloud.com/", "https://fatbeecloud.com/a\\b", "https://fatbeecloud.com/a b", " https://fatbeecloud.com/", "https://fatbeecloud.com/\n",
            "https://fatbeecloud.com/注册", "https://ｆatbeecloud.com/",
        ).forEach { assertNull(url(it), it) }
    }

    @Test
    fun longestAddress() {
        val base = "https://fatbeecloud.com/"
        assertEquals(200, url(base.padEnd(200, 'a'))!!.length)
        assertNull(url(base.padEnd(201, 'a')))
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
        assertEquals("a b", FatbeeSiteLink.plain("\uFEFFa\u200Bb\u2028"))
        assertNull(FatbeeSiteLink.plain(" \n\u200B "))
        assertEquals("字".repeat(40), FatbeeSiteLink.plain("字".repeat(60)))
        // 一个表情算一个字，不切成两半；拼表情的连接符要留着
        val family = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67"
        listOf("🐝", family, "👍🏽", "🇨🇦", "❤️").forEach {
            assertEquals(it, FatbeeSiteLink.plain(it))
            assertEquals(it.repeat(40), FatbeeSiteLink.plain(it.repeat(41)), it)
        }
    }
}
