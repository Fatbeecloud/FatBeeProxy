/*
 * FatBeeProxy — Copyright (C) 2026 FatBeeCloud
 * https://github.com/Fatbeecloud/FatBeeProxy
 *
 * This file is part of FatBeeProxy, which is based on v2rayNG (https://github.com/2dust/v2rayNG).
 * Licensed under the GNU General Public License v3.0 with additional terms under Section 7
 * (see LICENSE and ADDITIONAL_TERMS.md).
 */
package com.v2ray.ang.fatbee

import android.os.Build
import com.v2ray.ang.BuildConfig

/**
 * 调面板接口时自报的名字：“FatbeeVPN-Android/1.4.0 (Linux; Android 14; SM-S928B)”。
 * 面板注册时照这个记下手机型号（防薅试用），后台也照开头的名字认出是我们的 App（面板 App\Support\OwnApps），格式不要随便改。
 * 只用在面板接口。更新订阅另报 FatbeeConfig.SUBSCRIPTION_USER_AGENT（面板按它决定给哪些线路）；
 * 官网的版本文件照旧报网络库的名字（后台“软件统计”按 okhttp 数打开次数）。
 */
object FatbeeUserAgent {
    /** 面板最多认 64 个字 */
    private const val MAX_MODEL = 60
    private const val MAX_SYSTEM = 20

    /** 不会抛错：取不到型号就不写型号，不能因此注册不了 */
    val panel: String by lazy {
        build(
            BuildConfig.VERSION_NAME,
            runCatching { Build.VERSION.RELEASE }.getOrNull(),
            runCatching { Build.MODEL }.getOrNull(),
        )
    }

    // —— 下面是不碰安卓的小函数，单元测试用 ——

    internal fun build(version: String?, system: String?, model: String?): String {
        val v = clean(version, MAX_SYSTEM).replace(' ', '-').ifEmpty { "0" }
        val s = clean(system, MAX_SYSTEM).ifEmpty { "0" }
        val m = clean(model, MAX_MODEL)
        return "FatbeeVPN-Android/$v (Linux; Android $s" + (if (m.length < 2) "" else "; $m") + ")"
    }

    /** 只留英文字母、数字和 . _ + -，其余都换成空格（请求头里放中文会报错；面板遇到括号会认不出型号，“moto g(60)”写成“moto g 60”） */
    private fun clean(text: String?, max: Int): String =
        text.orEmpty().replace(Regex("[^A-Za-z0-9._+-]+"), " ").trimStart(' ', '.', '_', '+', '-').take(max).trim()
}
