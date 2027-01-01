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

import com.google.gson.JsonObject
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

/** 一组推荐线路，按站长填的优先级。lines 是线路名，跟订阅里的完全一样；title 是后台写的名字，空着用内置的 */
data class LineGroup(val code: String, val lines: List<String>, val title: PanelText = PanelText())

/** 一组跟手机里的线路对上之后 */
internal data class ShownGroup<T>(val group: LineGroup, val rows: List<T>)

/** 节点页上的一格：[rows] 是点了要列出来的线路。“所有节点”的 [code] 是 [FatbeeLineGroups.ALL] */
internal data class NodeTab<T>(val code: String, val title: PanelText, val rows: List<T>)

/** 今天给一家运营商推荐的那条：[title] 是后台写的名字（空着用内置的），[line] 是线路名 */
data class DailyLine(val code: String, val title: PanelText, val line: String)

/** 每日推荐：标题和几行，先后照面板给的 */
data class DailyLines(val title: PanelText, val items: List<DailyLine>)

/**
 * 节点页的“推荐节点”（站长 2026-12-31）：电信、联通、移动、三网、AI 各一组，每组有哪些线路、叫什么、先后都由站长在后台定。
 * 读面板 GET /api/v1/fatbee/line-groups（要登录），不从线路名字里猜。点一格只是换列表，不改当前线路（见 [tabs]）。
 *
 * 以前的测试包点一家运营商就是“跟着这一家走”（[picked]、[following]），每次重新连接用这一组最新的第一条。这一版没有这个入口了，
 * 留下的记号启动时清掉（见 [dropOldFollow]）。
 */
object FatbeeLineGroups {
    private const val KEY_GROUPS = "line_groups"
    /** “所有节点”这一格：App 自己的，不在接口里 */
    const val ALL = "all"
    private const val KEY_TAB = "node_tab"
    private const val KEY_PICKED = "line_group_picked"
    /** 会员点运营商的时间；0 = 没点过，或者后来自己挑了线路 */
    private const val KEY_FOLLOW_AT = "line_group_follow_at"
    private const val RESUME_INTERVAL_MS = 60_000L
    /** 打开线路页时：来回切页面不重复问，站长刚改的又很快看得到 */
    const val OPEN_INTERVAL_MS = 10_000L
    /** 旧面板不给专线名单时，名字里有这几个字的算专线 */
    private const val PREMIUM_WORD = "专-"
    /** 旧面板没有每日推荐时，用这三家的第一条拼 */
    private val CARRIERS = listOf("telecom", "mobile", "unicom")

    private val kv by lazy { MMKV.mmkvWithID("fatbee_prefs", MMKV.MULTI_PROCESS_MODE) }

    private val _daily by lazy { MutableStateFlow(storedDaily()) }
    /** 每日推荐；跟 [saved] 一样，这次没读到就还是上次的。null = 没有 */
    val daily: StateFlow<DailyLines?> get() = _daily.asStateFlow()

    /** 只给调试版演示页用：摆出来的专线名单 */
    private var demoPremium: List<String>? = null

    private val _picked by lazy { MutableStateFlow(kv.decodeString(KEY_PICKED)) }
    /** 会员上次选的是哪一家（记在这部手机上）；没选过是 null */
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
    private fun storedDaily(): DailyLines? = kv.decodeString(KEY_GROUPS)?.let(::parseDaily)

    private val _tab by lazy { MutableStateFlow(kv.decodeString(KEY_TAB)) }
    /** 会员上次在节点页点的是哪一格（记在这部手机上）；没点过是 null */
    val tab: StateFlow<String?> get() = _tab.asStateFlow()

    /** 换一格只是换列表：不改当前线路，不断开 */
    fun chooseTab(code: String) {
        kv.encode(KEY_TAB, code)
        _tab.value = code
    }

    /** 会员能用的专线（线路名）；null = 从没读到过，或者旧面板不给。从存储里现读：后台更新线路、VPN 服务都在别的进程里 */
    private fun premium(): List<String>? = demoPremium ?: kv.decodeString(KEY_GROUPS)?.let(::parsePremium)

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
     * 每次启动叫一次。这一版已经没有“跟着某一家走”的入口，以前的测试包留下的记号要清掉，不然每次重新连接线路会自己变
     */
    fun dropOldFollow() {
        if (kv.containsKey(KEY_FOLLOW_AT)) unfollow()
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

    /** 还没有选中的线路（刚登录），或者选中的那条没有了：选过运营商的用那一家的默认线路，没选过的先用专线；都没有是 null */
    internal fun defaultAmong(lines: List<SavedLine>): String? = runCatching {
        defaultLine(stored(), lines.map { it.first to it.second.remarks }) ?: firstPremium(premium(), lines)
    }.getOrNull()

    /** 会员套餐里的线路：编号和名字 */
    private fun memberLines(): List<Pair<String, String>> =
        FatbeeSession.subscriptionId?.let { MmkvManager.decodeServerList(it) }.orEmpty()
            .mapNotNull { id -> MmkvManager.decodeServerConfig(id)?.let { id to it.remarks } }

    /** 回到前台、打开线路页时调用：[minGapMs] 内只真的拉一次。阻塞调用，要在后台线程里用 */
    fun autoRefresh(minGapMs: Long = RESUME_INTERVAL_MS) {
        val now = System.currentTimeMillis()
        if (lastAt != 0L && now - lastAt in 0 until minGapMs) return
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
            // 只是一时没读到的，还显示刚才那份：连着的时候网络抖一下，推荐不会忽然没了
            if (fresh != null || missing) {
                // 存一份给“自动换线”、更新线路时用（在另一个进程里，线路断的时候也拉不到）。站长关了推荐、没有分组，专线名单照样要存
                if (fresh != null) kv.encode(KEY_GROUPS, text) else kv.removeValueForKey(KEY_GROUPS)
            }
            _saved.value = stored()
            _daily.value = storedDaily()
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
        _daily.value = null
        demoPremium = null
        _saved.value = emptyList()
        lastAt = 0L
    }

    /** 调试版演示页用：直接摆出来，不存；会员当作还没选过运营商 */
    internal fun demo(list: List<LineGroup>, today: DailyLines?, best: List<String>?) {
        unfollow()
        kv.removeValueForKey(KEY_PICKED)
        _picked.value = null
        kv.removeValueForKey(KEY_TAB)
        _tab.value = null
        _daily.value = today
        demoPremium = best
        _saved.value = list
    }

    /** 手机里的这些线路，哪些是专线 */
    fun <T : Any> premiumAmong(rows: List<T>, nameOf: (T) -> String): List<T> = premiumOf(premium(), rows, nameOf)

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
            LineGroup(code, lines, titleOf(o))
        }.distinctBy { it.code }
    }

    private fun titleOf(o: JsonObject) = FatbeeFeatures.textOf(o.get("title")?.takeIf { it.isJsonObject }?.asJsonObject)

    private fun dataOf(text: String): JsonObject? =
        runCatching { JsonParser.parseString(text).asJsonObject.get("data").asJsonObject }.getOrNull()

    /**
     * 今天的推荐。没有代码、没有线路的那家跳过；一家都没有、站长关掉了（daily 是 null）返回 null。
     * 旧面板没有 daily 这一项：用三家的第一条拼，名字用内置的。
     */
    internal fun parseDaily(text: String): DailyLines? {
        val data = dataOf(text) ?: return null
        if (!data.has("daily")) {
            val groups = parse(text).orEmpty()
            val items = CARRIERS.mapNotNull { code ->
                groups.firstOrNull { it.code == code }?.lines?.firstOrNull()?.let { DailyLine(code, PanelText(), it) }
            }
            return if (items.isEmpty()) null else DailyLines(PanelText(), items)
        }
        val daily = data.get("daily").takeIf { it.isJsonObject }?.asJsonObject ?: return null
        val items = daily.get("items")?.takeIf { it.isJsonArray }?.asJsonArray?.mapNotNull { el ->
            val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val code = o.str("code")?.trim()?.ifEmpty { null } ?: return@mapNotNull null
            val line = o.get("line")?.takeIf { it.isJsonObject }?.asJsonObject?.str("name")?.ifEmpty { null } ?: return@mapNotNull null
            DailyLine(code, titleOf(o), line)
        }.orEmpty().distinctBy { it.code }
        return if (items.isEmpty()) null else DailyLines(titleOf(daily), items)
    }

    /** 专线名单。旧面板没有这一项是 null，跟“一条专线都没有”（空的）不一样 */
    internal fun parsePremium(text: String): List<String>? =
        dataOf(text)?.get("premium")?.takeIf { it.isJsonArray }?.asJsonArray
            ?.mapNotNull { el -> el.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString?.ifEmpty { null } }

    /** [names] 是 null（旧面板）就看名字里有没有“专-” */
    internal fun <T : Any> premiumOf(names: List<String>?, rows: List<T>, nameOf: (T) -> String): List<T> =
        if (names == null) rows.filter { PREMIUM_WORD in nameOf(it) }
        else match(listOf(LineGroup("premium", names)), rows, nameOf).firstOrNull()?.rows.orEmpty()

    /** 专线里的第一条，先后照面板给的；没有专线是 null */
    internal fun firstPremium(names: List<String>?, lines: List<SavedLine>): String? =
        premiumOf(names, lines) { it.second.remarks }.firstOrNull()?.first

    /**
     * 节点页的格子（站长 2026-12-31）：先后照面板，“所有节点”永远最后、一直在。
     * 每日推荐的那条排在自己那组最前，组里没有它也加进去；手机里一条都对不上的组不给；不认识的代码跳过。
     */
    internal fun <T : Any> tabs(groups: List<LineGroup>, daily: DailyLines?, rows: List<T>, nameOf: (T) -> String): List<NodeTab<T>> {
        val matched = match(groups, rows, nameOf).associate { it.group.code to it.rows }
        val items = daily?.items.orEmpty()
        val known = (groups + items.filter { i -> groups.none { it.code == i.code } }.map { LineGroup(it.code, emptyList()) })
            .filter { it.code != ALL && builtInTitle(it.code) != null }
        return known.mapNotNull { g ->
            val first = items.firstOrNull { it.code == g.code }
                ?.let { match(listOf(LineGroup(it.code, listOf(it.line))), rows, nameOf).firstOrNull()?.rows?.first() }
            val list = (listOfNotNull(first) + matched[g.code].orEmpty()).distinct()
            if (list.isEmpty()) null else NodeTab(g.code, g.title, list)
        } + NodeTab(ALL, PanelText(), rows)
    }

    /** 现在列哪一格：上次点的；没点过、那一格没了，用第一格（一组都没有时第一格就是“所有节点”） */
    internal fun <T> openTab(tabs: List<NodeTab<T>>, chosen: String?): NodeTab<T> = tabs.firstOrNull { it.code == chosen } ?: tabs.first()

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

    /** 面板没写名字时用的内置名字；不认识的代码返回 null */
    internal fun builtInTitle(code: String): Int? = when (code) {
        "telecom" -> R.string.fatbee_group_telecom
        "unicom" -> R.string.fatbee_group_unicom
        "mobile" -> R.string.fatbee_group_mobile
        "general" -> R.string.fatbee_group_general
        "ai" -> R.string.fatbee_group_ai
        ALL -> R.string.fatbee_all_lines
        else -> null
    }
}
