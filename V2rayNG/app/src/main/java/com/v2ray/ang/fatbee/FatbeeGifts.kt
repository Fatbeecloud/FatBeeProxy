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
import com.v2ray.ang.AppConfig
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.fatbee.XboardApi.long
import com.v2ray.ang.fatbee.XboardApi.str
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.FormBody
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 站长发的礼物（多半是流量重置卡）。面板一次只给一种，张数在 [total] / [left] 里；从来不带礼品码。
 * 能不能用、送几张、要等几天、延长几天全是面板算好的，App 只显示。
 */
data class GiftCard(
    val id: Long,
    val name: PanelText,
    /** 是清零已用流量的卡；不是的话说明用后台填的那句 */
    val reset: Boolean,
    val description: PanelText,
    /** 到期那一天（2028-12-23）；不过期是 null */
    val expiresOn: String?,
    /** 本期已用流量（字节） */
    val used: Long,
    /** 套餐到期了，要先续费才能用 */
    val needsRenew: Boolean,
    val total: Int,
    val left: Int,
    /** 两张之间没到间隔天数：面板给会员看的那句话；不用等是 null */
    val wait: String?,
    /** 本期用得还很少，用之前先提醒一句 */
    val low: Boolean,
    /** 套餐已经到期，用了会从今天起延长几天；0 = 没有这回事 */
    val extendDays: Int,
) {
    /** 现在点了就能用 */
    val usable: Boolean get() = left > 0 && !needsRenew && wait == null
}

/**
 * “我的 → 我的背包/返佣”上面的流量重置卡：跟会员中心（“我的背包”/ 账户设置里的 MyGift）同一套接口、同一套规矩。
 * - GET  /fatbee/gift-offer          现在的卡；没有是 null
 * - POST /fatbee/gift-offer/redeem   用一张。left 是会员点的时候页面上写的“还剩几张”，对不上面板就不扣
 * - POST /fatbee/gift-offer/seen     看过了，数字消失（换设备、在网页上也不再出现）
 * - GET  /user/info 的 backpack_new  没看过的有几张；“我的背包”关着时面板不给，就没有数字
 * 旧面板没有这些接口（404）、没登录：没有重置卡这一块。断网、5xx：保留上次读到的，不提示。
 */
object FatbeeGifts {

    sealed interface State {
        /** 还没读到，或者面板没有这个功能 */
        data object Off : State
        /** 读到了；card = null 是现在没有卡；backpack = “我的背包”总开关，旧一点的面板不说是 null */
        data class On(val card: GiftCard?, val backpack: Boolean? = null) : State
    }

    /** 点“立即使用”、重新读过一遍之后该做什么 */
    enum class Step { GONE, WAIT, CHANGED, RENEW, LOW, CONFIRM }

    /** 没用成的原因 */
    enum class Refusal { EXPIRED, UNAVAILABLE, CHANGED, NO_GAIN, CYCLE, WAIT, ERROR }

    sealed interface Redeemed {
        data object Done : Redeemed
        /** message 只有 WAIT 用：面板给会员看的那句（后台能改） */
        data class Refused(val why: Refusal, val message: String?) : Redeemed
    }

    private const val RESUME_INTERVAL_MS = 60_000L

    private val _state = MutableStateFlow<State>(State.Off)
    val state: StateFlow<State> get() = _state.asStateFlow()

    private val _unseen = MutableStateFlow(0)
    /** 能用、还没点进去看过的有几张 */
    val unseen: StateFlow<Int> get() = _unseen.asStateFlow()

    @Volatile
    private var lastResumeAt = 0L

    /** 用掉过卡：回主界面时要跟面板同步一次（流量用完的会员，线路要重新下载） */
    @Volatile
    private var used = false

    fun takeUsed(): Boolean = used.also { used = false }

    internal fun panelUrl(): String = FatbeeAppNotices.debugPanel?.takeIf { BuildConfig.DEBUG } ?: FatbeeConfig.PANEL_URL
    internal fun auth(): String? = if (BuildConfig.DEBUG && FatbeeAppNotices.debugPanel != null) "Bearer demo" else FatbeeSession.authData

    internal fun request(token: String, path: String): Request.Builder = Request.Builder()
        .url("${panelUrl()}/api/v1/$path")
        .header("Accept", "application/json")
        .header("Content-Language", XboardApi.language())
        .header("Authorization", token)

    /** 回到前台时调用：1 分钟内只真的读一次。阻塞调用，要在后台线程里用 */
    fun autoRefresh() {
        val now = System.currentTimeMillis()
        if (lastResumeAt != 0L && now - lastResumeAt in 0 until RESUME_INTERVAL_MS) return
        refresh()
    }

    /** 读一次。返回读到没有（面板明说没有这个功能也算读到）。阻塞调用，要在后台线程里用 */
    fun refresh(): Boolean {
        lastResumeAt = System.currentTimeMillis()
        val token = auth()
        if (token.isNullOrBlank() || panelUrl().isBlank()) {
            clear()
            return false
        }
        val fresh: State = try {
            XboardApi.execute(request(token, "fatbee/gift-offer").get().build(), ::parse)
        } catch (e: XboardException) {
            // 日志里只写状态码
            LogUtil.i(AppConfig.TAG, "FatBee: gifts not read (${e.httpCode})")
            if (e.httpCode != 404 && !e.isUnauthorized) return false
            State.Off
        } catch (e: IOException) {
            LogUtil.i(AppConfig.TAG, "FatBee: gifts not read (${e.javaClass.simpleName})")
            return false
        }
        // 有卡才问数字；问不到就先保留原来的
        val count = if ((fresh as? State.On)?.card == null) 0 else try {
            XboardApi.execute(request(token, "user/info").get().build(), ::parseUnseen)
        } catch (_: IOException) {
            null
        }
        return FatbeeSession.ifStill(token, ::auth) {
            _state.value = fresh
            if (count != null) _unseen.value = count
        }
    }

    /** 会员在页面上看到这张卡了。面板说张数对不上（刚又发了）就不算，数字留着。阻塞调用，要在后台线程里用 */
    fun markSeen(card: GiftCard) {
        val token = auth() ?: return
        val body = FormBody.Builder().add("id", card.id.toString()).add("left", card.left.toString()).build()
        val seen = try {
            XboardApi.execute(request(token, "fatbee/gift-offer/seen").post(body).build(), ::parseSeen)
        } catch (_: IOException) {
            false
        }
        if (seen) FatbeeSession.ifStill(token, ::auth) { _unseen.value = 0 }
    }

    /**
     * 用一张。做完顺便把卡和首页的流量都重新读一遍（都在这里做，页面中途关了也不会漏）。
     * 阻塞调用，要在后台线程里用。
     */
    fun redeem(card: GiftCard): Redeemed {
        val token = auth() ?: return Redeemed.Refused(Refusal.ERROR, null)
        val body = FormBody.Builder().add("id", card.id.toString()).add("left", card.left.toString()).build()
        var failure: IOException? = null
        try {
            XboardApi.execute(request(token, "fatbee/gift-offer/redeem").post(SendOnce(body)).build()) { }
        } catch (e: IOException) {
            failure = e
        }
        val read = refresh()
        val result = outcome(failure, card, if (read) _state.value else null)
        // 正常周期重置刚做了（CYCLE）：卡没扣，流量也变了
        if (result == Redeemed.Done || (result as? Redeemed.Refused)?.why == Refusal.CYCLE) {
            used = true
            try {
                val info = XboardApi.getSubscribe(token)
                FatbeeSession.ifStill(token, ::auth) { FatbeeSession.saveInfo(info) }
            } catch (_: IOException) {
                // 读不到没关系，回主界面时还会同步一次
            }
        }
        return result
    }

    /**
     * 只发一次的请求：发出去之后断了，网络库不会自己再发一遍（它默认会），免得一次点击用掉两张。
     * 还没发出去就没连上的照常换地址再连，不受影响。
     */
    internal class SendOnce(private val body: RequestBody) : RequestBody() {
        override fun contentType() = body.contentType()
        override fun contentLength() = body.contentLength()
        override fun writeTo(sink: BufferedSink) = body.writeTo(sink)
        override fun isOneShot() = true
    }

    /** 退出登录、换账号 */
    fun clear() {
        _state.value = State.Off
        _unseen.value = 0
        lastResumeAt = 0L
        used = false
    }

    // ---------- 规则（单独拿出来，方便单元测试） ----------

    /**
     * 重置卡那一块要不要显示（四个 App 同一套规矩）：面板没有这个功能、后台关掉了就不显示。
     * 有卡就要；没有卡时跟着“我的背包”总开关：开着写“没有卡”，关着跟网页一样什么都没有。
     */
    internal fun cardsShown(config: AppFeatureConfig, state: State): Boolean = config.show(Feature.GIFTS) && when (state) {
        State.Off -> false
        is State.On -> state.card != null || (state.backpack ?: backpackOn(config)) != false
    }

    /** 页面上那一块：第一次还在读、没读到的时候先留着位置（转圈、重试）；已经知道背包关着就不留 */
    internal fun blockShown(config: AppFeatureConfig, state: State, waiting: Boolean): Boolean =
        cardsShown(config, state) || (state == State.Off && waiting && config.show(Feature.GIFTS) && backpackOn(config) != false)

    /** “我的”里要不要这一行：返佣、重置卡有一块就有 */
    internal fun entryShown(config: AppFeatureConfig, state: State): Boolean = config.show(Feature.INVITE) || cardsShown(config, state)

    private fun backpackOn(config: AppFeatureConfig): Boolean? = config.features[Feature.GIFTS.code]?.backpack

    /** 重新读过之后，跟会员点的时候看到的 [seen] 比一比。张数变了就停下来，免得把最后一张也用掉 */
    internal fun nextStep(seen: GiftCard, fresh: GiftCard?): Step = when {
        fresh == null -> Step.GONE
        fresh.wait != null -> Step.WAIT
        fresh.id != seen.id || fresh.left != seen.left -> Step.CHANGED
        fresh.needsRenew -> Step.RENEW
        fresh.reset && fresh.low -> Step.LOW
        else -> Step.CONFIRM
    }

    /** 要不要告诉面板“看过了”：有数字；或者现在还不能用的（没有数字，免得能用的那天又冒出来） */
    internal fun shouldMarkSeen(card: GiftCard, unseen: Int): Boolean = unseen > 0 || !card.usable

    /**
     * 用卡的结果。[failure] = null 是面板说成了。面板没给原因代码的（等回话时断网、超时、网关出错）说不准用没用掉：
     * 看重新读到的 [after]，正好少了就是用掉了，不能跟会员说“没有使用”。after = null 是没读到。
     */
    internal fun outcome(failure: IOException?, before: GiftCard, after: State?): Redeemed {
        if (failure == null) return Redeemed.Done
        val panel = failure as? XboardException
        val code = panel?.code
        if (code == null && after is State.On) {
            val card = after.card
            if (if (card == null) before.left == 1 else card.id == before.id && card.left == before.left - 1) return Redeemed.Done
        }
        val why = when (code) {
            "gift.expired" -> Refusal.EXPIRED
            "gift.unavailable" -> Refusal.UNAVAILABLE
            "gift.changed" -> Refusal.CHANGED
            "gift.no_gain" -> Refusal.NO_GAIN
            "gift.cycle" -> Refusal.CYCLE
            "gift.wait" -> Refusal.WAIT
            else -> Refusal.ERROR
        }
        return Redeemed.Refused(why, panel?.message?.trim()?.takeIf { why == Refusal.WAIT && it.isNotEmpty() })
    }

    /** {"data":null} = 现在没有卡；看不懂的抛 XboardException，当这次没读到 */
    internal fun parse(text: String): State {
        val root = root(text)
        val data = root.get("data") ?: throw XboardException("Bad response")
        val backpack = FatbeeFeatures.bool(root.get("backpack"))
        if (data.isJsonNull) return State.On(null, backpack)
        val o = data.takeIf { it.isJsonObject }?.asJsonObject ?: throw XboardException("Bad response")
        val id = o.long("id")?.takeIf { it > 0 } ?: throw XboardException("Bad response")
        val left = o.long("left")?.toInt() ?: throw XboardException("Bad response")
        if (left <= 0) return State.On(null, backpack)
        return State.On(
            GiftCard(
                id = id,
                name = words(o, "name"),
                reset = o.flag("reset"),
                description = words(o, "description"),
                expiresOn = o.str("expires_on")?.takeIf { it.isNotBlank() },
                used = (o.long("used") ?: 0).coerceAtLeast(0),
                needsRenew = o.flag("needs_renew"),
                total = (o.long("total")?.toInt() ?: left).coerceAtLeast(left),
                left = left,
                wait = o.str("wait")?.trim()?.takeIf { it.isNotEmpty() },
                low = o.flag("low"),
                extendDays = (o.long("extend_days")?.toInt() ?: 0).coerceAtLeast(0),
            ),
            backpack,
        )
    }

    /** 没有这一项 = 0（“我的背包”关着、都看过了） */
    internal fun parseUnseen(text: String): Int =
        (XboardApi.dataObject(text).long("backpack_new") ?: 0).coerceIn(0, 99).toInt()

    internal fun parseSeen(text: String): Boolean = root(text).flag("data")

    private fun root(text: String): JsonObject =
        runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull() ?: throw XboardException("Bad response")

    /** 面板只分中文、英文：繁体界面也用中文那份（跟网页一样） */
    private fun words(o: JsonObject, key: String): PanelText {
        val w = o.get(key)?.takeIf { it.isJsonObject }?.asJsonObject ?: return PanelText()
        val zh = FatbeeSiteLink.string(w, "zh").orEmpty()
        return PanelText(zh, zh, FatbeeSiteLink.string(w, "en").orEmpty())
    }

    private fun JsonObject.flag(key: String): Boolean =
        get(key)?.takeIf { it.isJsonPrimitive }?.let { p ->
            if (p.asJsonPrimitive.isBoolean) p.asBoolean else p.asString.trim() == "1"
        } ?: false

    /** 2028-12-23 → 2028 年 12 月 23 日 / Dec 23, 2028。只有日期，不跟着手机时区变；看不懂就照原样 */
    internal fun date(day: String, lang: FatbeeLang.Lang): String {
        val d = runCatching { LocalDate.parse(day) }.getOrNull() ?: return day
        return if (lang == FatbeeLang.Lang.EN) d.format(DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH))
        else "${d.year} 年 ${d.monthValue} 月 ${d.dayOfMonth} 日"
    }

    /** 跟网页一样：100 GB 以上写整数，以下最多一位小数 */
    internal fun gb(bytes: Long): String {
        val v = bytes / 1073741824.0
        val text = if (v >= 100) Math.round(v).toString()
        else String.format(Locale.ROOT, "%.1f", v).removeSuffix(".0")
        return "$text GB"
    }
}
