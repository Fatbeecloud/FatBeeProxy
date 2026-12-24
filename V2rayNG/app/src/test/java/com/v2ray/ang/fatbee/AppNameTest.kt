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

import com.v2ray.ang.AppConfig
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * App 的名字（站长 2026-12-24“统一改名”）：简体、繁体是“胖蜂VPN”，其他语言是“Fatbee VPN”。
 * 会员看得到的文字里不能再漏出旧名字；老会员升级靠它认人的那些标识，一个都不能跟着改。
 */
class AppNameTest {

    /** 只有开源署名和原版项目可以写旧名字（ADDITIONAL_TERMS.md 要求保留） */
    private val credits = setOf("fatbee_attribution", "fatbee_original_project", "fatbee_about_based")

    private val oldNames = Regex("fat ?bee ?(proxy|cloud)|v2ray ?ng|胖蜜蜂|胖蜂云", RegexOption.IGNORE_CASE)

    private fun strings(): List<Triple<String, String, String>> =
        File("src/main/res").listFiles { f -> f.isDirectory && f.name.startsWith("values") }!!
            .flatMap { dir -> dir.listFiles { f -> f.extension == "xml" }!!.toList() }
            .flatMap { file ->
                val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
                listOf("string", "item").flatMap { tag ->
                    val nodes = doc.getElementsByTagName(tag)
                    (0 until nodes.length).map { nodes.item(it) as Element }.map {
                        val name = it.getAttribute("name").ifEmpty { (it.parentNode as? Element)?.getAttribute("name").orEmpty() }
                        Triple(file.parentFile.name, name, it.textContent)
                    }
                }
            }

    private fun chinese(dir: String) = dir.startsWith("values-zh")

    @Test
    fun `每种语言的 App 名字都是新的`() {
        val names = strings().filter { it.second == "app_name" }
        assertEquals(10, names.size, names.toString())
        names.forEach { (dir, _, text) -> assertEquals(if (chinese(dir)) "胖蜂VPN" else "Fatbee VPN", text, dir) }
    }

    @Test
    fun `词条里没有旧名字，除了开源署名`() {
        val all = strings()
        assertTrue(all.size > 1000, "只读到 ${all.size} 条，路径不对")
        val leaked = all.filter { (_, name, text) -> name !in credits && oldNames.containsMatchIn(text) }
        assertTrue(leaked.isEmpty(), leaked.joinToString("\n"))
    }

    @Test
    fun `中文只写胖蜂VPN，其他语言只写 Fatbee VPN`() {
        val any = Regex("fat ?bee ?vpn|胖蜂 ?vpn", RegexOption.IGNORE_CASE)
        val wrong = strings().filter { it.second !in credits }.flatMap { (dir, name, text) ->
            any.findAll(text).map { it.value }.filter { it != if (chinese(dir)) "胖蜂VPN" else "Fatbee VPN" }.map { "$dir/$name: $it" }.toList()
        }
        assertTrue(wrong.isEmpty(), wrong.joinToString("\n"))
    }

    /** 代码里写死的字。下面这些是标识、网址、文件名，不给会员看，也不能改 */
    @Test
    fun `代码里没有写死旧名字`() {
        val allowed = setOf(
            "FatBeeProxy",                                      // 本机订阅的内部名
            "https://github.com/Fatbeecloud/FatBeeProxy",       // 原版项目链接
            " FatBeeProxy/", "v2rayNG/2.3.15", "v2rayNG/\${BuildConfig.VERSION_NAME}",   // 请求用的客户端标识
            "FatBeeProxy-update.apk",                           // 更新包的文件名
            "\$GITHUB_URL/2dust/v2rayNG", "\$GITHUB_RAW_URL/2dust/v2rayNG/master/CR.md",
        )
        val literal = Regex("\"((?:[^\"\\\\\\n]|\\\\.)*)\"")
        val names = Regex("FatBee ?Proxy|v2rayNG|胖蜜蜂|胖蜂云")
        val leaked = File("src/main/java").walkTopDown().filter { it.extension == "kt" }.flatMap { file ->
            file.readLines().filterNot { it.trimStart().startsWith("*") || it.trimStart().startsWith("//") || it.trimStart().startsWith("/*") }
                .flatMap { line -> literal.findAll(line).map { it.groupValues[1] }.filter { names.containsMatchIn(it) && it !in allowed }.toList() }
                .map { "${file.name}: $it" }
        }.toList()
        assertTrue(leaked.isEmpty(), leaked.joinToString("\n"))
    }

    /** 这些一变，老会员升级后会多出一个 App、丢登录、丢线路，或者丢了自己对通知的设置 */
    @Test
    fun `升级要靠它认人的标识没有跟着改`() {
        assertEquals("FatBeeProxy", FatbeeConfig.SUBSCRIPTION_REMARKS)
        assertEquals("v2rayNG/2.3.15", FatbeeConfig.SUBSCRIPTION_USER_AGENT)
        assertEquals("CORE_M_CH_ID_V2", AppConfig.RAY_NG_CHANNEL_ID)
        val gradle = File("build.gradle.kts").readText()
        assertTrue("applicationId = \"com.fatbeecloud.app\"" in gradle)
        assertTrue("\"FatBeeProxy_\${variant.versionName}_\${abi}.apk\"" in gradle)
        assertTrue("/downloads/FatBeeProxy-" in File("../../fatbee-release/android-version.json").readText())
    }
}
