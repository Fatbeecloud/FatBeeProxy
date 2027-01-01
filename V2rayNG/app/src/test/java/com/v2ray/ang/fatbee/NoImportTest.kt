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

import androidx.core.content.ContextCompat
import com.v2ray.ang.util.Utils
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** 站长定的：App 只用会员自己的线路，不支持导入别人的。别的软件不能把线路、订阅塞进来 */
class NoImportTest {

    private fun elements(path: String, tag: String): List<Element> {
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(path)).getElementsByTagName(tag)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    @Test
    fun otherAppsCannotSendLinesIn() {
        val manifest = "src/main/AndroidManifest.xml"
        val actions = elements(manifest, "action").map { it.getAttribute("android:name") }
        assertTrue("android.intent.action.MAIN" in actions)
        assertTrue(actions.none { it.startsWith("android.intent.action.SEND") || it == "android.intent.action.VIEW" }, actions.toString())
        assertTrue(elements(manifest, "data").none { it.hasAttribute("android:scheme") })
        val open = elements(manifest, "activity").filter { it.getAttribute("android:exported") == "true" }.map { it.getAttribute("android:name") }
        assertEquals(listOf(".ui.main.MainActivity"), open)
    }

    /** 长按桌面图标：没有“扫码导入”，剩下几项写的是真正的包名（写错了点了没反应） */
    @Test
    fun shortcuts() {
        mapOf("src/main" to "com.fatbeecloud.app", "src/debug" to "com.fatbeecloud.app.debug").forEach { (dir, id) ->
            val file = "$dir/res/xml/shortcuts.xml"
            assertEquals(listOf("shortcuts_switch", "shortcuts_start", "shortcuts_stop"), elements(file, "shortcut").map { it.getAttribute("android:shortcutId") })
            elements(file, "intent").forEach {
                assertEquals(id, it.getAttribute("android:targetPackage"))
                val name = it.getAttribute("android:targetClass")
                assertTrue(File("src/main/java/${name.replace('.', '/')}.kt").exists(), name)
            }
        }
    }

    /** 能被别的软件叫到的广播入口只有开机这一个（系统才发得出来）。自动化软件、磁贴、小组件、断开都只收自己人的 */
    @Test
    fun otherAppsCannotStopTheVpn() {
        val open = elements("src/main/AndroidManifest.xml", "receiver").filter { it.getAttribute("android:exported") == "true" }.map { it.getAttribute("android:name") }
        assertEquals(listOf(".receiver.BootReceiver"), open)
        assertEquals(ContextCompat.RECEIVER_NOT_EXPORTED, Utils.receiverFlags())
    }

    /** 通行证、线路密钥不进云备份，也不跟着换机直传走 */
    @Test
    fun nothingIsBackedUp() {
        val app = elements("src/main/AndroidManifest.xml", "application").single()
        assertEquals("false", app.getAttribute("android:allowBackup"))
        assertEquals("@xml/data_extraction_rules", app.getAttribute("android:dataExtractionRules"))
        listOf("cloud-backup", "device-transfer").forEach { tag ->
            val part = elements("src/main/res/xml/data_extraction_rules.xml", tag).single().getElementsByTagName("exclude")
            val domains = (0 until part.length).map { (part.item(it) as Element).getAttribute("domain") }
            assertTrue(domains.containsAll(listOf("root", "file", "database", "sharedpref")), "$tag $domains")
        }
    }

    /** 面板、官网只信系统证书、不许明文；调试包才多信一份测试证书 */
    @Test
    fun panelTrustsOnlySystemCertificates() {
        val file = "src/main/res/xml/network_security_config.xml"
        val ours = elements(file, "domain-config").single()
        assertEquals("false", ours.getAttribute("cleartextTrafficPermitted"))
        val domain = ours.getElementsByTagName("domain").item(0) as Element
        assertEquals("fatbeecloud.com" to "true", domain.textContent.trim() to domain.getAttribute("includeSubdomains"))
        val certs = ours.getElementsByTagName("certificates")
        assertEquals(listOf("system"), (0 until certs.length).map { (certs.item(it) as Element).getAttribute("src") })
        val properties = File("../gradle.properties").readText()
        listOf("fatbeePanelUrl", "fatbeeWebsiteUrl").forEach { key ->
            val host = java.net.URI(Regex("(?m)^$key=(.+)$").find(properties)!!.groupValues[1].trim()).host
            assertTrue(host == "fatbeecloud.com" || host.endsWith(".fatbeecloud.com"), host)
        }
    }

    /** 自动化软件的设置页只有“默认”，不列手机里的线路 */
    @Test
    fun automationPageListsNoLines() {
        val page = File("src/main/java/com/v2ray/ang/ui/shortcut/TaskerActivity.kt").readText()
        assertTrue("TASKER_DEFAULT_GUID" in page)
        assertFalse("decodeAllServerList" in page || "decodeServerList" in page || "decodeServerConfig" in page)
    }
}
