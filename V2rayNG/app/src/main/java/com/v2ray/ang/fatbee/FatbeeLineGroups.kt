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
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.R
import com.v2ray.ang.fatbee.XboardApi.str
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Request

/** 一组推荐线路。lines 是线路名，跟订阅里的完全一样 */
data class LineGroup(val code: String, val title: PanelText, val desc: PanelText, val lines: List<String>)

/** 整块推荐区的标题和说明，后台能改；标题空着用内置的，说明空着不显示 */
data class LineGroupsHead(val title: PanelText = PanelText(), val desc: PanelText = PanelText())

/** 面板给的组和手机里的线路对上之后，要显示的一组 */
data class ShownGroup<T>(val group: LineGroup, val rows: List<T>)

/**
 * 线路页最上面的“推荐线路”（站长 2026-12-24）：电信 / 联通 / 移动 / 通用。
 * 哪条线路进哪组由站长在后台给每条线路选，读面板 GET /api/v1/fatbee/line-groups（要登录），不从线路名字里猜。
 * 404、出错、没有分组：什么都不显示，线路页跟以前一模一样。
 */
object FatbeeLineGroups {
    private const val KEY_GROUPS = "line_groups"
    private const val KEY_PICKED = "line_group_picked"
    private const val RESUME_INTERVAL_MS = 60_000L

    private val kv by lazy { MMKV.mmkvWithID("fatbee_prefs", MMKV.MULTI_PROCESS_MODE) }

    private val _groups = MutableStateFlow<List<LineGroup>>(emptyList())
    /** 这次打开 App 读到的分组；还没读到、读不到都是空的 */
    val groups: StateFlow<List<LineGroup>> get() = _groups.asStateFlow()

    private val _head = MutableStateFlow(LineGroupsHead())
    val head: StateFlow<LineGroupsHead> get() = _head.asStateFlow()

    private val _picked by lazy { MutableStateFlow(kv.decodeString(KEY_PICKED)) }
    /** 会员上次选的组（记在这部手机上）；没选过是 null */
    val picked: StateFlow<String?> get() = _picked.asStateFlow()

    @Volatile
    private var lastAt = 0L

    fun pick(code: String) {
        kv.encode(KEY_PICKED, code)
        _picked.value = code
    }

    /** 回到前台时调用：1 分钟内只真的拉一次。阻塞调用，要在后台线程里用 */
    fun autoRefresh() {
        val now = System.currentTimeMillis()
        if (lastAt != 0L && now - lastAt in 0 until RESUME_INTERVAL_MS) return
        refresh()
    }

    /** 拉一次。阻塞调用，要在后台线程里用 */
    fun refresh() {
        lastAt = System.currentTimeMillis()
        val token = if (BuildConfig.DEBUG && FatbeeAppNotices.debugPanel != null) "Bearer demo" else FatbeeSession.authData
        val panel = FatbeeAppNotices.debugPanel?.takeIf { BuildConfig.DEBUG } ?: FatbeeConfig.PANEL_URL
        if (token.isNullOrBlank() || panel.isBlank()) return
        var missing = false
        val text = try {
            val request = Request.Builder()
                .url("$panel/api/v1/fatbee/line-groups")
                .get()
                .header("Accept", "application/json")
                .header("Content-Language", XboardApi.language())
                .header("Authorization", token)
                .build()
            XboardApi.execute(request) { it }
        } catch (e: Exception) {
            val code = (e as? XboardException)?.httpCode
            missing = code == 404
            LogUtil.i(AppConfig.TAG, "FatBee: line groups not read (${code ?: e.javaClass.simpleName})")
            null
        }
        val fresh = text?.let(::parse)
        _head.value = text?.let(::parseHead) ?: LineGroupsHead()
        _groups.value = fresh.orEmpty()
        // 存一份给“自动换线”用（它在另一个进程里，线路断的时候也拉不到）。只是一时没读到的，留着上次那份
        if (fresh != null && fresh.isNotEmpty()) kv.encode(KEY_GROUPS, text) else if (fresh != null || missing) kv.removeValueForKey(KEY_GROUPS)
    }

    /** 自动换线用：会员选的那一组里有哪些线路名。没选过组、没有分组就是空的 */
    fun preferredNames(): Set<String> {
        val code = kv.decodeString(KEY_PICKED) ?: return emptySet()
        return kv.decodeString(KEY_GROUPS)?.let(::parse).orEmpty().firstOrNull { it.code == code }?.lines.orEmpty().toSet()
    }

    /** 退出登录：别的账号能用的线路不一样，分组清掉（选了哪一组按手机记，留着） */
    fun clear() {
        kv.removeValueForKey(KEY_GROUPS)
        _groups.value = emptyList()
        lastAt = 0L
    }

    /** 调试版演示页用：直接摆出来，不存 */
    internal fun demo(list: List<LineGroup>, head: LineGroupsHead = LineGroupsHead()) {
        _head.value = head
        _groups.value = list
    }

    // ---------- 规则（单独拿出来，方便单元测试） ----------

    /** 看不懂返回 null。顺序照面板给的；没有代码的组、没有名字的线路跳过 */
    internal fun parse(text: String): List<LineGroup>? {
        val data = runCatching { JsonParser.parseString(text).asJsonObject.get("data") }.getOrNull()
            ?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
        val groups = data.get("groups")?.takeIf { it.isJsonArray }?.asJsonArray ?: return null
        return groups.mapNotNull { el ->
            val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val code = o.str("code")?.trim()?.ifEmpty { null } ?: return@mapNotNull null
            val lines = o.get("lines")?.takeIf { it.isJsonArray }?.asJsonArray?.mapNotNull { line ->
                line.takeIf { it.isJsonObject }?.asJsonObject?.str("name")?.ifEmpty { null }
            }.orEmpty().distinct()
            LineGroup(
                code = code,
                title = FatbeeFeatures.textOf(o.get("title")?.takeIf { it.isJsonObject }?.asJsonObject),
                desc = FatbeeFeatures.textOf(o.get("desc")?.takeIf { it.isJsonObject }?.asJsonObject),
                lines = lines,
            )
        }.distinctBy { it.code }
    }

    /** 整块的标题和说明（面板 2026-12-24 加的）；没有就是空的 */
    internal fun parseHead(text: String): LineGroupsHead {
        val data = runCatching { JsonParser.parseString(text).asJsonObject.get("data").asJsonObject }.getOrNull() ?: return LineGroupsHead()
        fun part(key: String) = FatbeeFeatures.textOf(data.get(key)?.takeIf { it.isJsonObject }?.asJsonObject)
        return LineGroupsHead(part("title"), part("desc"))
    }

    /** 用名字跟手机里的线路对上：完全一样才算，对不上的跳过；一条都对不上的组不显示 */
    internal fun <T : Any> match(groups: List<LineGroup>, rows: List<T>, nameOf: (T) -> String): List<ShownGroup<T>> {
        val byName = rows.groupBy(nameOf)
        return groups.map { g -> ShownGroup(g, g.lines.mapNotNull { byName[it]?.firstOrNull() }) }.filter { it.rows.isNotEmpty() }
    }

    /** 现在显示哪一组：会员上次选的；没选过、或者那组没有了，就第一组 */
    internal fun <T> current(shown: List<ShownGroup<T>>, picked: String?): ShownGroup<T>? =
        shown.firstOrNull { it.group.code == picked } ?: shown.firstOrNull()

    /** 面板没写组名时用的内置名字；不认识的组返回 null */
    internal fun builtInTitle(code: String): Int? = when (code) {
        "telecom" -> R.string.fatbee_group_telecom
        "unicom" -> R.string.fatbee_group_unicom
        "mobile" -> R.string.fatbee_group_mobile
        "general" -> R.string.fatbee_group_general
        else -> null
    }
}
