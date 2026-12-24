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
import com.v2ray.ang.handler.MmkvManager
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
 *
 * 会员点一下运营商，就用这一组的第一条（站长在后台填 1 的那条），直接点连接就行。之后每次重新连接都按最新的第一条来，
 * 直到会员自己点了别的线路；再点一次运营商又恢复。正在连着的时候不会因为站长改了优先级而断开。
 * 第一条连不上，就用这一组的下一条（见 [FailoverRunner.afterConnect]）。
 */
object FatbeeLineGroups {
    private const val KEY_GROUPS = "line_groups"
    private const val KEY_PICKED = "line_group_picked"
    /** 会员点运营商的时间；0 = 没点过，或者后来自己挑了线路 */
    private const val KEY_FOLLOW_AT = "line_group_follow_at"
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

    private val _saved by lazy { MutableStateFlow(stored()) }
    /** 手机里存着的分组：这次没读到，就还是上次的。算默认线路用它，跟 VPN 服务那边用的是同一份 */
    val saved: StateFlow<List<LineGroup>> get() = _saved.asStateFlow()

    private val _following by lazy { MutableStateFlow(kv.decodeLong(KEY_FOLLOW_AT, 0L) > 0L) }
    /** 现在是不是在用会员选的那一组的默认线路；自己挑了线路就不是 */
    val following: StateFlow<Boolean> get() = _following.asStateFlow()

    @Volatile
    private var lastAt = 0L

    private fun stored(): List<LineGroup> = kv.decodeString(KEY_GROUPS)?.let(::parse).orEmpty()

    /** 会员选了运营商：从现在起用这一组的第一条 */
    fun pick(code: String) {
        kv.encode(KEY_PICKED, code)
        kv.encode(KEY_FOLLOW_AT, System.currentTimeMillis())
        FatbeeFailover.forgetSwitchBack()
        _picked.value = code
        _following.value = true
    }

    /** 会员自己挑了线路：一直用他挑的，直到他重新选运营商 */
    fun unfollow() {
        kv.removeValueForKey(KEY_FOLLOW_AT)
        _following.value = false
    }

    /**
     * 下次连接默认用哪条，返回线路编号。没选过运营商、自己挑了线路、那一组没有了、一条都对不上，都是 null（照旧用选中的那条）。
     * 刚被“线路断了自动换”换走的，先不换回那条断的（见 [FatbeeFailover.switchedAway]）。
     * [lines] 是手机里的线路：编号和名字。界面和 VPN 服务都问这一处，显示的和真连的才会一样。
     */
    fun defaultLine(groups: List<LineGroup>, lines: List<Pair<String, String>>): String? {
        val since = kv.decodeLong(KEY_FOLLOW_AT, 0L)
        if (since <= 0L || FatbeeFailover.switchedAway(since)) return null
        return ofGroup(groups, kv.decodeString(KEY_PICKED), lines) { it.second }.firstOrNull()?.first
    }

    /** 新连一次之前叫（在 VPN 服务的进程里）：站长改过优先级的话，换成最新的第一条。出什么错都不能耽误连接 */
    fun useDefaultLine() {
        runCatching {
            val guid = defaultLine(stored(), memberLines()) ?: return
            if (guid == MmkvManager.getSelectServer()) return
            LogUtil.i(AppConfig.TAG, "FatBee: using the default line of the picked group")
            MmkvManager.setSelectServer(guid)
        }.onFailure { LogUtil.w(AppConfig.TAG, "FatBee: default line not applied", it) }
    }

    /** 更新线路时，选中的那条没有了：选过运营商的，用这些新线路里的默认线路；没选过是 null */
    internal fun defaultAmong(lines: List<SavedLine>): String? =
        runCatching { defaultLine(stored(), lines.map { it.first to it.second.remarks }) }.getOrNull()

    /** 会员套餐里的线路：编号和名字 */
    private fun memberLines(): List<Pair<String, String>> =
        FatbeeSession.subscriptionId?.let { MmkvManager.decodeServerList(it) }.orEmpty()
            .mapNotNull { id -> MmkvManager.decodeServerConfig(id)?.let { id to it.remarks } }

    /** 回到前台时调用：1 分钟内只真的拉一次。阻塞调用，要在后台线程里用 */
    fun autoRefresh() {
        val now = System.currentTimeMillis()
        if (lastAt != 0L && now - lastAt in 0 until RESUME_INTERVAL_MS) return
        refresh()
    }

    /** 拉一次。阻塞调用，要在后台线程里用 */
    fun refresh() {
        lastAt = System.currentTimeMillis()
        fun auth() = if (BuildConfig.DEBUG && FatbeeAppNotices.debugPanel != null) "Bearer demo" else FatbeeSession.authData
        val token = auth()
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
        // 等面板回话的时候会员退出了、换了账号，就不存
        FatbeeSession.ifStill(token, ::auth) {
            _head.value = text?.let(::parseHead) ?: LineGroupsHead()
            _groups.value = fresh.orEmpty()
            // 存一份给“自动换线”用（它在另一个进程里，线路断的时候也拉不到）。只是一时没读到的，留着上次那份
            if (fresh != null && fresh.isNotEmpty()) kv.encode(KEY_GROUPS, text) else if (fresh != null || missing) kv.removeValueForKey(KEY_GROUPS)
            _saved.value = stored()
        }
    }

    /** 线路列表更新后叫：面板每天换名字上的标记、站长会改优先级，跟着重读一次。后台定时更新时 App 没打开，也靠它拿到最新的第一条 */
    fun follow(subscriptionId: String) {
        if (subscriptionId == FatbeeSession.subscriptionId) runCatching { autoRefresh() }
    }

    /** 自动换线用：会员选的那一组里有哪些线路（编号），按优先级。没选过组、没有分组就是空的 */
    fun preferredLines(): List<String> =
        ofGroup(stored(), kv.decodeString(KEY_PICKED), memberLines()) { it.second }.map { it.first }

    /** 选中的这条是按会员选的运营商定的（包括从第一条换到了下一条的），不是他自己挑的 */
    fun chosenByGroup(selected: String?): Boolean =
        kv.decodeLong(KEY_FOLLOW_AT, 0L) > 0L && selected in preferredLines()

    /** 退出登录：别的账号能用的线路不一样，分组清掉（选了哪一组按手机记，留着） */
    fun clear() {
        kv.removeValueForKey(KEY_GROUPS)
        _groups.value = emptyList()
        _saved.value = emptyList()
        lastAt = 0L
    }

    /** 调试版演示页用：直接摆出来，不存；会员当作还没选过运营商 */
    internal fun demo(list: List<LineGroup>, head: LineGroupsHead = LineGroupsHead()) {
        unfollow()
        kv.removeValueForKey(KEY_PICKED)
        _picked.value = null
        _head.value = head
        _groups.value = list
        _saved.value = list
    }

    // ---------- 规则（单独拿出来，方便单元测试） ----------

    /** 看不懂返回 null。组和线路的顺序都照面板给的（面板已经按站长填的优先级排好）；没有代码的组、没有名字的线路跳过 */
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

    /**
     * 用名字跟手机里的线路对上，对不上的跳过；一条都对不上的组不显示。先认完全一样的。
     * 面板每天会换名字后面的流量标记（🟢🟡🔴）、加减 👑⭐，分组和线路又不是同一刻读的，所以去掉标记后一样、
     * 而且只有一条的也算，不然第一条会被当成没有了、错用第二条。这条线要是分组里另有名字对得上，就不算。
     */
    internal fun <T : Any> match(groups: List<LineGroup>, rows: List<T>, nameOf: (T) -> String): List<ShownGroup<T>> {
        val byName = rows.groupBy(nameOf)
        val named = groups.flatMap { it.lines }.toSet()
        val byWords = rows.filter { nameOf(it) !in named }.groupBy { FatbeeLines.plain(nameOf(it)) }
        fun find(name: String): T? = byName[name]?.first()
            ?: FatbeeLines.plain(name).takeIf { it.isNotEmpty() }?.let { byWords[it]?.singleOrNull() }
        return groups.map { g -> ShownGroup(g, g.lines.mapNotNull(::find).distinct()) }.filter { it.rows.isNotEmpty() }
    }

    /** 某一组里手机上有的线路，按优先级；第一条就是默认线路 */
    internal fun <T : Any> ofGroup(groups: List<LineGroup>, code: String?, rows: List<T>, nameOf: (T) -> String): List<T> =
        match(groups, rows, nameOf).firstOrNull { it.group.code == code }?.rows.orEmpty()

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
