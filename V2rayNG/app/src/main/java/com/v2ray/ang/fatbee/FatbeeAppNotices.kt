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

import com.google.gson.JsonArray
import com.google.gson.JsonParser
import com.tencent.mmkv.MMKV
import com.v2ray.ang.AppConfig
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.fatbee.XboardApi.long
import com.v2ray.ang.fatbee.XboardApi.str
import com.v2ray.ang.util.JsonUtil
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Request
import java.io.IOException
import java.time.Instant
import java.time.ZoneId

/**
 * “今日促销/公告”里的一条：站长在后台“用户福利及返佣 → APP端公告”里按 App 发的 Markdown 消息。
 * 时间都是 unix 秒。rev 从 1 开始，站长每改一次标题或正文加 1。
 * 面板另给的 html 不用：正文由 FatbeeMarkdown 自己画成带格式的文字，不跑任何网页代码。
 */
data class AppNotice(
    val id: Long,
    val title: String,
    val body: String,
    val rev: Int,
    val publishedAt: Long,
    val updatedAt: Long,
)

/**
 * 读面板 GET /api/v1/fatbee/app-notices?platform=android（FatBeeBoard 的《APP端公告-接口说明》），
 * 跟 Windows 版（fatbee-windows PR #9）同一套规矩：
 * - 要登录（Authorization 跟 user/getSubscribe 一样）；没登录不读、不亮红点。
 * - 404（面板还没这个功能）、403（登录过期）：当作没有公告，显示“现在没有新的促销或公告”。
 * - 429、5xx、断网、看不懂的回复：不报错，保留上次拉到的列表（第一次就没拉到的，也是“没有公告”）。
 * - 红点：本机记 seen = {id: rev}（按这部手机，不按账号）。列表里有 seen 没有的 id，或者 seen[id] 比 rev 小，就亮红点。
 *   打开“今日促销/公告”页 = 全部算看过，并且删掉列表里已经没有的 id。新装的 App seen 是空的，现有的都算新的。
 * - 什么时候拉：同步时（登录后、打开 App）、回到前台时（1 分钟内只拉一次）、打开这个页面时。
 */
object FatbeeAppNotices {
    const val PLATFORM = "android"

    enum class Outcome {
        /** 读到了（可能是空列表） */
        OK,
        /** 面板还没有这个功能（404）：当作没有公告 */
        NOT_AVAILABLE,
        /** 没登录或登录过期（403）：当作没有公告，不亮红点 */
        UNAUTHORIZED,
        /** 429、5xx、断网、看不懂：保留上次的列表 */
        KEEP_LAST,
    }

    /** 列表里每一条对这部手机来说是什么状态 */
    enum class Mark { NEW, UPDATED, SEEN }

    private const val KEY_LIST = "app_notices"
    private const val KEY_NOW = "app_notices_now"
    private const val KEY_SEEN = "app_notices_seen"
    private const val RESUME_INTERVAL_MS = 60_000L
    internal const val MAX_SEEN = 300

    private val kv by lazy { MMKV.mmkvWithID("fatbee_prefs", MMKV.MULTI_PROCESS_MODE) }

    private val _notices by lazy {
        MutableStateFlow(kv.decodeString(KEY_LIST)?.let { JsonUtil.fromJsonSafe(it, Array<AppNotice>::class.java)?.toList() }.orEmpty())
    }
    /** 最近一次拉到的列表，新的在前 */
    val notices: StateFlow<List<AppNotice>> get() = _notices.asStateFlow()

    private val _now by lazy { MutableStateFlow(kv.decodeLong(KEY_NOW, 0L)) }
    /** 拉到列表时面板的时间（算“3 小时前”用，不信手机时钟） */
    val serverNow: StateFlow<Long> get() = _now.asStateFlow()

    private val _seen by lazy { MutableStateFlow(decodeSeen(kv.decodeString(KEY_SEEN))) }
    val seen: StateFlow<Map<String, Int>> get() = _seen.asStateFlow()

    private val _unseen by lazy { MutableStateFlow(hasUnseen(_notices.value, _seen.value)) }
    /** 有没看过（或者改过之后没看过）的：“我的”这一项和底部“我的”上亮红点 */
    val unseen: StateFlow<Boolean> get() = _unseen.asStateFlow()

    @Volatile
    private var lastResumeAt = 0L

    /** 调试版的演示页用：换成电脑上的假面板和假通行证（正式版里设了也不生效） */
    @Volatile
    internal var debugPanel: String? = null

    private fun panelUrl(): String = debugPanel?.takeIf { BuildConfig.DEBUG } ?: FatbeeConfig.PANEL_URL
    private fun auth(): String? = if (BuildConfig.DEBUG && debugPanel != null) "Bearer demo" else FatbeeSession.authData

    /** 回到前台时调用：1 分钟内只真的拉一次。阻塞调用，要在后台线程里用 */
    fun autoRefresh() {
        val now = System.currentTimeMillis()
        if (lastResumeAt != 0L && now - lastResumeAt in 0 until RESUME_INTERVAL_MS) return
        lastResumeAt = now
        refresh()
    }

    /** 拉一次并按规矩更新列表。阻塞调用，要在后台线程里用 */
    fun refresh(): Outcome {
        val token = auth()
        val outcome: Outcome
        var fetched: Pair<List<AppNotice>, Long>? = null
        if (token.isNullOrBlank() || panelUrl().isBlank()) {
            outcome = Outcome.UNAUTHORIZED
        } else {
            outcome = try {
                val request = Request.Builder()
                    .url("${panelUrl()}/api/v1/fatbee/app-notices?platform=$PLATFORM")
                    .get()
                    .header("Accept", "application/json")
                    .header("Content-Language", XboardApi.language())
                    .header("Authorization", token)
                    .build()
                fetched = XboardApi.execute(request, ::parse)
                if (fetched == null) Outcome.KEEP_LAST else Outcome.OK
            } catch (e: XboardException) {
                classify(e.httpCode)
            } catch (e: IOException) {
                Outcome.KEEP_LAST
            } catch (e: RuntimeException) {
                Outcome.KEEP_LAST
            }
        }
        LogUtil.i(AppConfig.TAG, "FatBee: app notices $outcome ${fetched?.first?.size ?: ""}")
        when (outcome) {
            Outcome.OK -> fetched?.let { keep(token) { save(it.first, it.second) } }
            Outcome.NOT_AVAILABLE, Outcome.UNAUTHORIZED -> keep(token) { save(emptyList(), 0L) }
            Outcome.KEEP_LAST -> Unit
        }
        return outcome
    }

    /** 等面板回话的时候会员退出了、换了账号，就不存 */
    private fun keep(token: String?, save: () -> Unit) {
        if (token.isNullOrBlank()) save() else FatbeeSession.ifStill(token, ::auth, save)
    }

    /** 打开“今日促销/公告”页后：这几条全部算看过，列表里已经没有的 id 不再记 */
    @Synchronized
    fun markSeen(list: List<AppNotice>) {
        val map = markAllSeen(_seen.value, list)
        kv.encode(KEY_SEEN, JsonUtil.toJson(map))
        _seen.value = map
        _unseen.value = hasUnseen(_notices.value, map)
    }

    /** 退出登录：列表清掉（看过的记录按手机存，留着） */
    fun clear() = save(emptyList(), 0L)

    @Synchronized
    private fun save(list: List<AppNotice>, now: Long) {
        kv.encode(KEY_LIST, JsonUtil.toJson(list))
        kv.encode(KEY_NOW, now)
        _notices.value = list
        _now.value = now
        _unseen.value = hasUnseen(list, _seen.value)
    }

    // ---------- 规则（单独拿出来，方便单元测试） ----------

    internal fun classify(httpCode: Int): Outcome = when (httpCode) {
        403 -> Outcome.UNAUTHORIZED
        404 -> Outcome.NOT_AVAILABLE
        else -> Outcome.KEEP_LAST
    }

    /** 看不懂就返回 null（当作这次没读到）。缺 id 的跳过；按发布时间新的在前，同一秒 id 大的在前 */
    internal fun parse(text: String): Pair<List<AppNotice>, Long>? {
        val root = runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull() ?: return null
        val data: JsonArray = root.get("data")?.takeIf { it.isJsonArray }?.asJsonArray ?: return null
        val list = data.mapNotNull { el ->
            val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val id = o.long("id")?.takeIf { it > 0 } ?: return@mapNotNull null
            val rev = o.long("rev")?.takeIf { it > 0 }?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt() ?: 1
            val published = o.long("published_at") ?: 0L
            AppNotice(
                id = id,
                title = o.str("title")?.trim().orEmpty(),
                body = o.str("body").orEmpty(),
                rev = rev,
                publishedAt = published,
                updatedAt = o.long("updated_at") ?: published,
            )
        }.sortedWith(compareByDescending<AppNotice> { it.publishedAt }.thenByDescending { it.id })
        return list to (root.long("now") ?: 0L)
    }

    internal fun key(id: Long): String = id.toString()

    internal fun mark(n: AppNotice, seen: Map<String, Int>): Mark {
        val r = seen[key(n.id)] ?: return Mark.NEW
        return if (r < n.rev) Mark.UPDATED else Mark.SEEN
    }

    internal fun hasUnseen(list: List<AppNotice>, seen: Map<String, Int>): Boolean = list.any { mark(it, seen) != Mark.SEEN }

    /**
     * 打开页面：列表里每条记成“看过这一版”。以前的记录也留着：面板临时回 404（关了再开、正在部署）
     * 时打开过页面，公告回来后不会全部又变成“新”。最多留 [MAX_SEEN] 条，先留列表里的，再留编号大的。
     */
    internal fun markAllSeen(previous: Map<String, Int>, list: List<AppNotice>): Map<String, Int> {
        val out = previous.toMutableMap()
        list.groupBy { it.id }.forEach { (id, items) -> out[key(id)] = items.maxOf { it.rev } }
        if (out.size <= MAX_SEEN) return out
        val current = list.map { key(it.id) }.toSet()
        return out.entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.key in current }.thenByDescending { it.key.toLongOrNull() ?: 0L })
            .take(MAX_SEEN)
            .associate { it.key to it.value }
    }

    internal fun decodeSeen(text: String?): Map<String, Int> {
        if (text.isNullOrBlank()) return emptyMap()
        val o = runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull() ?: return emptyMap()
        return o.entrySet().mapNotNull { (k, v) ->
            val r = v.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asInt }.getOrNull() } ?: return@mapNotNull null
            k to r
        }.toMap()
    }

    /** 改过的（rev > 1）显示“更新于 …”，用更新时间；否则用发布时间 */
    internal fun isEdited(n: AppNotice): Boolean = n.rev > 1
    internal fun shownTime(n: AppNotice): Long = if (isEdited(n) && n.updatedAt > 0) n.updatedAt else n.publishedAt

    /**
     * “刚刚 / 5 分钟前 / 3 小时前 / 2 天前”，超过 30 天写日期。按面板给的 now 算，不看手机时钟；
     * 面板没给 now（或者时间在 now 之后）也写日期。
     */
    internal fun ago(time: Long, now: Long, lang: FatbeeLang.Lang, zone: ZoneId = ZoneId.systemDefault()): String {
        if (time <= 0) return ""
        val seconds = now - time
        if (now <= 0 || seconds < 0 || seconds >= 30L * 86400) {
            if (time > 253402300799L) return ""
            return Instant.ofEpochSecond(time).atZone(zone).toLocalDate().toString()
        }
        val en = lang == FatbeeLang.Lang.EN
        val hant = lang == FatbeeLang.Lang.ZH_TW
        fun plural(v: Long, one: String, many: String) = if (v == 1L) "1 $one ago" else "$v $many ago"
        return when {
            seconds < 60 -> if (en) "just now" else if (hant) "剛剛" else "刚刚"
            seconds < 3600 -> (seconds / 60).let { if (en) plural(it, "minute", "minutes") else if (hant) "$it 分鐘前" else "$it 分钟前" }
            seconds < 86400 -> (seconds / 3600).let { if (en) plural(it, "hour", "hours") else if (hant) "$it 小時前" else "$it 小时前" }
            else -> (seconds / 86400).let { if (en) plural(it, "day", "days") else "$it 天前" }
        }
    }
}
