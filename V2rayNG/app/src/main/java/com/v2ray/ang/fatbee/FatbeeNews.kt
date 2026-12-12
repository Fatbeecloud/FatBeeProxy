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

import com.tencent.mmkv.MMKV
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.util.JsonUtil
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 公告和新版本提示：同步时从面板拿，存在本机；记住哪些看过、哪些弹窗已经弹过 */
object FatbeeNews {
    private const val KEY_NOTICES = "notices"
    private const val KEY_SEEN_ID = "notice_seen_id"
    private const val KEY_POPPED = "notice_popped_ids"
    private const val KEY_VERSION = "app_version"
    private const val KEY_SITE_VERSION = "app_version_site"
    private const val KEY_VERSION_PROMPTED = "app_version_prompted"
    private const val DAY_MS = 24 * 60 * 60 * 1000L

    private val kv by lazy { MMKV.mmkvWithID("fatbee_prefs", MMKV.MULTI_PROCESS_MODE) }

    private val _notices by lazy {
        MutableStateFlow(
            kv.decodeString(KEY_NOTICES)?.let { JsonUtil.fromJsonSafe(it, Array<Notice>::class.java)?.toList() }.orEmpty()
        )
    }
    val notices: StateFlow<List<Notice>> get() = _notices.asStateFlow()

    private val _seenId by lazy { MutableStateFlow(kv.decodeLong(KEY_SEEN_ID, 0L)) }
    /** 看过的最新公告 id（有比它新的就显示小红点） */
    val seenId: StateFlow<Long> get() = _seenId.asStateFlow()

    // 新版本有两个来源：官网的版本文件（带更新说明，不登录也能读）和面板后台填的版本号（登录后同步时拿）。
    // 官网在有些网络下打不开，所以两个都留着，哪个说有新版本都算。
    private var panelVersion: AppVersion? = null
    private var siteVersion: AppVersion? = null

    private val _update by lazy {
        panelVersion = kv.decodeString(KEY_VERSION)?.let { JsonUtil.fromJsonSafe(it, AppVersion::class.java) }
        siteVersion = kv.decodeString(KEY_SITE_VERSION)?.let { JsonUtil.fromJsonSafe(it, AppVersion::class.java) }
        MutableStateFlow(current())
    }
    /** 有比当前 App 新的版本就不是 null */
    val update: StateFlow<AppVersion?> get() = _update.asStateFlow()

    private fun current(): AppVersion? =
        pick(siteVersion, panelVersion, BuildConfig.FATBEE_VERSION_CODE, BuildConfig.VERSION_NAME)

    fun saveNotices(list: List<Notice>) {
        kv.encode(KEY_NOTICES, JsonUtil.toJson(list))
        _notices.value = list
    }

    fun markAllSeen() {
        val max = _notices.value.maxOfOrNull { it.id } ?: return
        if (max > _seenId.value) {
            kv.encode(KEY_SEEN_ID, max)
            _seenId.value = max
        }
    }

    /** 还没弹过的“弹窗”公告（最新的一条） */
    fun nextPopup(): Notice? {
        val popped = poppedIds()
        return _notices.value.filter { it.isPopup && it.id !in popped }.maxByOrNull { it.id }
    }

    fun markPopped(id: Long) {
        kv.encode(KEY_POPPED, (poppedIds() + id).joinToString(","))
    }

    private fun poppedIds(): Set<Long> =
        kv.decodeString(KEY_POPPED).orEmpty().split(',').mapNotNull { it.trim().toLongOrNull() }.toSet()

    /** 面板后台填的版本号（同步时拿到的） */
    @Synchronized
    fun saveVersion(v: AppVersion?) {
        val flow = _update   // 先让它把存着的两份都读出来
        if (v == null) kv.removeValueForKey(KEY_VERSION) else kv.encode(KEY_VERSION, JsonUtil.toJson(v))
        panelVersion = v
        flow.value = current()
    }

    /** 官网版本文件里写的版本（FatbeeUpdate 读到的） */
    @Synchronized
    fun saveSiteVersion(v: AppVersion?) {
        val flow = _update
        if (v == null) kv.removeValueForKey(KEY_SITE_VERSION) else kv.encode(KEY_SITE_VERSION, JsonUtil.toJson(v))
        siteVersion = v
        flow.value = current()
    }

    /** 同一个版本一天最多自动弹一次（会员点了“稍后”，或者没理它，都算弹过）；“我的”页一直看得到 */
    fun shouldPromptUpdate(v: AppVersion): Boolean =
        promptDue(kv.decodeString(KEY_VERSION_PROMPTED), v.version, System.currentTimeMillis())

    fun markUpdatePrompted(v: AppVersion) {
        kv.encode(KEY_VERSION_PROMPTED, "${v.version}|${System.currentTimeMillis()}")
    }

    /**
     * 两个来源里挑一个给会员看：官网文件按内部版本号比（比当前大才算新），面板按版本号文字比。
     * 都说有新版本时用官网的（有更新说明），除非面板的版本号更高（文件忘了更新）。
     */
    internal fun pick(site: AppVersion?, panel: AppVersion?, localCode: Int, localName: String): AppVersion? {
        val s = site?.takeIf { it.versionCode > localCode }
        val p = panel?.takeIf { XboardApi.isNewer(it.version, localName) }
        return if (s != null && p != null && XboardApi.isNewer(p.version, s.version)) p else s ?: p
    }

    /** record 是上次弹窗的记录“版本号|时间”。换了版本、过了一天、或者手机时间被调回去了，都可以再弹 */
    internal fun promptDue(record: String?, version: String, now: Long): Boolean {
        if (record == null) return true
        val at = record.substringAfterLast('|', "").toLongOrNull() ?: return true
        if (record.substringBeforeLast('|') != version) return true
        return now - at >= DAY_MS || now < at
    }
}
