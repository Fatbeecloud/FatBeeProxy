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

import java.io.IOException

/**
 * 购买页用到的数据从哪来。正式用 [RealShop]（面板接口）；
 * 调试版截图时用演示数据（DemoShop，只在调试版里能打开，正式版打不开）。
 */
interface ShopSource {
    fun summary(): ShopSummary
    fun plans(): List<ShopPlan>
    fun layout(): BuyLayout?
    /** 当前账号：套餐、到期、流量补充包（顺便刷新首页显示的信息） */
    fun account(): SubscribeInfo?
    fun quote(planId: Int, period: String, currency: String, promo: String, pack: String? = null, units: Int = 1): Quote
    fun order(q: Quote, clientToken: String, pack: String? = null, units: Int = 1): PlacedOrder
    fun paymentMethods(): List<PayMethod>
    fun checkout(tradeNo: String, methodId: Int): PayStep
    fun paypalStart(tradeNo: String): PayStep
    fun stripeStart(tradeNo: String): PayStep
    fun check(tradeNo: String): Int?
    fun orders(): List<ShopOrder>
    fun cancel(tradeNo: String)
    fun orderCnyAddon(planId: Int, units: Int, coupon: String): String
    fun orderTotal(tradeNo: String): Long
    /** 付款成功后刷新流量、到期和节点 */
    fun afterPaid()
}

object RealShop : ShopSource {
    override fun summary() = FatbeeShop.summary()
    override fun plans() = FatbeeShop.plans()
    override fun layout() = FatbeeShop.layout()
    override fun account(): SubscribeInfo? {
        val auth = FatbeeSession.authData ?: throw XboardException("Not signed in", 403)
        return try {
            XboardApi.getSubscribe(auth).also { FatbeeSession.saveInfo(it) }
        } catch (e: IOException) {
            if (e is XboardException && e.isUnauthorized) throw e
            FatbeeSession.lastInfo()
        }
    }
    override fun quote(planId: Int, period: String, currency: String, promo: String, pack: String?, units: Int) =
        FatbeeShop.quote(planId, period, currency, promo, pack, units)
    override fun order(q: Quote, clientToken: String, pack: String?, units: Int) = FatbeeShop.order(q, clientToken, pack, units)
    override fun paymentMethods() = FatbeeShop.paymentMethods()
    override fun checkout(tradeNo: String, methodId: Int) = FatbeeShop.checkout(tradeNo, methodId)
    override fun paypalStart(tradeNo: String) = FatbeeShop.paypalStart(tradeNo)
    override fun stripeStart(tradeNo: String) = FatbeeShop.stripeStart(tradeNo)
    override fun check(tradeNo: String) = FatbeeShop.check(tradeNo)
    override fun orders() = FatbeeShop.orders()
    override fun cancel(tradeNo: String) = FatbeeShop.cancel(tradeNo)
    override fun orderCnyAddon(planId: Int, units: Int, coupon: String) = FatbeeShop.orderCnyAddon(planId, units, coupon)
    override fun orderTotal(tradeNo: String) = FatbeeShop.orderTotal(tradeNo)
    override fun afterPaid() {
        FatbeeSync.sync()
    }
}

/** 一种付款方式（人民币：面板的付款方式；外币：PayPal / Stripe） */
sealed interface PayOption {
    data class Classic(val method: PayMethod) : PayOption
    data object PayPal : PayOption
    data object Stripe : PayOption
}

/** 购买页的纯计算（不碰网络，方便单元测试） */
object ShopLogic {

    /** 能显示的币种：后台开了、有套餐定了价、而且有能用的付款方式（App 不用余额付） */
    fun currencies(s: ShopSummary, cnyMethods: List<PayMethod>): List<String> {
        val order = listOf("CNY", "USD", "CAD", "EUR", "GBP", "JPY")
        return order.filter { c ->
            c in s.currencies && s.prices.values.any { (it[c]?.values?.any { v -> v > 0 }) == true } && options(s, c, cnyMethods).isNotEmpty()
        }
    }

    /** 默认币种：英文界面先用外币，中文界面先用人民币 */
    fun defaultCurrency(available: List<String>, english: Boolean): String? =
        if (english) available.firstOrNull { it != "CNY" } ?: available.firstOrNull()
        else available.firstOrNull { it == "CNY" } ?: available.firstOrNull()

    /** 这个币种能用的付款方式（顺序：人民币原有方式、Stripe；外币 PayPal、Stripe） */
    fun options(s: ShopSummary, currency: String, cnyMethods: List<PayMethod>): List<PayOption> = buildList {
        if (currency == "CNY") addAll(cnyMethods.map { PayOption.Classic(it) })
        if (currency != "CNY" && s.paypal) add(PayOption.PayPal)
        if (currency in s.stripeCurrencies) add(PayOption.Stripe)
    }

    /** 人民币流量补充包走原版下单，只能用面板原有的付款方式 */
    fun addonOptions(s: ShopSummary, currency: String, cnyMethods: List<PayMethod>): List<PayOption> =
        if (currency == "CNY") cnyMethods.map { PayOption.Classic(it) } else options(s, currency, cnyMethods).filter { it !is PayOption.Classic }

    data class Column(val tier: BuyLayout.Tier?, val plans: List<ShopPlan>)

    /**
     * 套餐分档排列（和网页一样）：按后台“购买页”的档位分组，档里按流量从小到大、再按最低价；
     * 不属于任何档的放最后；没设档位就一列按原顺序。只放这个币种有价格的套餐。
     */
    fun columns(plans: List<ShopPlan>, s: ShopSummary, currency: String, layout: BuyLayout?): List<Column> {
        val visible = plans.filter { !it.soldOut && s.periods(it.id, currency).isNotEmpty() }
        val tiers = layout?.tiers.orEmpty()
        if (tiers.isEmpty()) return if (visible.isEmpty()) emptyList() else listOf(Column(null, visible))
        fun cheapest(p: ShopPlan) = s.periods(p.id, currency).minOf { s.price(p.id, currency, it.key) ?: Long.MAX_VALUE }
        val cmp = compareBy<ShopPlan>({ it.transferGb == null || it.transferGb <= 0 }, { it.transferGb ?: Long.MAX_VALUE }, ::cheapest)
        val used = mutableSetOf<Int>()
        val cols = tiers.map { t ->
            val ps = visible.filter { p -> p.id !in used && p.groupId != null && p.groupId in t.groups }.sortedWith(cmp)
            used += ps.map { it.id }
            Column(t, ps)
        }.filter { it.plans.isNotEmpty() }
        val rest = visible.filter { it.id !in used }
        return if (rest.isEmpty()) cols else cols + Column(null, rest)
    }

    /** 补充包能不能买：有当前套餐、不是试用、套餐没过期、这个币种定了价 */
    fun addonFor(info: SubscribeInfo?, currency: String, nowSec: Long): AddonPack? {
        val a = info?.addon ?: return null
        if (info.planId == null || info.trial) return null
        val exp = info.expiredAt
        if (exp != null && exp <= nowSec) return null
        return a.takeIf { it.unitCents(currency) != null }
    }
}
