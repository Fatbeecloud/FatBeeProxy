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
import com.v2ray.ang.fatbee.XboardApi.str
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException

/**
 * 买套餐、续费、加流量都在官网（站长 2026-12-31 定：“购买都要来官网，不能在软件里购买”）。
 * App 里只有“前往官网购买”按钮，用浏览器打开官网的购买那一段；网址里不带登录信息。
 * 后台能改：面板公开设置（/guest/comm/config）里的
 *   app_buy = {"text_zh":"","text_en":"","url_zh":"","url_en":""}
 * 没有这一项、读不到、某一项空着或网址不合规矩：用内置的。
 */
object FatbeeBuy {

    private const val INTERVAL_MS = 60_000L

    private val _config = MutableStateFlow<JsonObject?>(null)
    /** 最近读到的公开设置；还没读到是 null */
    val config: StateFlow<JsonObject?> = _config.asStateFlow()

    @Volatile
    private var lastAt = 0L

    /** 去过官网购买：回到 App 时要跟面板同步一次，新套餐和流量才会出来 */
    @Volatile
    private var visited = false

    /** 主界面回到前台时问一次：刚才是不是去过官网（问完就清掉） */
    fun takeVisited(): Boolean = visited.also { visited = false }

    /** 回到前台时调用：1 分钟内只真的读一次，读不到就保留原来的。阻塞调用，要在后台线程里用 */
    fun autoRefresh() {
        val now = System.currentTimeMillis()
        if (lastAt != 0L && now - lastAt in 0 until INTERVAL_MS) return
        lastAt = now
        try {
            _config.value = XboardApi.guestConfig()
        } catch (_: IOException) {
            lastAt = 0L
        }
    }

    fun open(context: Context) {
        visited = true
        Utils.openUri(context, url(_config.value, FatbeeLang.current()))
    }

    /** 按钮上的字；null 用内置的（跟着语言）。面板只有中文、英文两份：繁体界面写了就用中文那份 */
    internal fun text(data: JsonObject?, lang: FatbeeLang.Lang): String? =
        FatbeeSiteLink.plain(part(data)?.str(if (lang == FatbeeLang.Lang.EN) "text_en" else "text_zh"))

    internal fun url(data: JsonObject?, lang: FatbeeLang.Lang, websiteUrl: String = FatbeeConfig.WEBSITE_URL): String {
        val english = lang == FatbeeLang.Lang.EN
        return FatbeeSiteLink.safeUrl(part(data)?.str(if (english) "url_en" else "url_zh"), websiteUrl)
            ?: (websiteUrl.trimEnd('/') + if (english) "/#buy" else "/zh/#buy")
    }

    private fun part(data: JsonObject?): JsonObject? = data?.get("app_buy")?.takeIf { it.isJsonObject }?.asJsonObject
}
