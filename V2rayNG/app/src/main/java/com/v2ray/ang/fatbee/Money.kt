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

/** 一种币的写法。金额一律是“分”（日元也是分，总是整百） */
object Money {
    fun symbol(currency: String): String = when (currency) {
        "CNY" -> "¥"
        "USD" -> "US$"
        "CAD" -> "C$"
        "EUR" -> "€"
        "GBP" -> "£"
        "JPY" -> "JP¥"
        else -> "$currency "
    }

    fun format(cents: Long, currency: String): String {
        val sign = if (cents < 0) "−" else ""
        val abs = kotlin.math.abs(cents)
        val body = if (currency == "JPY") "${abs / 100}" else "${abs / 100}.${(abs % 100).toString().padStart(2, '0')}"
        return sign + symbol(currency) + body
    }
}
