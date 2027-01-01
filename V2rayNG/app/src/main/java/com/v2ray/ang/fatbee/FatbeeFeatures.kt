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

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.tencent.mmkv.MMKV
import com.v2ray.ang.AppConfig
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.fatbee.XboardApi.str
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Request

/** 站长后台能关、能改默认值、能改文字的功能。code 跟面板 app-config 里的一样 */
enum class Feature(val code: String) {
    /** 开机自动启动 */
    AUTO_START("auto_start"),
    /** 打开软件自动连接 */
    AUTO_CONNECT("auto_connect"),
    /** 线路断了自动换 */
    FAILOVER("failover"),
    /** 断网保护（只做引导，真正的开关在手机系统里） */
    KILL_SWITCH("kill_switch"),
    /** 通知栏显示网速 */
    TRAY_SPEED("tray_speed"),
    /** 收藏线路、最近用过的线路 */
    FAVORITES("favorites"),
    /** 分应用：哪些软件不走线路 */
    SPLIT_APPS("split_apps"),
    /** 一键反馈问题 */
    DIAGNOSTICS("diagnostics"),
    /** “我的背包/返佣”上面的流量重置卡 */
    GIFTS("gifts"),
    /** “我的背包/返佣”下面的推荐码和返佣概况，首页的“邀请返利”按钮也跟着它。两块都没有，入口就没有了，见 [FatbeeGifts.entryShown] */
    INVITE("invite"),
    /** 登录页名字下面那句介绍（login.line）；没有开关和标题，show = false 就不显示 */
    LOGIN("login"),
}

/** 一个功能的后台设置；null = 后台没写，按 App 内置的来。backpack 只有 gifts 有：“我的背包”总开关开着没有 */
data class FeatureRule(val show: Boolean? = null, val default: Boolean? = null, val backpack: Boolean? = null)

/** 面板给的一段文字，三种语言分开写；空的 = 用 App 内置的字 */
data class PanelText(val zh: String = "", val zhHant: String = "", val en: String = "") {
    fun pick(lang: FatbeeLang.Lang): String? = when (lang) {
        FatbeeLang.Lang.ZH_CN -> zh
        FatbeeLang.Lang.ZH_TW -> zhHant
        FatbeeLang.Lang.EN -> en
    }.trim().ifEmpty { null }
}

data class AppFeatureConfig(
    val features: Map<String, FeatureRule> = emptyMap(),
    val texts: Map<String, PanelText> = emptyMap(),
) {
    /** 后台没写就是显示 */
    fun show(f: Feature): Boolean = features[f.code]?.show ?: true

    /** 开关现在算不算开：后台关掉了一定是关；会员自己动过听会员的；没动过用后台的初始值，再没有就是关 */
    fun isOn(f: Feature, chosen: Boolean?): Boolean = show(f) && (chosen ?: features[f.code]?.default ?: false)

    fun text(f: Feature, part: String, lang: FatbeeLang.Lang): String? = texts["${f.code}.$part"]?.pick(lang)
}

/**
 * 读面板 GET /api/v1/fatbee/app-config?platform=android（要登录，跟 app-notices 一样）。
 * - 读到了就存在手机里，下次打开先用旧的。
 * - 404、403、5xx、断网、看不懂：保留上次读到的；从来没读到过就全按 App 内置的来。绝不影响连接。
 * - VPN 服务在另一个进程（:daemon），它只看手机里存的这一份，不自己去拉。
 */
object FatbeeFeatures {
    private const val KEY_CONFIG = "app_config"
    private const val KEY_CHOICE = "feature_"
    private const val KEY_SPLIT_PAUSED = "split_apps_paused"
    private const val RESUME_INTERVAL_MS = 60_000L

    private val kv by lazy { MMKV.mmkvWithID("fatbee_prefs", MMKV.MULTI_PROCESS_MODE) }
    private val settings by lazy { MMKV.mmkvWithID("SETTING", MMKV.MULTI_PROCESS_MODE) }

    private val _config by lazy { MutableStateFlow(stored()) }
    /** 界面用：后台设置一变，页面自动跟着变 */
    val config: StateFlow<AppFeatureConfig> get() = _config.asStateFlow()

    @Volatile
    private var lastResumeAt = 0L

    /** 手机里存的那一份（VPN 服务和开机接收器用，每次现读，不会拿到过时的） */
    private fun stored(): AppFeatureConfig = kv.decodeString(KEY_CONFIG)?.let(::parse) ?: AppFeatureConfig()

    fun show(f: Feature): Boolean = stored().show(f)

    fun isOn(f: Feature): Boolean = stored().isOn(f, chosen(f))

    /**
     * 会员自己动过的开关；没动过返回 null。
     * 开机启动、通知栏网速跟“高级设置”里原有的那两个开关是同一个，存在同一个地方，两边改哪个都算数。
     */
    fun chosen(f: Feature): Boolean? {
        val base = baseKey(f)
        return if (base != null) {
            if (settings.containsKey(base)) settings.decodeBool(base, false) else null
        } else {
            val key = KEY_CHOICE + f.code
            if (kv.containsKey(key)) kv.decodeBool(key, false) else null
        }
    }

    fun choose(f: Feature, on: Boolean) {
        val base = baseKey(f)
        if (base != null) MmkvManager.encodeSettings(base, on) else kv.encode(KEY_CHOICE + f.code, on)
    }

    private fun baseKey(f: Feature): String? = when (f) {
        Feature.AUTO_START -> AppConfig.PREF_IS_BOOTED
        Feature.TRAY_SPEED -> AppConfig.PREF_SPEED_ENABLED
        else -> null
    }

    /** 回到前台时调用：1 分钟内只真的拉一次。阻塞调用，要在后台线程里用。返回要不要重连（见 [enforce]） */
    fun autoRefresh(): Boolean {
        val now = System.currentTimeMillis()
        if (lastResumeAt != 0L && now - lastResumeAt in 0 until RESUME_INTERVAL_MS) return false
        return refresh()
    }

    /** 拉一次。阻塞调用，要在后台线程里用。返回要不要重连（见 [enforce]） */
    fun refresh(): Boolean {
        lastResumeAt = System.currentTimeMillis()
        val token = if (BuildConfig.DEBUG && FatbeeAppNotices.debugPanel != null) "Bearer demo" else FatbeeSession.authData
        val panel = FatbeeAppNotices.debugPanel?.takeIf { BuildConfig.DEBUG } ?: FatbeeConfig.PANEL_URL
        if (token.isNullOrBlank() || panel.isBlank()) return false
        val text = try {
            val request = Request.Builder()
                .url("$panel/api/v1/fatbee/app-config?platform=${FatbeeAppNotices.PLATFORM}")
                .get()
                .header("Accept", "application/json")
                .header("Content-Language", XboardApi.language())
                .header("Authorization", token)
                .build()
            XboardApi.execute(request) { it }
        } catch (e: Exception) {
            LogUtil.i(AppConfig.TAG, "FatBee: app config not read (${(e as? XboardException)?.httpCode ?: e.javaClass.simpleName})")
            return false
        }
        val fresh = parse(text) ?: return false
        kv.encode(KEY_CONFIG, text)
        _config.value = fresh
        return enforce(fresh)
    }

    /**
     * 后台关掉“分应用”时，正在用的要停掉：先记下会员原来是开着的，再关；后台重新打开时还给会员。
     * 其他功能各自在用到的时候看开关，不用在这里管。返回 true = 名单变了，正在连接的话要重连一次才生效。
     */
    private fun enforce(config: AppFeatureConfig): Boolean {
        val on = MmkvManager.decodeSettingsBool(AppConfig.PREF_PER_APP_PROXY)
        val paused = kv.decodeBool(KEY_SPLIT_PAUSED, false)
        val step = splitStep(show = config.show(Feature.SPLIT_APPS), on = on, paused = paused) ?: return false
        MmkvManager.encodeSettings(AppConfig.PREF_PER_APP_PROXY, step)
        kv.encode(KEY_SPLIT_PAUSED, !step)
        return true
    }

    /** null = 不用动；false = 停掉（并记住原来开着）；true = 还给会员 */
    internal fun splitStep(show: Boolean, on: Boolean, paused: Boolean): Boolean? = when {
        !show && on -> false
        show && paused && !on -> true
        else -> null
    }

    /**
     * 第一次打开“分应用”页：会员要的是“勾选的软件不走线路”，底层默认却是反过来的“只有勾选的才走”。
     * 以前没用过这个功能的人改成前一种；用过的（开着、勾过软件、选过模式）一律不动。
     */
    fun prepareSplitApps() {
        val key = AppConfig.PREF_BYPASS_APPS
        val modeChosen = MmkvManager.decodeSettingsBool(key, true) == MmkvManager.decodeSettingsBool(key, false)
        val selected = MmkvManager.decodeSettingsStringSet(AppConfig.PREF_PER_APP_PROXY_SET).orEmpty()
        if (splitUntouched(MmkvManager.decodeSettingsBool(AppConfig.PREF_PER_APP_PROXY), modeChosen, selected.size)) {
            MmkvManager.encodeSettings(key, true)
        }
    }

    internal fun splitUntouched(on: Boolean, modeChosen: Boolean, selected: Int): Boolean = !on && !modeChosen && selected == 0

    /** 会员自己动了分应用的开关：以会员的为准，不再“还原” */
    fun splitTouched() {
        kv.encode(KEY_SPLIT_PAUSED, false)
    }

    /** 标题、说明：后台写了就用后台的，没写返回 null（用 App 内置的） */
    fun text(config: AppFeatureConfig, f: Feature, part: String): String? = config.text(f, part, FatbeeLang.current())

    /**
     * 后台写的一段字，把 {to} 这样的代号换成 [values] 里的；没写返回 null（用 App 内置的）。
     * VPN 服务里用，每次现读手机里存的那份。
     */
    fun words(f: Feature, part: String, lang: FatbeeLang.Lang, values: Map<String, String> = emptyMap()): String? =
        stored().text(f, part, lang)?.let { fill(it, values) }

    private val CODE = Regex("\\{([a-z]+)\\}")

    /** 只换认识的代号，只换一遍：站长写的别的 { } 和 %、线路名里碰巧有的 {to} 都照原样显示 */
    internal fun fill(text: String, values: Map<String, String>): String =
        CODE.replace(text) { values[it.groupValues[1]] ?: it.value }

    /** 调试版演示页用：直接摆一份后台设置，不存 */
    internal fun demo(config: AppFeatureConfig) {
        _config.value = config
    }

    // ---------- 解析（单独拿出来，方便单元测试） ----------

    /** 看不懂返回 null。PHP 的空数组会是 []，当成没写 */
    internal fun parse(text: String): AppFeatureConfig? {
        val data = runCatching { JsonParser.parseString(text).asJsonObject.get("data") }.getOrNull()
            ?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
        val features = data.objectOrEmpty("features").entrySet().mapNotNull { (code, v) ->
            val o = v.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            code to FeatureRule(show = bool(o.get("show")), default = bool(o.get("default")), backpack = bool(o.get("backpack")))
        }.toMap()
        val texts = data.objectOrEmpty("texts").entrySet().mapNotNull { (key, v) ->
            val o = v.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            key to textOf(o)
        }.toMap()
        return AppFeatureConfig(features, texts)
    }

    internal fun textOf(o: JsonObject?): PanelText =
        if (o == null) PanelText() else listOf("zh", "zh_hant", "en").map { FatbeeSiteLink.string(o, it).orEmpty() }.let { (zh, hant, en) -> PanelText(zh, hant, en) }

    private fun JsonObject.objectOrEmpty(key: String): JsonObject =
        get(key)?.takeIf { it.isJsonObject }?.asJsonObject ?: JsonObject()

    /** true/false、1/0、"1"/"0"、"true"/"false" 都认；别的当没写 */
    internal fun bool(e: JsonElement?): Boolean? {
        val p = e?.takeIf { it.isJsonPrimitive }?.asJsonPrimitive ?: return null
        return when {
            p.isBoolean -> p.asBoolean
            else -> when (p.asString.trim().lowercase()) {
                "1", "true" -> true
                "0", "false" -> false
                else -> null
            }
        }
    }
}
