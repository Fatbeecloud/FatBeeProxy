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

import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import com.google.gson.JsonObject
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.extension.toast
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.text.BreakIterator
import java.util.Locale

/**
 * 登录页上“前往官网注册 / 网址”那两行，和下面一句说明。App 里不能注册，这里只用浏览器打开官网。
 * 后台能改：面板公开设置（/guest/comm/config）里的
 *   app_signup = {"show":true,"text_zh":"","text_en":"","label":"","url_zh":"","url_en":"","note_zh":"","note_en":""}
 * 没有这一项、读不到：用内置的照常显示；某一项空着、写得不对就那一项用内置的；show = false 这几行都不显示。
 */
data class FatbeeSiteLink(
    /** 第一行字；null 用内置的（跟着语言） */
    val text: String?,
    /** 第二行：网址怎么写 */
    val label: String,
    /** 点了打开哪里 */
    val url: String,
    /** 下面那句说明（不能点）；null 用内置的（跟着语言） */
    val note: String? = null,
) {
    companion object {
        /** 用系统浏览器打开官网的网址，原样交出去。打不开（手机上没有浏览器）：把网址复制好，说一声 */
        fun open(context: Context, url: String) {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "FatBee: no browser to open the website", e)
                Utils.setClipboard(context, url)
                context.toast(R.string.fatbee_site_no_browser, long = true)
            }
        }

        private const val MAX_TEXT = 40
        private const val MAX_NOTE = 80
        private const val MAX_URL = 200

        /** 内置的：中文打开 /zh/，英文打开首页。官网地址没配的版本返回 null（不显示） */
        fun builtIn(lang: FatbeeLang.Lang, websiteUrl: String = FatbeeConfig.WEBSITE_URL): FatbeeSiteLink? =
            FatbeeUpdater.allowedDomain(websiteUrl)?.let {
                FatbeeSiteLink(null, "www.$it", websiteUrl.trimEnd('/') + if (lang == FatbeeLang.Lang.EN) "/" else "/zh/")
            }

        /** [data] = 面板公开设置；null 是没读到。返回 null = 都不显示 */
        fun of(data: JsonObject?, lang: FatbeeLang.Lang, websiteUrl: String = FatbeeConfig.WEBSITE_URL): FatbeeSiteLink? {
            val base = builtIn(lang, websiteUrl) ?: return null
            val o = data?.get("app_signup")?.takeIf { it.isJsonObject }?.asJsonObject ?: return base
            // 只有真正的 false 才收起来；0、"false"、null 都算没填
            val show = o.get("show")?.takeIf { it.isJsonPrimitive }?.asJsonPrimitive
            if (show != null && show.isBoolean && !show.asBoolean) return null
            return FatbeeSiteLink(
                text = FatbeeLang.pick(lang, plain(string(o, "text_zh")), plain(string(o, "text_en"))),
                label = plain(string(o, "label")) ?: base.label,
                url = safeUrl(string(o, if (lang == FatbeeLang.Lang.EN) "url_en" else "url_zh"), websiteUrl) ?: base.url,
                note = FatbeeLang.pick(lang, plain(string(o, "note_zh"), MAX_NOTE), plain(string(o, "note_en"), MAX_NOTE)),
            )
        }

        /** 只认文字；数字、对象之类写错类型的当没填 */
        fun string(o: JsonObject, key: String): String? =
            o.get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString

        /** 当普通文字：换行和看不见的控制字符换成空格，最多 [max] 个字。字数按看到的算，一个表情算一个，不切成两半 */
        fun plain(text: String?, max: Int = MAX_TEXT): String? {
            val sb = StringBuilder()
            text.orEmpty().codePoints().forEach { c ->
                if (!unseen(c)) sb.appendCodePoint(c) else if (sb.isNotEmpty() && sb.last() != ' ') sb.append(' ')
            }
            val s = sb.toString().trim()
            val chars = BreakIterator.getCharacterInstance(Locale.ROOT).apply { setText(s) }
            var end = 0
            repeat(max) { chars.next().let { if (it != BreakIterator.DONE) end = it } }
            return s.substring(0, end).trim().ifEmpty { null }
        }

        /** 看不见的控制字符。拼表情用的（U+200D、旗子里的标记）要留着，去掉表情就散了 */
        private fun unseen(c: Int): Boolean = when (Character.getType(c).toByte()) {
            Character.CONTROL, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR -> true
            Character.FORMAT -> c != 0x200D && c !in 0xE0020..0xE007F
            else -> false
        }

        /** 只有可见的英文字符；主机名只有字母、数字、点、横线；不带账号密码；端口不写或写 443 */
        private val STRICT = Regex("https://[A-Za-z0-9.-]+(:443)?([/?#][!-\\[\\]-~]*)?", RegexOption.IGNORE_CASE)

        /** 只认 https 的官网域名和它的子域名；不合格返回 null。打开的是解析过的地址，不是原文 */
        fun safeUrl(text: String?, websiteUrl: String): String? {
            if (text == null || text.length > MAX_URL || !STRICT.matches(text)) return null
            val url = text.toHttpUrlOrNull() ?: return null
            return url.toString().takeIf { FatbeeUpdater.allowedUrl(url, FatbeeUpdater.allowedDomain(websiteUrl)) }
        }
    }
}
