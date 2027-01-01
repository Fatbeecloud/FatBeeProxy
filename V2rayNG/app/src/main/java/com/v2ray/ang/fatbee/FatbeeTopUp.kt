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
import com.google.gson.JsonObject

/**
 * “充值”页写什么、按钮打开哪里（站长 2027-01-01：“充值页面里面写充值请去官网”）。App 里不收钱，用浏览器打开官网的充值页，网址里不带会员的任何信息。
 * 后台能改：面板公开设置（/guest/comm/config，跟“前往官网购买”同一份，见 [FatbeeBuy.config]）里的
 *   app_topup = {"title_zh":"","title_en":"","text_zh":"","text_en":"","button_zh":"","button_en":"","url_zh":"","url_en":""}
 * 没有这一项、读不到：用内置的；某一项空着、类型不对、超过 200 字、网址不合规矩：那一项用内置的。
 */
object FatbeeTopUp {
    private const val MAX_TEXT = 200

    /** 后台写的字；null 用内置的（跟着语言） */
    data class Words(val title: String? = null, val text: String? = null, val button: String? = null)

    internal fun words(data: JsonObject?, lang: FatbeeLang.Lang): Words {
        val o = part(data) ?: return Words()
        fun of(key: String) = FatbeeLang.pick(lang, short(FatbeeSiteLink.string(o, "${key}_zh")), short(FatbeeSiteLink.string(o, "${key}_en")))
        return Words(of("title"), of("text"), of("button"))
    }

    internal fun url(
        data: JsonObject?, lang: FatbeeLang.Lang,
        websiteUrl: String = FatbeeConfig.WEBSITE_URL, panelUrl: String = FatbeeConfig.PANEL_URL,
    ): String {
        val code = if (lang == FatbeeLang.Lang.EN) "en" else "zh"
        return FatbeeSiteLink.safeUrl(part(data)?.let { FatbeeSiteLink.string(it, "url_$code") }, websiteUrl)
            ?: (panelUrl.trimEnd('/') + "/?lang=$code#/?topup=1")
    }

    fun open(context: Context) = FatbeeSiteLink.open(context, url(FatbeeBuy.config.value, FatbeeLang.current()))

    /** 超长的不截断，整项当没填 */
    private fun short(text: String?): String? = FatbeeSiteLink.plain(text, MAX_TEXT + 1)?.takeIf { it == FatbeeSiteLink.plain(text, MAX_TEXT) }

    private fun part(data: JsonObject?): JsonObject? = data?.get("app_topup")?.takeIf { it.isJsonObject }?.asJsonObject
}
