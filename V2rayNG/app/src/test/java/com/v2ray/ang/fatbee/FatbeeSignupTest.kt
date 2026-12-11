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

import com.v2ray.ang.fatbee.ui.CaptchaUrl
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Locale

/** 原生注册：人机验证回传网址、语言判断、邮箱格式、面板回答的解析 */
class FatbeeSignupTest {

    @Test
    fun captchaUrlParsesTokenSkipAndError() {
        assertEquals(CaptchaUrl.Parsed.Token("ab c"), CaptchaUrl.parse("fatbee-app://captcha?token=ab%20c"))
        assertEquals(CaptchaUrl.Parsed.Skip, CaptchaUrl.parse("fatbee-app://captcha?skip=1"))
        assertTrue(CaptchaUrl.parse("fatbee-app://captcha?error=timeout") is CaptchaUrl.Parsed.Error)
        assertNull(CaptchaUrl.parse("https://evil.example/fatbee-app://captcha?token=x"))
        assertNull(CaptchaUrl.parse("fatbee-app://other?token=x"))
    }

    @Test
    fun captchaUrlRejectsEmptyOrHugeToken() {
        assertFalse(CaptchaUrl.parse("fatbee-app://captcha?token=") is CaptchaUrl.Parsed.Token)
        assertFalse(CaptchaUrl.parse("fatbee-app://captcha?token=" + "a".repeat(5000)) is CaptchaUrl.Parsed.Token)
    }

    @Test
    fun languageFromLocale() {
        assertEquals(FatbeeLang.Lang.ZH_CN, FatbeeLang.of(Locale.SIMPLIFIED_CHINESE))
        assertEquals(FatbeeLang.Lang.ZH_TW, FatbeeLang.of(Locale.TRADITIONAL_CHINESE))
        assertEquals(FatbeeLang.Lang.ZH_TW, FatbeeLang.of(Locale.forLanguageTag("zh-HK")))
        assertEquals(FatbeeLang.Lang.ZH_TW, FatbeeLang.of(Locale.forLanguageTag("zh-Hant-CA")))
        assertEquals(FatbeeLang.Lang.EN, FatbeeLang.of(Locale.CANADA_FRENCH))
    }

    @Test
    fun emailFormat() {
        assertTrue(looksLikeEmail("someone@example.com"))
        assertTrue(looksLikeEmail("  a.b@mail.co.uk "))
        assertFalse(looksLikeEmail("someone"))
        assertFalse(looksLikeEmail("a@b"))
        assertFalse(looksLikeEmail("a b@example.com"))
        assertFalse(looksLikeEmail("a@@example.com"))
    }

    @Test
    fun guestConfigAndErrorCode() {
        val g = XboardApi.parseGuestConfig("""{"status":"success","data":{"is_captcha":1,"captcha_type":"turnstile","is_email_verify":1,"tos_url":"https://x.example/tos"}}""")
        assertTrue(g.captcha)
        assertEquals("turnstile", g.captchaType)
        assertTrue(g.captchaInApp)
        // 面板 12-11 换成自建无感验证（pow）：App 的小窗也过得了；reCAPTCHA 过不了
        assertTrue(g.copy(captchaType = "pow").captchaInApp)
        assertFalse(g.copy(captchaType = "recaptcha").captchaInApp)
        assertTrue(g.emailVerify)
        assertEquals(15, g.codeMinutes)
        assertEquals("https://x.example/tos", g.tosUrl)
        assertTrue(XboardApi.isCaptchaNeeded("请先完成人机验证"))
        assertFalse(XboardApi.isCaptchaNeeded("邮箱验证码有误"))
        assertEquals("order.pending", XboardApi.parseErrorCode("""{"status":"fail","message":"x","code":"order.pending"}"""))
        assertNull(XboardApi.parseErrorCode("not json"))
    }

    @Test
    fun powCaptchaSolvesAndPacksLikeTheWebPage() {
        // 题：sha256("abc.1234567890" + 4321)
        val salt = "abc.1234567890"
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest((salt + 4321).toByteArray())
            .joinToString("") { "%02x".format(it) }
        val c = XboardApi.parsePowChallenge(
            """{"status":"success","data":{"algorithm":"SHA-256","challenge":"$hash","salt":"$salt","maxnumber":50000,"signature":"sig"}}"""
        )
        assertEquals(50000, c.maxNumber)
        assertEquals(4321, PowCaptcha.solve(c))
        // 答案超出范围、算法不认识：算不出来
        assertEquals(null, PowCaptcha.solve(c.copy(maxNumber = 100)))
        assertEquals(null, PowCaptcha.solve(c.copy(algorithm = "MD5")))
        val json = String(java.util.Base64.getDecoder().decode(PowCaptcha.token(c, 4321)))
        assertEquals("""{"algorithm":"SHA-256","challenge":"$hash","number":4321,"salt":"$salt","signature":"sig"}""", json)
    }
}
