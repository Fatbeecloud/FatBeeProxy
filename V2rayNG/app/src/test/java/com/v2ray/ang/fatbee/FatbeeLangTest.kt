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

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.util.Locale

/** 语言判断、面板回答里的错误代号 */
class FatbeeLangTest {

    @Test
    fun languageFromLocale() {
        assertEquals(FatbeeLang.Lang.ZH_CN, FatbeeLang.of(Locale.SIMPLIFIED_CHINESE))
        assertEquals(FatbeeLang.Lang.ZH_TW, FatbeeLang.of(Locale.TRADITIONAL_CHINESE))
        assertEquals(FatbeeLang.Lang.ZH_TW, FatbeeLang.of(Locale.forLanguageTag("zh-HK")))
        assertEquals(FatbeeLang.Lang.ZH_TW, FatbeeLang.of(Locale.forLanguageTag("zh-Hant-CA")))
        assertEquals(FatbeeLang.Lang.EN, FatbeeLang.of(Locale.CANADA_FRENCH))
    }

    @Test
    fun errorCodeFromPanel() {
        assertEquals("order.pending", XboardApi.parseErrorCode("""{"status":"fail","message":"x","code":"order.pending"}"""))
        assertNull(XboardApi.parseErrorCode("not json"))
    }
}
