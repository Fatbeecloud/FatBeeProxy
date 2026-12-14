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

import com.v2ray.ang.fatbee.FatbeeMarkdown.Block
import com.v2ray.ang.fatbee.FatbeeMarkdown.Span
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FatbeeMarkdownTest {

    private fun text(spans: List<Span>) = spans.joinToString("") { it.text }
    private fun links(markdown: String) = FatbeeMarkdown.parse(markdown).flatMap { b ->
        when (b) {
            is Block.Heading -> b.spans
            is Block.Paragraph -> b.spans
            is Block.Item -> b.spans
            is Block.Quote -> b.spans
            else -> emptyList()
        }
    }.filter { it.link != null }

    @Test
    fun theSampleFromTheApiDoc() {
        val blocks = FatbeeMarkdown.parse("**本周末下单 8 折**\n\n- 在购买页填促销码\n- 周日 23:59 截止")
        assertEquals(3, blocks.size)
        val p = blocks[0] as Block.Paragraph
        assertEquals(listOf(Span("本周末下单 8 折", bold = true)), p.spans)
        assertEquals(Block.Item("•", 0, listOf(Span("在购买页填促销码"))), blocks[1])
        assertEquals(Block.Item("•", 0, listOf(Span("周日 23:59 截止"))), blocks[2])
    }

    @Test
    fun blockTypes() {
        val blocks = FatbeeMarkdown.parse(
            "# 大标题\n### 小标题 ###\n#没空格不算标题\n\n1. 第一\n2) 第二\n  - 里面一层\n\n> 引用一\n> 引用二\n\n---\n\n```\n**不解析** <b>\n```\n最后一段",
        )
        assertEquals(Block.Heading(1, listOf(Span("大标题"))), blocks[0])
        assertEquals(Block.Heading(3, listOf(Span("小标题"))), blocks[1])
        assertEquals(Block.Paragraph(listOf(Span("#没空格不算标题"))), blocks[2])
        assertEquals(Block.Item("1.", 0, listOf(Span("第一"))), blocks[3])
        assertEquals(Block.Item("2.", 0, listOf(Span("第二"))), blocks[4])
        assertEquals(Block.Item("•", 1, listOf(Span("里面一层"))), blocks[5])
        assertEquals(Block.Quote(listOf(Span("引用一\n引用二"))), blocks[6])
        assertEquals(Block.Rule, blocks[7])
        assertEquals(Block.Code("**不解析** <b>"), blocks[8])
        assertEquals(Block.Paragraph(listOf(Span("最后一段"))), blocks[9])
        assertEquals(10, blocks.size)
    }

    @Test
    fun singleLineBreaksStay() {
        // 跟面板一样：回车就换行
        val p = FatbeeMarkdown.parse("第一行\n第二行") .single() as Block.Paragraph
        assertEquals("第一行\n第二行", text(p.spans))
    }

    @Test
    fun inlineStyles() {
        assertEquals(
            listOf(Span("a "), Span("粗", bold = true), Span(" "), Span("斜", italic = true), Span(" "), Span("删", strike = true), Span(" "), Span("x()", code = true)),
            FatbeeMarkdown.inline("a **粗** *斜* ~~删~~ `x()`"),
        )
        assertEquals(listOf(Span("粗", bold = true)), FatbeeMarkdown.inline("__粗__"))
        assertEquals(listOf(Span("斜", italic = true)), FatbeeMarkdown.inline("_斜_"))
        assertEquals(listOf(Span("粗", bold = true), Span("又斜", bold = true, italic = true)), FatbeeMarkdown.inline("**粗*又斜***"))
        // 不成对的符号、snake_case、转义：照原样
        assertEquals("**没收尾 和 2 * 3 = 6", text(FatbeeMarkdown.inline("**没收尾 和 2 * 3 = 6")))
        assertEquals(listOf(Span("都有", bold = true, italic = true)), FatbeeMarkdown.inline("***都有***"))
        assertEquals(listOf(Span("snake_case_name")), FatbeeMarkdown.inline("snake_case_name"))
        assertEquals(listOf(Span("*不是斜体*")), FatbeeMarkdown.inline("\\*不是斜体\\*"))
        assertEquals("a & b < c", text(FatbeeMarkdown.inline("a &amp; b &lt; c")))
    }

    @Test
    fun onlyHttpsLinksAreClickable() {
        val ok = FatbeeMarkdown.inline("看 [活动页](https://fatbeecloud.com/zh/deal \"标题\") 吧")
        assertEquals(listOf(Span("看 "), Span("活动页", link = "https://fatbeecloud.com/zh/deal"), Span(" 吧")), ok)
        // http、javascript:、data:、相对地址：只显示文字，不能点
        for (bad in listOf("http://fatbeecloud.com", "javascript:alert(1)", "JAVASCRIPT:alert(1)", "data:text/html,x", "/zh/deal", "https://", "https://user:pw@evil.test/")) {
            val spans = FatbeeMarkdown.inline("[点我]($bad)")
            assertEquals("点我", text(spans), bad)
            assertTrue(spans.all { it.link == null }, bad)
        }
        assertNull(FatbeeMarkdown.safeLink("https://a b.com"))
        assertEquals("https://fatbeecloud.com", FatbeeMarkdown.safeLink(" https://fatbeecloud.com "))
    }

    @Test
    fun bareAndAngleLinks() {
        val spans = FatbeeMarkdown.inline("官网 https://fatbeecloud.com/download/android。还有<https://t.me/x>，http://no.test 不行")
        assertEquals(listOf("https://fatbeecloud.com/download/android", "https://t.me/x"), spans.mapNotNull { it.link })
        assertEquals("官网 https://fatbeecloud.com/download/android。还有https://t.me/x，http://no.test 不行", text(spans))
        // 句尾的英文标点不算地址
        assertEquals("https://a.test/x", FatbeeMarkdown.inline("see https://a.test/x.").first { it.link != null }.link)
    }

    @Test
    fun noWebCodeRuns() {
        // 原样写的 HTML 当文字显示；图片只显示说明文字，不加载
        val spans = FatbeeMarkdown.inline("<script>alert(1)</script><a href=\"https://x.test\">x</a>")
        assertEquals("<script>alert(1)</script><a href=\"https://x.test\">x</a>", text(spans))
        assertTrue(spans.all { it.link == null })
        assertEquals(listOf(Span("活动海报")), FatbeeMarkdown.inline("![活动海报](https://x.test/a.png)"))
        assertEquals(emptyList<Span>(), links("![x](javascript:alert(1))"))
        // 图片外面包链接：说明文字能点（https）
        assertEquals("https://x.test/deal", links("[![海报](https://x.test/a.png)](https://x.test/deal)").single().link)
    }

    @Test
    fun plainTextForPreviews() {
        assertEquals("本周末下单 8 折\n• 在购买页填促销码", FatbeeMarkdown.plainText("**本周末下单 8 折**\n\n- 在购买页填促销码"))
    }

    @Test
    fun headingsDropOnlyTheClosingHashes() {
        assertEquals(listOf<Block>(Block.Heading(2, listOf(Span("标题")))), FatbeeMarkdown.parse("## 标题 ##   "))
        assertEquals(listOf<Block>(Block.Heading(2, listOf(Span("C#")))), FatbeeMarkdown.parse("## C#"))
        assertEquals(listOf<Block>(Block.Heading(1, emptyList())), FatbeeMarkdown.parse("# ###"))
        assertEquals(listOf<Block>(Block.Heading(1, emptyList())), FatbeeMarkdown.parse("#"))
        assertTrue(FatbeeMarkdown.parse("####### 七个不算").none { it is Block.Heading })
    }

    @Test
    fun rulesNeedThreeOfTheSameMark() {
        assertEquals(listOf<Block>(Block.Rule), FatbeeMarkdown.parse("   * * *  "))
        assertEquals(listOf<Block>(Block.Rule), FatbeeMarkdown.parse("___"))
        assertTrue(FatbeeMarkdown.parse("--").none { it == Block.Rule })
        assertTrue(FatbeeMarkdown.parse("-*-").none { it == Block.Rule })
        assertTrue(FatbeeMarkdown.parse("    ---").none { it == Block.Rule })
        assertTrue(FatbeeMarkdown.parse("--- 不是线").none { it == Block.Rule })
    }

    @Test
    fun hugeOrWeirdInputDoesNotBreak() {
        FatbeeMarkdown.parse("[".repeat(5000) + "](" + "(".repeat(5000))
        // 一长串 *** / - - - 曾让 Java 正则递归到栈溢出；现在是普通的分隔线
        assertEquals(listOf<Block>(Block.Rule), FatbeeMarkdown.parse("*".repeat(10_000)))
        assertEquals(listOf<Block>(Block.Rule), FatbeeMarkdown.parse("- ".repeat(10_000)))
        assertEquals(listOf<Block>(Block.Rule), FatbeeMarkdown.parse("_".repeat(20_000)))
        FatbeeMarkdown.parse("a" + "*".repeat(10_000))
        FatbeeMarkdown.parse("*a ".repeat(6_000))
        FatbeeMarkdown.parse("# " + "#".repeat(10_000) + " x")
        FatbeeMarkdown.parse("> ".repeat(10_000) + "引用")
        FatbeeMarkdown.parse("```\n没有结尾的代码")
        FatbeeMarkdown.parse("")
        assertEquals(emptyList<Block>(), FatbeeMarkdown.parse("\n\n  \n"))
    }
}
