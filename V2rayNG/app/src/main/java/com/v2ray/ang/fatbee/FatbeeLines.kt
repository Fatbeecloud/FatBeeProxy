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

import com.google.gson.JsonParser
import com.tencent.mmkv.MMKV
import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.fatbee.XboardApi.str
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.util.JsonUtil
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest

/**
 * 记住的一条线路。[id] 是“连到哪里”算出来的记号，线路改名也不变；[place] 是不含端口的记号
 * （端口写成一段范围的线路，面板每次给的端口是随机挑的）。旧版只记了名字，那两样是空的。
 */
data class LineMark(val name: String, val id: String = "", val place: String = "")

/** 正在连的线路跟手机里现在存的比：没变 / 只有端口变了 / 地址、密钥等变了 */
enum class LineChange { NONE, PORT, OTHER }

/**
 * 收藏的线路、最近用过的线路。认的是线路本身，不是名字：站长会改线路名，面板还可能把流量档位写进名字、每天变。
 * 只存在这部手机上，不传给面板。
 */
object FatbeeLines {
    private const val KEY_FAVORITES = "line_favorites"
    private const val KEY_RECENT = "line_recent"
    internal const val MAX_RECENT = 6
    /** 线路页上最多显示几条“最近用过” */
    internal const val SHOWN_RECENT = 3

    private val kv by lazy { MMKV.mmkvWithID("fatbee_prefs", MMKV.MULTI_PROCESS_MODE) }

    private val _favorites by lazy { MutableStateFlow(parse(kv.decodeString(KEY_FAVORITES))) }
    /** 按收藏的先后 */
    val favorites: StateFlow<List<LineMark>> get() = _favorites.asStateFlow()

    private val _recent by lazy { MutableStateFlow(parse(kv.decodeString(KEY_RECENT))) }
    /** 最近用的在前 */
    val recent: StateFlow<List<LineMark>> get() = _recent.asStateFlow()

    /** 点星星。[rows] 是会员现在的全部线路 */
    fun toggleFavorite(line: ProfileItem, rows: List<ProfileItem>) =
        edit(KEY_FAVORITES, _favorites) { toggled(it, mark(line), rows.map(::mark)) }

    /** 连上了一条线路。在 VPN 服务的进程里叫，界面那边靠 [reload] 看到 */
    fun used(line: ProfileItem?) {
        if (line == null || line.remarks.isBlank() || !FatbeeFeatures.show(Feature.FAVORITES)) return
        edit(KEY_RECENT, _recent) { remembered(it, mark(line)) }
    }

    /**
     * 线路列表更新前后都叫一次：改了名的跟着改，旧版只记了名字的补上记号。
     * 更新前先对一遍，名字还是旧的，一定对得上；更新后再对一遍，就算改了名也认得。
     */
    fun follow(rows: List<ProfileItem>) {
        if (rows.isEmpty()) return
        val lines = rows.map(::mark)
        edit(KEY_FAVORITES, _favorites) { followed(it, lines) }
        edit(KEY_RECENT, _recent) { followed(it, lines) }
    }

    /** 同上，线路从手机里现读。只管 App 自己那条订阅；出什么错都不能耽误更新线路 */
    fun follow(subscriptionId: String) {
        if (subscriptionId != FatbeeSession.subscriptionId) return
        runCatching { follow(MmkvManager.decodeServerList(subscriptionId).mapNotNull { MmkvManager.decodeServerConfig(it) }) }
            .onFailure { LogUtil.w(AppConfig.TAG, "FatBee: saved lines not updated", it) }
    }

    /** 连接状态变了、回到前台时重新读一次（VPN 服务、后台更新线路都在别的进程里写） */
    fun reload() {
        _favorites.value = parse(kv.decodeString(KEY_FAVORITES))
        _recent.value = parse(kv.decodeString(KEY_RECENT))
    }

    /** 读出来改完再写回去，几个进程不会互相盖掉 */
    @Synchronized
    private fun edit(key: String, shown: MutableStateFlow<List<LineMark>>, change: (List<LineMark>) -> List<LineMark>) {
        kv.lock()
        try {
            val old = parse(kv.decodeString(key))
            val new = change(old)
            if (new != old) kv.encode(key, JsonUtil.toJson(new))
            shown.value = new
        } finally {
            kv.unlock()
        }
    }

    /** 调试版演示页用：照旧版的样子只存名字，页面打开后应当自动转成新的 */
    internal fun demo(favorites: List<String>, recent: List<String>) {
        kv.encode(KEY_FAVORITES, JsonUtil.toJson(favorites))
        kv.encode(KEY_RECENT, JsonUtil.toJson(recent))
        reload()
    }

    /** 一条线路的记号。不含会员的密钥：会员重置订阅后密钥会变，线路还是那条 */
    fun mark(p: ProfileItem): LineMark {
        if (p.server.isNullOrBlank()) return LineMark(p.remarks)
        val place = listOf(p.configType.name, p.server, p.network, p.security, p.sni, p.host, p.path, p.serviceName, p.publicKey)
            .joinToString("|") { it.orEmpty() }
        return LineMark(p.remarks, id = digest("$place|${p.serverPort.orEmpty()}"), place = digest(place))
    }

    /** 只看连接用得到的，只改了名字不算。同一台服务器上的两条线路可能只差端口：去掉标记后名字也一样，才当是同一条换了端口 */
    internal fun changeOf(using: ProfileItem, now: ProfileItem): LineChange {
        val a = using.duplicateIdentity()
        val b = now.duplicateIdentity()
        return when {
            a == b -> LineChange.NONE
            a.copy(serverPort = b.serverPort) == b && plain(using.remarks) == plain(now.remarks) -> LineChange.PORT
            else -> LineChange.OTHER
        }
    }

    private fun digest(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).take(8).joinToString("") { "%02x".format(it) }

    // ---------- 规则（单独拿出来，方便单元测试） ----------

    /** 旧版存的是一串名字，新版存的是名字加记号，两种都认；看不懂的跳过 */
    internal fun parse(text: String?): List<LineMark> {
        val array = runCatching { JsonParser.parseString(text.orEmpty()).asJsonArray }.getOrNull() ?: return emptyList()
        return array.mapNotNull { el ->
            when {
                el.isJsonPrimitive -> LineMark(el.asString)
                el.isJsonObject -> el.asJsonObject.let { LineMark(it.str("name").orEmpty(), it.str("id").orEmpty(), it.str("place").orEmpty()) }
                else -> null
            }?.takeIf { it.name.isNotBlank() }
        }
    }

    /**
     * 记住的这条是现在的哪一条，返回位置，没有是 -1。先认记号，再认名字（线路搬了服务器）；
     * 都对不上就比去掉标记的名字，再比不含端口的记号，这两样要刚好只有一条才算，免得认到别的线路上。
     */
    internal fun find(mark: LineMark, lines: List<LineMark>): Int {
        if (mark.id.isNotEmpty()) {
            val same = lines.indices.filter { lines[it].id == mark.id }
            (same.firstOrNull { lines[it].name == mark.name } ?: same.singleOrNull())?.let { return it }
        }
        lines.indexOfFirst { it.name == mark.name }.takeIf { it >= 0 }?.let { return it }
        val words = plain(mark.name)
        if (words.isNotEmpty()) lines.indices.singleOrNull { plain(lines[it].name) == words }?.let { return it }
        return if (mark.place.isEmpty()) -1 else lines.indices.singleOrNull { lines[it].place == mark.place } ?: -1
    }

    /** 名字里只留文字和数字：国旗、👑、⭐、🟢 这些标记和空格都去掉 */
    internal fun plain(name: String): String = buildString {
        name.codePoints().forEach { if (Character.isLetterOrDigit(it)) appendCodePoint(it) }
    }

    /** 收藏过就取消，没收藏就加上 */
    internal fun toggled(list: List<LineMark>, line: LineMark, lines: List<LineMark>): List<LineMark> {
        val rest = list.filterNot { m -> find(m, lines).let { it >= 0 && lines[it] == line } }
        return if (rest.size < list.size) rest else list + line
    }

    internal fun remembered(list: List<LineMark>, line: LineMark): List<LineMark> =
        (listOf(line) + list.filterNot { it.name == line.name || (it.id.isNotEmpty() && it.id == line.id) }).take(MAX_RECENT)

    /** 认得出的换成现在的名字和记号；认不出的原样留着（可能只是暂时下架，回来了还在） */
    internal fun followed(list: List<LineMark>, lines: List<LineMark>): List<LineMark> =
        list.map { m -> find(m, lines).let { if (it >= 0) lines[it] else m } }.distinct()

    /** 线路页上显示哪些：先收藏的，再最近用过的（不重复，也不列正在用的）。已经不在套餐里的线路跳过 */
    internal fun <T : Any> shown(favorites: List<LineMark>, recent: List<LineMark>, rows: List<T>, current: T?, markOf: (T) -> LineMark): Pair<List<T>, List<T>> {
        val lines = rows.map(markOf)
        val liked = favorites.map { find(it, lines) }.filter { it >= 0 }.distinct()
        val used = recent.map { find(it, lines) }.filter { it >= 0 && it !in liked && rows[it] != current }.distinct().take(SHOWN_RECENT)
        return liked.map(rows::get) to used.map(rows::get)
    }
}
