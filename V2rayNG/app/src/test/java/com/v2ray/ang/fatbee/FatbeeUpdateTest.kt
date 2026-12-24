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

import com.v2ray.ang.BuildConfig
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.File

class FatbeeUpdateTest {
    private val fallback = "https://example.test/download/android"
    private fun parse(text: String) = FatbeeUpdate.parseFile(text, fallback)

    @Test
    fun fullFileParsed() {
        val v = parse(
            """{"versionCode": 7, "versionName": " 1.2.1 ", "url": "https://example.test/dl",
                "notes_zh": " 修了几个小问题 ", "notes_en": "Bug fixes", "force": false}"""
        )!!
        assertEquals(7, v.versionCode)
        assertEquals("1.2.1", v.version)
        assertEquals("https://example.test/dl", v.downloadUrl)
        assertEquals("修了几个小问题", v.notesZh)
        assertEquals("Bug fixes", v.notesEn)
        assertFalse(v.force)
    }

    @Test
    fun missingOptionalPartsStillWork() {
        val v = parse("""{"versionCode": 8, "versionName": "1.3.0"}""")!!
        assertEquals(fallback, v.downloadUrl)   // 没写地址就用官网固定的下载地址
        assertNull(v.notesZh)
        assertNull(v.notesEn)
        assertFalse(v.force)
        // 空白的说明当作没有；force 写了 true 也只是记下来，不会用
        val w = parse("""{"versionCode": 8, "versionName": "1.3.0", "notes_zh": "  ", "force": true}""")!!
        assertNull(w.notesZh)
        assertTrue(w.force)
    }

    @Test
    fun onlyHttpsDownloadLinks() {
        for (bad in listOf("http://example.test/a.apk", "javascript:alert(1)", "market://details?id=x", "", "ftp://x/y")) {
            assertEquals(fallback, parse("""{"versionCode": 8, "versionName": "1.3.0", "url": "$bad"}""")!!.downloadUrl, bad)
        }
        // 连备用地址都不是 https（官网地址没配好）：整个文件不认
        assertNull(FatbeeUpdate.parseFile("""{"versionCode": 8, "versionName": "1.3.0"}""", "/download/android"))
    }

    @Test
    fun apkAddressForOneTapUpdates() {
        val v = parse("""{"versionCode": 8, "versionName": "1.3.0", "apk": " https://example.test/downloads/FatBeeProxy-1.3.0.apk "}""")!!
        assertEquals("https://example.test/downloads/FatBeeProxy-1.3.0.apk", v.apkUrl)
        // 没写、不是 https、不是 .apk：当没写（升级时从下载页地址找安装包）
        assertNull(parse("""{"versionCode": 8, "versionName": "1.3.0"}""")!!.apkUrl)
        for (bad in listOf("http://example.test/a.apk", "https://example.test/download/android", "javascript:a.apk", "")) {
            assertNull(parse("""{"versionCode": 8, "versionName": "1.3.0", "apk": "$bad"}""")!!.apkUrl, bad)
        }
        // 1.2.1 时的旧文件没有 apk 这一项，照样能读
        assertNotNull(parse("""{"versionCode": 7, "versionName": "1.2.1", "url": "https://example.test/dl", "force": false}"""))
    }

    @Test
    fun brokenFilesAreIgnored() {
        val broken = listOf(
            "", "not json", "[]", "null", "<html>404</html>",
            """{"versionName": "1.3.0"}""",                              // 没有内部版本号
            """{"versionCode": "abc", "versionName": "1.3.0"}""",
            """{"versionCode": 0, "versionName": "1.3.0"}""",
            """{"versionCode": -3, "versionName": "1.3.0"}""",
            """{"versionCode": 8}""",                                    // 没有版本号文字
            """{"versionCode": 8, "versionName": "  "}""",
            """{"versionCode": {"a": 1}, "versionName": "1.3.0"}""",
            """{"versionCode": 8, "versionName": "${"9".repeat(40)}"}""",
            """{"versionCode": 8, "versionName": "1.3.0", "pad": "${"x".repeat(30_000)}"}""",   // 大得离谱
        )
        for (text in broken) assertNull(parse(text), text.take(60))
    }

    @Test
    fun longNotesAreCut() {
        val v = parse("""{"versionCode": 8, "versionName": "1.3.0", "notes_zh": "${"好".repeat(2000)}"}""")!!
        assertEquals(600, v.notesZh!!.length)
    }

    @Test
    fun notesFollowTheAppLanguage() {
        val both = AppVersion("1.3.0", fallback, 8, "中文说明", "English notes")
        assertEquals("中文说明", FatbeeUpdate.notesFor(both, FatbeeLang.Lang.ZH_CN))
        assertEquals("中文说明", FatbeeUpdate.notesFor(both, FatbeeLang.Lang.ZH_TW))
        assertEquals("English notes", FatbeeUpdate.notesFor(both, FatbeeLang.Lang.EN))
        // 只写了一种语言：另一种语言的会员也看这一种，总比没有强
        assertEquals("中文说明", FatbeeUpdate.notesFor(both.copy(notesEn = null), FatbeeLang.Lang.EN))
        assertEquals("English notes", FatbeeUpdate.notesFor(both.copy(notesZh = null), FatbeeLang.Lang.ZH_CN))
        assertNull(FatbeeUpdate.notesFor(AppVersion("1.3.0", fallback), FatbeeLang.Lang.ZH_CN))
    }

    @Test
    fun siteFileComparesByVersionCode() {
        val site = AppVersion("1.2.1", fallback, 7, "说明", null)
        assertEquals(site, FatbeeNews.pick(site, null, 6, "1.2.0"))
        assertNull(FatbeeNews.pick(site, null, 7, "1.2.1"))        // 已经是这一版
        assertNull(FatbeeNews.pick(site, null, 8, "1.3.0"))        // 手机上的更新
        assertNull(FatbeeNews.pick(null, null, 6, "1.2.0"))
        // 面板来的没有内部版本号（0），按版本号文字比
        val panel = AppVersion("1.2.1", "https://example.test/p")
        assertEquals(panel, FatbeeNews.pick(null, panel, 6, "1.2.0"))
        assertNull(FatbeeNews.pick(null, panel, 7, "1.2.1"))
    }

    @Test
    fun twoSourcesAgreeOrTheHigherOneWins() {
        val site = AppVersion("1.2.1", fallback, 7, "说明", null)
        val samePanel = AppVersion("1.2.1", "https://example.test/p")
        val newerPanel = AppVersion("1.3.0", "https://example.test/p")
        val oldPanel = AppVersion("1.1.0", "https://example.test/p")
        assertEquals(site, FatbeeNews.pick(site, samePanel, 6, "1.2.0"))    // 一样新：用带说明的官网那份
        assertEquals(newerPanel, FatbeeNews.pick(site, newerPanel, 6, "1.2.0"))   // 文件忘了更新：听面板的
        assertEquals(site, FatbeeNews.pick(site, oldPanel, 6, "1.2.0"))     // 面板忘了改：听官网的
        assertEquals(newerPanel, FatbeeNews.pick(site, newerPanel, 7, "1.2.1"))
    }

    @Test
    fun sameVersionPromptsAtMostOnceADay() {
        val day = 24 * 60 * 60 * 1000L
        val t0 = 1_800_000_000_000L
        assertTrue(FatbeeNews.promptDue(null, "1.2.1", t0))                       // 从没弹过
        assertTrue(FatbeeNews.promptDue("乱七八糟", "1.2.1", t0))
        assertFalse(FatbeeNews.promptDue("1.2.1|$t0", "1.2.1", t0 + 1000))        // 刚点了“稍后”
        assertFalse(FatbeeNews.promptDue("1.2.1|$t0", "1.2.1", t0 + day - 1))
        assertTrue(FatbeeNews.promptDue("1.2.1|$t0", "1.2.1", t0 + day))          // 过了一天
        assertTrue(FatbeeNews.promptDue("1.2.1|$t0", "1.2.2", t0 + 1000))         // 又出了更新的一版
        assertTrue(FatbeeNews.promptDue("1.2.1|$t0", "1.2.1", t0 - 5000))         // 手机时间被调回去了
    }

    /**
     * 仓库里的 fatbee-release/android-version.json 就是要放到官网上的那个文件。
     * 版本号改了、这个文件忘了跟着改，这条测试就过不了，包也就打不出来。
     */
    @Test
    fun releaseFileMatchesThisBuild() {
        var dir: File? = File(System.getProperty("user.dir")!!).absoluteFile
        var file: File? = null
        while (dir != null && file == null) {
            file = File(dir, "fatbee-release/android-version.json").takeIf { it.isFile }
            dir = dir.parentFile
        }
        assertNotNull(file, "找不到 fatbee-release/android-version.json")
        val v = FatbeeUpdate.parseFile(file!!.readText(), "")
        assertNotNull(v, "fatbee-release/android-version.json 写坏了")
        assertEquals(BuildConfig.FATBEE_VERSION_CODE, v!!.versionCode, "版本文件的 versionCode 要和 build.gradle.kts 里的一样（打包脚本给 BuildConfig.VERSION_CODE 的是 ${BuildConfig.VERSION_CODE}）")
        assertEquals(BuildConfig.VERSION_NAME, v.version, "版本文件的 versionName 要和 build.gradle.kts 里的一样")
        assertTrue(v.downloadUrl.startsWith("https://"))
        assertFalse(v.notesZh.isNullOrBlank(), "要写中文更新说明")
        assertFalse(v.notesEn.isNullOrBlank(), "要写英文更新说明")
        assertFalse(v.force, "现在不做强制更新")
        // 一键升级从 apk 这一项下载，旁边要放同名的 .sha256（见 fatbee-release/README.md）
        assertEquals(
            "${FatbeeConfig.WEBSITE_URL}/downloads/FatBeeProxy-${BuildConfig.VERSION_NAME}.apk", v.apkUrl,
            "版本文件的 apk 要写这一版安装包在官网上的地址",
        )
        assertTrue(FatbeeUpdater.allowedUrl(v.apkUrl!!.toHttpUrl(), FatbeeUpdater.allowedDomain()))
    }

    /** 没读到的，5 分钟后就能再查，不占掉 6 小时 */
    @Test
    fun failedCheckRetriesSoon() {
        assertEquals(5 * 60_000L, FatbeeUpdate.autoWait(read = false))
        assertEquals(6 * 60 * 60_000L, FatbeeUpdate.autoWait(read = true))
    }
}
