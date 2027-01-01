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

import com.google.gson.JsonObject
import com.v2ray.ang.fatbee.XboardApi.str
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * 登录页上“前往官网注册 / 网址”那两行，和下面一句说明。App 里不能注册，这里只用浏览器打开官网。
 * 后台能改：面板公开设置（/guest/comm/config）里的
 *   app_signup = {"show":true,"text_zh":"","text_en":"","label":"","url":"","note_zh":"","note_en":""}
 * 没有这一项、读不到：用内置的照常显示；某一项空着就那一项用内置的；show = false 这几行都不显示。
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
        private const val MAX_TEXT = 40
        private const val MAX_NOTE = 80

        /** 内置的。官网地址没配的版本返回 null（不显示） */
        fun builtIn(websiteUrl: String = FatbeeConfig.WEBSITE_URL): FatbeeSiteLink? =
            FatbeeUpdater.allowedDomain(websiteUrl)?.let { FatbeeSiteLink(null, "www.$it", "https://www.$it") }

        /** [data] = 面板公开设置；null 是没读到。返回 null = 都不显示 */
        fun of(data: JsonObject?, lang: FatbeeLang.Lang, websiteUrl: String = FatbeeConfig.WEBSITE_URL): FatbeeSiteLink? {
            val base = builtIn(websiteUrl) ?: return null
            val o = data?.get("app_signup")?.takeIf { it.isJsonObject }?.asJsonObject ?: return base
            if (FatbeeFeatures.bool(o.get("show")) == false) return null
            // 面板只有中文、英文两份：繁体界面写了就用中文那份，没写用内置的繁体
            return FatbeeSiteLink(
                text = plain(o.str(if (lang == FatbeeLang.Lang.EN) "text_en" else "text_zh")),
                label = plain(o.str("label")) ?: base.label,
                url = safeUrl(o.str("url"), websiteUrl) ?: base.url,
                note = plain(o.str(if (lang == FatbeeLang.Lang.EN) "note_en" else "note_zh"), MAX_NOTE),
            )
        }

        /** 当普通文字：换行和看不见的控制字符换成空格，最多 [max] 个字（不把表情切成两半） */
        fun plain(text: String?, max: Int = MAX_TEXT): String? {
            val s = text.orEmpty().replace(Regex("[\\p{Cc}\\p{Zl}\\p{Zp}\\u202A-\\u202E\\u2066-\\u2069]+"), " ").trim()
            val cut = if (s.codePointCount(0, s.length) <= max) s else s.substring(0, s.offsetByCodePoints(0, max))
            return cut.trim().ifEmpty { null }
        }

        /** 只认 https 的官网域名和它的子域名；不合格返回 null。打开的是解析过的地址，不是原文 */
        fun safeUrl(text: String?, websiteUrl: String): String? {
            val url = text?.trim()?.toHttpUrlOrNull() ?: return null
            return url.toString().takeIf { FatbeeUpdater.allowedUrl(url, FatbeeUpdater.allowedDomain(websiteUrl)) }
        }
    }
}
