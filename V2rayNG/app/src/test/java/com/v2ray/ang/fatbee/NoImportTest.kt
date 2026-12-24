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
        assertEquals(listOf(".ui.main.MainActivity", ".ui.shortcut.TaskerActivity"), open)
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

    /** 以前导进来的线路还选着：同步后换回会员自己的 */
    @Test
    fun onlyOwnLinesStaySelected() {
        val own = listOf("a", "b")
        assertTrue(FatbeeSync.isOwnLine("b", own) { true })
        assertFalse(FatbeeSync.isOwnLine("别人的", own) { true })
        assertFalse(FatbeeSync.isOwnLine("b", own) { false })
        assertFalse(FatbeeSync.isOwnLine(null, own) { true })
    }

    /** 回到前台：10 分钟以内不重复同步；上次没成功的马上再试 */
    @Test
    fun syncAgainAfterTenMinutes() {
        val at = 5_000L
        assertFalse(FatbeeSync.isStale(at, at + 10 * 60_000L - 1))
        assertTrue(FatbeeSync.isStale(at, at + 10 * 60_000L))
        assertTrue(FatbeeSync.isStale(0L, at))
    }
}
