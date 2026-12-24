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
import android.os.SystemClock
import com.google.gson.JsonParser
import com.v2ray.ang.AppConfig
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.fatbee.XboardApi.str
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 新版本提醒：去自己官网读一个很小的版本文件，比当前 App 新就提醒会员去官网下载。
 *
 * 文件在官网的下载目录里，每发一版跟安装包一起更新（步骤见仓库里的 fatbee-release/README.md）：
 *   {"versionCode": 8, "versionName": "1.3.0", "url": "https://…/download/android",
 *    "apk": "https://…/downloads/FatBeeProxy-1.3.0.apk",
 *    "notes_zh": "更新说明", "notes_en": "What's new", "force": false}
 *
 * 读不到（没网、官网打不开、文件写坏了）一律当作没有新版本，不提示、不报错，更不影响连接。
 * 这里只管“有没有新版本”；“立即升级”的下载、核对、安装在 FatbeeUpdater。
 * 下载不成功时用系统浏览器打开官网的下载地址（url）。
 */
object FatbeeUpdate {
    /** 调试版的演示页用：把官网换成电脑上的假官网，例如 http://10.0.2.2:8765（正式版里设了也不生效） */
    @Volatile
    internal var debugSite: String? = null

    private val site: String get() = debugSite?.takeIf { BuildConfig.DEBUG }?.trimEnd('/') ?: FatbeeConfig.WEBSITE_URL

    /** 版本文件的地址：官网域名来自 gradle.properties，不写死 */
    val FILE_URL: String get() = "$site/downloads/android-version.json"

    /** 文件里没写地址、或者写的不是 https 时用的下载地址 */
    private val DEFAULT_DOWNLOAD_URL: String get() = "$site/download/android"

    /** 地址能不能用：只认 https（调试版的假官网例外） */
    private fun trusted(url: String): Boolean =
        url.startsWith("https://") || (BuildConfig.DEBUG && debugSite != null && url.startsWith(site + "/"))

    /** 自动检查最多几小时一次（App 一直开着不关的情况） */
    private const val AUTO_INTERVAL_MS = 6 * 60 * 60 * 1000L
    /** 没读到（多半是当时没网）：过几分钟再打开 App 就可以再试 */
    private const val RETRY_MS = 5 * 60 * 1000L
    private const val MAX_FILE_CHARS = 20_000
    private const val MAX_NOTES_CHARS = 600

    /** 这个时间（开机以来的毫秒）以前不再自动查 */
    @Volatile
    private var nextAutoAt = 0L

    private val client by lazy {
        OkHttpClient.Builder()
            .dns(FatbeeRelay.dns)   // 打开了“官网专用加速器”就走备用机器
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    enum class Result { NEWER, UP_TO_DATE, FAILED }

    /** 打开 App、回到 App 时调用：隔一段时间才真的去读一次。阻塞调用，要在后台线程里用 */
    fun autoCheck() {
        val now = SystemClock.elapsedRealtime()
        if (now < nextAutoAt) return
        nextAutoAt = now + autoWait(read = false)   // 正在查的时候不重复查
        nextAutoAt = now + autoWait(read = load() != null)
    }

    internal fun autoWait(read: Boolean): Long = if (read) AUTO_INTERVAL_MS else RETRY_MS

    /** 读一次并记下来；没读到、看不懂是 null */
    private fun load(): AppVersion? = runCatching { fetch() }
        .onFailure { LogUtil.i(AppConfig.TAG, "FatBee: update check skipped: ${it.javaClass.simpleName}") }
        .getOrNull()?.also { FatbeeNews.saveSiteVersion(it) }

    /**
     * 读一次版本文件并记下来。阻塞调用，要在后台线程里用。
     * 结果已经把面板那边的版本号也算进去了：只要 FatbeeNews.update 有东西就是 NEWER。
     */
    fun check(): Result {
        val read = load() != null
        return when {
            FatbeeNews.update.value != null -> Result.NEWER
            read -> Result.UP_TO_DATE
            else -> Result.FAILED
        }
    }

    private fun fetch(): AppVersion? {
        if (FatbeeConfig.WEBSITE_URL.isBlank()) return null
        val request = Request.Builder().url(FILE_URL).get()
            .header("Accept", "application/json")
            .header("Cache-Control", "no-cache")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            // 只读开头一小段：正常的文件只有几百个字节，读多了就当它写坏了
            return parseFile(response.peekBody(MAX_FILE_CHARS * 4L).string(), DEFAULT_DOWNLOAD_URL, ::trusted)
        }
    }

    /** 看不懂的文件一律返回 null（当作没有新版本） */
    internal fun parseFile(
        text: String,
        defaultUrl: String,
        trusted: (String) -> Boolean = { it.startsWith("https://") },
    ): AppVersion? {
        if (text.length > MAX_FILE_CHARS) return null
        val o = runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull() ?: return null
        val code = runCatching { o.get("versionCode")?.takeIf { it.isJsonPrimitive }?.asJsonPrimitive?.asInt }.getOrNull() ?: return null
        val name = o.str("versionName")?.trim().orEmpty()
        if (code <= 0 || name.isEmpty() || name.length > 30) return null
        // 下载地址只认 https；文件里写错了就用官网固定的下载地址
        val url = o.str("url")?.trim()?.takeIf { trusted(it) && it.length <= 300 } ?: defaultUrl
        if (!trusted(url)) return null
        // 安装包本身的地址（一键升级用）：写错了就当没写，升级时从下载页地址找
        val apk = o.str("apk")?.trim()?.takeIf { trusted(it) && it.length <= 300 && it.endsWith(".apk", ignoreCase = true) }
        fun notes(key: String) = o.str(key)?.trim()?.take(MAX_NOTES_CHARS)?.takeIf { it.isNotEmpty() }
        val force = runCatching { o.get("force")?.takeIf { it.isJsonPrimitive }?.asBoolean }.getOrNull() ?: false
        return AppVersion(name, url, code, notes("notes_zh"), notes("notes_en"), force, apk)
    }

    /** 用系统浏览器打开官网下载页（一键升级不成功时、老办法“去下载”） */
    fun openDownload(context: Context, v: AppVersion) {
        LogUtil.i(AppConfig.TAG, "FatBee: open download page ${v.downloadUrl}")
        Utils.openUri(context, v.downloadUrl)
    }

    /** 按 App 当前的语言挑更新说明：中文界面用中文的，其它用英文的；缺了一种就用另一种 */
    fun notesFor(v: AppVersion, lang: FatbeeLang.Lang = FatbeeLang.current()): String? =
        if (lang == FatbeeLang.Lang.EN) v.notesEn ?: v.notesZh else v.notesZh ?: v.notesEn
}
