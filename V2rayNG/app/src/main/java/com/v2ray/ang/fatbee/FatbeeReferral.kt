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
import com.v2ray.ang.fatbee.XboardApi.long
import com.v2ray.ang.fatbee.XboardApi.str
import java.io.IOException
import java.util.Locale

/** “我的背包/返佣”下面那一半：推荐码和返佣概况。金额是分，返佣固定是人民币（面板原版只有一种货币） */
data class Referral(
    /** 还能用的推荐码，面板给的顺序 */
    val codes: List<String>,
    val invited: Long,
    val earned: Long,
    val pending: Long,
    /** 返佣比例，百分之几 */
    val rate: Long,
    val available: Long,
    /** 后台开着“每人一个推广链接”：面板自动就有，不能再生成 */
    val single: Boolean,
    /** 订单完成几天后确认；旧面板没有是 null */
    val confirmDays: Int?,
    /** 开了三级分销时每一级实际的比例（已经乘好），没开是空的 */
    val levels: List<String>,
    /** 站长写的返佣规则，没写是空的 */
    val rules: PanelText,
)

/**
 * 跟会员中心“邀请返利”（InvitePanel.vue）同一套接口：
 * - GET /user/invite/fetch   推荐码和概况
 * - GET /user/invite/save    生成一个。最多几个由面板管，超了面板会说
 * - GET /user/comm/config    是不是每人一个链接、几天确认、分销比例、规则
 * 提现、转余额、返佣记录不在 App 里做。都是阻塞调用，要在后台线程里用，读不到抛 IOException。
 */
object FatbeeReferral {

    @Throws(IOException::class)
    fun load(): Referral {
        val token = FatbeeGifts.auth() ?: throw XboardException("", 403)
        val config = get(token, "user/comm/config") { it }
        return get(token, "user/invite/fetch") { parse(it, config) }
    }

    @Throws(IOException::class)
    fun generate() {
        val token = FatbeeGifts.auth() ?: throw XboardException("", 403)
        get(token, "user/invite/save") { }
    }

    private fun <T> get(token: String, path: String, parse: (String) -> T): T =
        XboardApi.execute(FatbeeGifts.request(token, path).get().build(), parse)

    /** 注册链接：面板地址/#/register?code=…，跟网页拼的一样，地址是 App 配置的面板地址 */
    fun link(code: String): String = XboardApi.inviteLink(code)

    // ---------- 解析（单独拿出来，方便单元测试） ----------

    internal fun parse(invite: String, config: String): Referral {
        val c = XboardApi.dataObject(config)
        val stat = XboardApi.dataObject(invite).get("stat")?.takeIf { it.isJsonArray }?.asJsonArray
        fun stat(i: Int): Long =
            stat?.takeIf { i < it.size() }?.get(i)?.takeIf { it.isJsonPrimitive }?.let { v -> runCatching { v.asDouble.toLong() }.getOrNull() } ?: 0L
        val rate = stat(3)
        val rules = c.get("commission_rules")?.takeIf { it.isJsonObject }?.asJsonObject ?: JsonObject()
        val zh = FatbeeSiteLink.string(rules, "zh")?.trim().orEmpty()
        return Referral(
            codes = XboardApi.parseInviteCodes(invite),
            invited = stat(0), earned = stat(1), pending = stat(2), rate = rate, available = stat(4),
            single = c.long("invite_single_link") == 1L,
            confirmDays = c.long("commission_confirm_days")?.toInt()?.takeIf { it > 0 },
            levels = if (c.long("commission_distribution_enable") != 1L) emptyList()
            else (1..3).map { percent((c.long("commission_distribution_l$it") ?: 0L) * rate) },
            rules = PanelText(zh, zh, FatbeeSiteLink.string(rules, "en")?.trim().orEmpty()),
        )
    }

    /** 万分之几 → 7.5% */
    private fun percent(v: Long): String =
        String.format(Locale.ROOT, "%.2f", v / 100.0).trimEnd('0').trimEnd('.') + "%"
}
