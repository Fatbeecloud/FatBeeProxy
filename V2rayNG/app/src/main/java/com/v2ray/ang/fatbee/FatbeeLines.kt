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
import com.v2ray.ang.util.JsonUtil
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 收藏的线路、最近用过的线路。记的是线路名字：订阅更新后线路编号会变，名字不会。
 * 只存在这部手机上，不传给面板。
 */
object FatbeeLines {
    private const val KEY_FAVORITES = "line_favorites"
    private const val KEY_RECENT = "line_recent"
    internal const val MAX_RECENT = 6
    /** 线路页上最多显示几条“最近用过” */
    internal const val SHOWN_RECENT = 3

    private val kv by lazy { MMKV.mmkvWithID("fatbee_prefs", MMKV.MULTI_PROCESS_MODE) }

    private val _favorites by lazy { MutableStateFlow(read(KEY_FAVORITES)) }
    /** 按收藏的先后 */
    val favorites: StateFlow<List<String>> get() = _favorites.asStateFlow()

    private val _recent by lazy { MutableStateFlow(read(KEY_RECENT)) }
    /** 最近用的在前 */
    val recent: StateFlow<List<String>> get() = _recent.asStateFlow()

    private fun read(key: String): List<String> =
        kv.decodeString(key)?.let { JsonUtil.fromJsonSafe(it, Array<String>::class.java) }?.toList().orEmpty()

    fun toggleFavorite(name: String) {
        val list = toggled(_favorites.value, name)
        kv.encode(KEY_FAVORITES, JsonUtil.toJson(list))
        _favorites.value = list
    }

    /** 连上了一条线路。在 VPN 服务的进程里叫，界面那边靠 [reload] 看到 */
    fun used(name: String?) {
        if (name.isNullOrBlank() || !FatbeeFeatures.show(Feature.FAVORITES)) return
        kv.encode(KEY_RECENT, JsonUtil.toJson(remembered(read(KEY_RECENT), name)))
    }

    /** 连接状态变了、回到前台时重新读一次最近用过的 */
    fun reload() {
        _recent.value = read(KEY_RECENT)
    }

    /** 调试版演示页用，不存 */
    internal fun demo(favorites: List<String>, recent: List<String>) {
        _favorites.value = favorites
        _recent.value = recent
    }

    // ---------- 规则（单独拿出来，方便单元测试） ----------

    internal fun toggled(list: List<String>, name: String): List<String> = if (name in list) list - name else list + name

    internal fun remembered(list: List<String>, name: String): List<String> = (listOf(name) + (list - name)).take(MAX_RECENT)

    /** “常用线路”里显示哪些：先收藏的，再最近用过的（不重复，也不列正在用的）。已经不在套餐里的线路跳过 */
    internal fun <T : Any> shown(favorites: List<String>, recent: List<String>, rows: List<T>, current: String?, nameOf: (T) -> String): Pair<List<T>, List<T>> {
        val byName = rows.groupBy(nameOf)
        val liked = favorites.mapNotNull { byName[it]?.firstOrNull() }
        val used = recent.filter { it !in favorites && it != current }.mapNotNull { byName[it]?.firstOrNull() }.take(SHOWN_RECENT)
        return liked to used
    }
}
