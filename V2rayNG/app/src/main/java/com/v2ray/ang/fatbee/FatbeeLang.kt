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
import androidx.appcompat.app.AppCompatDelegate
import java.util.Locale

/**
 * App 现在用的语言：简体、繁体、英文三种。
 * 优先看 App 里自己选的语言（“我的 → 语言”），没选就跟手机系统。
 */
object FatbeeLang {
    enum class Lang(val header: String, val captchaParam: String) {
        ZH_CN("zh-CN", "zh-CN"),
        ZH_TW("zh-TW", "zh-TW"),
        EN("en-US", "en"),
    }

    fun current(): Lang = of(AppCompatDelegate.getApplicationLocales().get(0) ?: Locale.getDefault())

    /**
     * VPN 服务里用这个：那个进程没有页面，[current] 问不到会员在 App 里选的语言。
     * 服务自己的 context 已经按会员选的语言设好了，跟 getString 拿到的是同一种。
     */
    fun of(context: Context): Lang = of(context.resources.configuration.locales[0])

    /** 中文里的繁体：文字写法是 Hant，或者地区是台湾、香港、澳门 */
    internal fun of(locale: Locale): Lang {
        if (!locale.language.equals("zh", ignoreCase = true)) return Lang.EN
        val hant = locale.script.equals("Hant", ignoreCase = true) ||
            locale.country.uppercase(Locale.ROOT) in setOf("TW", "HK", "MO")
        return if (hant) Lang.ZH_TW else Lang.ZH_CN
    }

    val isChinese: Boolean get() = current() != Lang.EN
}
