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

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * 站长在后台写的 Markdown → 一段段带格式的文字（“今日促销/公告”用）。
 * 只认常用的几样：标题、段落、列表（有序 / 无序）、引用、代码、分隔线、粗体、斜体、删除线、链接。
 * 不跑任何网页代码：原样写进去的 HTML 当普通文字显示；图片只显示说明文字；
 * 链接只有 https 的能点（点了用浏览器打开），别的（http、javascript: 之类）只显示文字。
 * 单个换行照样换行（站长写中文时按回车就是想换行）。
 */
object FatbeeMarkdown {

    data class Span(
        val text: String,
        val bold: Boolean = false,
        val italic: Boolean = false,
        val code: Boolean = false,
        val strike: Boolean = false,
        /** 能点的链接（一定是 https）；不能点的是 null */
        val link: String? = null,
    )

    sealed interface Block {
        data class Heading(val level: Int, val spans: List<Span>) : Block
        data class Paragraph(val spans: List<Span>) : Block
        /** marker：“•” 或 “3.”；depth：缩进层数（0 起） */
        data class Item(val marker: String, val depth: Int, val spans: List<Span>) : Block
        data class Quote(val spans: List<Span>) : Block
        data class Code(val text: String) : Block
        data object Rule : Block
    }

    private const val MAX_CHARS = 20_000
    private val ESCAPABLE = "\\`*_{}[]()#+-.!~>|<\"'".toSet()
    private val HEADING = Regex("^ {0,3}(#{1,6})(?:[ \\t]+(.*))?$")
    private val BULLET = Regex("^([ \\t]*)[-*+][ \\t]+(.*)$")
    private val ORDERED = Regex("^([ \\t]*)(\\d{1,9})[.)][ \\t]+(.*)$")
    private val QUOTE = Regex("^ {0,3}>[ \\t]?(.*)$")
    private val FENCE = Regex("^ {0,3}(```+|~~~+)")

    fun parse(markdown: String): List<Block> {
        val lines = markdown.take(MAX_CHARS).replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val blocks = mutableListOf<Block>()
        val para = mutableListOf<String>()
        val quote = mutableListOf<String>()
        fun flushPara() {
            if (para.isNotEmpty()) blocks += Block.Paragraph(inline(para.joinToString("\n")))
            para.clear()
        }
        fun flushQuote() {
            if (quote.isNotEmpty()) blocks += Block.Quote(inline(quote.joinToString("\n").trim()))
            quote.clear()
        }
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val fence = FENCE.find(line)
            if (fence != null) {
                flushPara(); flushQuote()
                val mark = fence.groupValues[1]
                val body = mutableListOf<String>()
                i++
                while (i < lines.size && !lines[i].trimStart().startsWith(mark)) body += lines[i++]
                blocks += Block.Code(body.joinToString("\n"))
                i++   // 跳过结尾的 ```（没写结尾就到全文末尾）
                continue
            }
            val q = QUOTE.find(line)
            if (q != null) {
                flushPara()
                quote += q.groupValues[1]
                i++
                continue
            }
            flushQuote()
            when {
                line.isBlank() -> flushPara()
                isRule(line) -> { flushPara(); blocks += Block.Rule }
                HEADING.matches(line) -> {
                    flushPara()
                    val m = HEADING.find(line)!!
                    blocks += Block.Heading(m.groupValues[1].length, inline(headingText(m.groupValues[2])))
                }
                BULLET.matches(line) -> {
                    flushPara()
                    val m = BULLET.find(line)!!
                    blocks += Block.Item("•", depth(m.groupValues[1]), inline(m.groupValues[2].trim()))
                }
                ORDERED.matches(line) -> {
                    flushPara()
                    val m = ORDERED.find(line)!!
                    val number = m.groupValues[2].trimStart('0').ifEmpty { "0" }
                    blocks += Block.Item("$number.", depth(m.groupValues[1]), inline(m.groupValues[3].trim()))
                }
                else -> para += line.trim()
            }
            i++
        }
        flushPara(); flushQuote()
        return blocks
    }

    /** 两个空格或一个 Tab 算一层缩进，最多三层 */
    /**
     * 分隔线：最多 3 个空格开头，然后是同一个 - * _ 至少 3 个，中间可以夹空格。
     * 不用正则：Java 的正则在一长串 *** 上会一层层递归，把栈撑爆（单元测试测出来的）。
     */
    private fun isRule(line: String): Boolean {
        var i = 0
        while (i < 3 && i < line.length && line[i] == ' ') i++
        val mark = line.getOrNull(i) ?: return false
        if (mark != '-' && mark != '*' && mark != '_') return false
        var count = 0
        for (j in i until line.length) {
            when (line[j]) {
                mark -> count++
                ' ', '\t' -> {}
                else -> return false
            }
        }
        return count >= 3
    }

    /** 标题文字：去掉结尾那串 ###（前面要有空格，或者整行只剩 #）。不用正则回溯，长行也快。 */
    private fun headingText(raw: String): String {
        val t = raw.trimEnd(' ', '\t')
        val cut = t.trimEnd('#')
        return if (cut.isEmpty() || cut.last() == ' ' || cut.last() == '\t') cut.trim() else t.trim()
    }

    private fun depth(indent: String): Int = (indent.replace("\t", "  ").length / 2).coerceAtMost(3)

    /** 一段文字里的粗体、斜体、代码、链接…… */
    fun inline(text: String): List<Span> = merge(inline(text, Span(""), 0))

    private const val MAX_DEPTH = 16

    private fun inline(text: String, style: Span, level: Int): List<Span> {
        // 套得太深（故意写的怪文字）：后面的当普通文字
        if (level > MAX_DEPTH) return listOf(style.copy(text = decodeEntities(text)))
        val out = mutableListOf<Span>()
        val buf = StringBuilder()
        fun flush() {
            if (buf.isNotEmpty()) out += style.copy(text = decodeEntities(buf.toString()))
            buf.clear()
        }
        var i = 0
        while (i < text.length) {
            val c = text[i]
            // 反斜杠转义：\* 就是星号本身
            if (c == '\\' && i + 1 < text.length && text[i + 1] in ESCAPABLE) {
                buf.append(text[i + 1]); i += 2; continue
            }
            // 行内代码 `x`：里面什么都不解析
            if (c == '`') {
                val run = text.substring(i).takeWhile { it == '`' }.length
                val end = text.indexOf("`".repeat(run), i + run)
                if (end >= 0) {
                    flush()
                    out += style.copy(text = text.substring(i + run, end).trim(), code = true, link = null)
                    i = end + run; continue
                }
            }
            // 图片 ![说明](地址)：只显示说明文字
            if (c == '!' && text.startsWith("![", i)) {
                val link = linkAt(text, i + 1)
                if (link != null) {
                    flush()
                    out += inline(link.label, style, level + 1)
                    i = link.end; continue
                }
            }
            // 链接 [文字](地址)
            if (c == '[') {
                val link = linkAt(text, i)
                if (link != null) {
                    flush()
                    val url = safeLink(link.url)
                    out += inline(link.label.ifBlank { link.url }, style.copy(link = url ?: style.link), level + 1)
                    i = link.end; continue
                }
            }
            // <https://…> 自动链接
            if (c == '<') {
                val end = text.indexOf('>', i + 1)
                if (end > i) {
                    val inner = text.substring(i + 1, end)
                    val url = safeLink(inner)
                    if (url != null && inner.none { it.isWhitespace() }) {
                        flush()
                        out += style.copy(text = inner, link = url)
                        i = end + 1; continue
                    }
                }
            }
            // 正文里直接写的 https://… 地址（写在引号里、等号后面的不算，那是原样写的 HTML）
            if ((c == 'h' || c == 'H') && text.regionMatches(i, "https://", 0, 8, ignoreCase = true) &&
                (i == 0 || !(text[i - 1].isLetterOrDigit() || text[i - 1] in "\"'=/")) && style.link == null
            ) {
                var end = i
                while (end < text.length && !text[end].isWhitespace() && text[end] !in "<>\"'`（）【】「」，。；！？、") end++
                // 句尾的标点不算地址
                while (end > i + 8 && text[end - 1] in ".,;:!?)]}*_~") end--
                val raw = text.substring(i, end)
                val url = safeLink(raw)
                if (url != null) {
                    flush()
                    out += style.copy(text = raw, link = url)
                    i = end; continue
                }
            }
            // **粗体** __粗体__ ~~删除线~~
            val pair = when {
                text.startsWith("**", i) -> "**"
                text.startsWith("__", i) -> "__"
                text.startsWith("~~", i) -> "~~"
                else -> null
            }
            if (pair != null) {
                var end = text.indexOf(pair, i + 2)
                // ***斜体加粗***：结尾是三个星号时，粗体的结尾取后两个
                while (end > 0 && end + 2 < text.length && text[end + 2] == pair[0]) end++
                if (end > i + 2 && !text[i + 2].isWhitespace() && !text[end - 1].isWhitespace() &&
                    (pair != "__" || (i == 0 || !text[i - 1].isLetterOrDigit()))
                ) {
                    flush()
                    val inner = text.substring(i + 2, end)
                    out += inline(inner, if (pair == "~~") style.copy(strike = true) else style.copy(bold = true), level + 1)
                    i = end + 2; continue
                }
            }
            // *斜体* _斜体_（下划线要在词的边上，免得 snake_case 变斜体）
            if ((c == '*' || c == '_') && i + 1 < text.length && !text[i + 1].isWhitespace() && text[i + 1] != c &&
                (c == '*' || i == 0 || !text[i - 1].isLetterOrDigit())
            ) {
                var end = i + 1
                var found = -1
                while (end < text.length) {
                    end = text.indexOf(c, end)
                    if (end < 0) break
                    val doubled = end + 1 < text.length && text[end + 1] == c
                    val okEnd = !text[end - 1].isWhitespace() &&
                        (c == '*' || end + 1 >= text.length || !text[end + 1].isLetterOrDigit())
                    if (!doubled && okEnd) { found = end; break }
                    end += if (doubled) 2 else 1
                }
                if (found > i + 1) {
                    flush()
                    out += inline(text.substring(i + 1, found), style.copy(italic = true), level + 1)
                    i = found + 1; continue
                }
            }
            buf.append(c)
            i++
        }
        flush()
        return out
    }

    private data class LinkParts(val label: String, val url: String, val end: Int)

    /** text[start] 是 '['：找配对的 ']' 和紧跟的 '(地址 "标题")'。不是链接就返回 null */
    private fun linkAt(text: String, start: Int): LinkParts? {
        var depth = 0
        var close = -1
        var i = start
        while (i < text.length) {
            when (text[i]) {
                '\\' -> i++
                '[' -> depth++
                ']' -> { depth--; if (depth == 0) { close = i; break } }
                '\n' -> if (i > start && text[i - 1] == '\n') return null
            }
            i++
        }
        if (close < 0 || close + 1 >= text.length || text[close + 1] != '(') return null
        var paren = 0
        var end = -1
        i = close + 1
        while (i < text.length) {
            when (text[i]) {
                '\\' -> i++
                '(' -> paren++
                ')' -> { paren--; if (paren == 0) { end = i; break } }
                '\n' -> return null
            }
            i++
        }
        if (end < 0) return null
        var url = text.substring(close + 2, end).trim()
        // 去掉可选的标题：(https://a.b "标题")
        Regex("^(\\S+)[ \\t]+([\"'(]).*[\"')]$").find(url)?.let { url = it.groupValues[1] }
        url = url.removePrefix("<").removeSuffix(">")
        return LinkParts(text.substring(start + 1, close), url, end + 1)
    }

    /** 只有像样的 https 地址才能点；别的一律 null（只显示文字） */
    fun safeLink(url: String?): String? {
        val u = url?.trim() ?: return null
        if (u.length > 2000 || !u.regionMatches(0, "https://", 0, 8, ignoreCase = true)) return null
        if (u.any { it.isWhitespace() || it.isISOControl() || it == '"' || it == '<' || it == '>' || it == '\\' }) return null
        val parsed = u.toHttpUrlOrNull() ?: return null
        if (!parsed.isHttps || parsed.host.isBlank() || parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return null
        return u
    }

    private fun decodeEntities(s: String): String {
        if ('&' !in s) return s
        return s.replace("&nbsp;", "\u00A0").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'").replace("&amp;", "&")
    }

    /** 相邻、格式一样的几段并成一段 */
    private fun merge(spans: List<Span>): List<Span> {
        val out = mutableListOf<Span>()
        for (s in spans) {
            if (s.text.isEmpty()) continue
            val last = out.lastOrNull()
            if (last != null && last.copy(text = "") == s.copy(text = "")) out[out.size - 1] = last.copy(text = last.text + s.text)
            else out += s
        }
        return out
    }

    /** 列表、通知等只需要一行字的地方：把格式去掉 */
    fun plainText(markdown: String): String =
        parse(markdown).joinToString("\n") { b ->
            when (b) {
                is Block.Heading -> b.spans.joinToString("") { it.text }
                is Block.Paragraph -> b.spans.joinToString("") { it.text }
                is Block.Item -> b.marker + " " + b.spans.joinToString("") { it.text }
                is Block.Quote -> b.spans.joinToString("") { it.text }
                is Block.Code -> b.text
                Block.Rule -> ""
            }
        }.trim()
}
