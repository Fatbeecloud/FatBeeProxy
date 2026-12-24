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

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/** 原生购买：面板回答的解析、金额写法、币种和付款方式的选择、套餐分档 */
class FatbeeShopTest {

    private val summaryJson = """{"status":"success","data":{
        "checkout_currencies":["CNY","CAD"],"balances":{"CNY":1288,"CAD":0},"vip_percent":0,
        "usd_checkout":true,"stripe_currencies":["CAD"],
        "prices":{"1":{"CNY":{"monthly":1388,"quarterly":3888},"CAD":{"monthly":399,"quarterly":0}},
                  "2":{"CNY":{"monthly":2688},"CAD":{}}}}}"""

    private fun summary() = FatbeeShop.parseSummary(summaryJson)
    private val alipay = PayMethod(1, "支付宝", "EPay", 0, 0.0)
    private val wechat = PayMethod(2, "微信", "EPay", 0, 2.0)

    @Test
    fun moneyFormat() {
        assertEquals("¥13.88", Money.format(1388, "CNY"))
        assertEquals("C$3.99", Money.format(399, "CAD"))
        assertEquals("C$0.05", Money.format(5, "CAD"))
        assertEquals("−¥1.00", Money.format(-100, "CNY"))
        assertEquals("JP¥500", Money.format(50000, "JPY"))
    }

    @Test
    fun summaryPricesAndPeriods() {
        val s = summary()
        assertEquals(listOf("CNY", "CAD"), s.currencies)
        assertEquals(1288L, s.balances["CNY"])
        assertEquals(1388L, s.price(1, "CNY", "monthly"))
        assertNull(s.price(1, "CAD", "quarterly"), "0 means not sold")
        assertEquals(listOf("monthly", "quarterly"), s.periods(1, "CNY").map { it.key })
        assertEquals(listOf("monthly"), s.periods(1, "CAD").map { it.key })
        assertTrue(s.periods(2, "CAD").isEmpty())
    }

    @Test
    fun onlyCnyWhateverTheLanguage() {
        val s = summary()
        // 面板开了加币，App 也只显示人民币
        assertEquals(listOf("CNY"), ShopLogic.currencies(s, listOf(alipay)))
        // 没有易支付可用时，App 里什么都不能买（不用余额付，也不走别的通道）
        assertEquals(emptyList<String>(), ShopLogic.currencies(s, emptyList()))
        assertEquals("CNY", ShopLogic.defaultCurrency(listOf("CNY"), english = true))
        assertEquals("CNY", ShopLogic.defaultCurrency(listOf("CNY"), english = false))
        assertNull(ShopLogic.defaultCurrency(emptyList(), english = false))
    }

    @Test
    fun onlyEpayMethodsAreKept() {
        val epay1 = PayMethod(1, "支付宝", "EPay", 0, 0.0)
        val epay2 = PayMethod(2, "微信支付", "epay", 0, 2.0)
        val transfer = PayMethod(3, "支付宝转账", "FatbeeTransfer", 0, 0.0)
        val stripe = PayMethod(4, "Card", "StripeCheckout", 0, 0.0)
        assertEquals(listOf(epay1, epay2), ShopLogic.epayOnly(listOf(epay1, transfer, epay2, stripe)))
        val s = summary()
        assertEquals(listOf(PayOption.Classic(epay1), PayOption.Classic(epay2)), ShopLogic.options(s, "CNY", listOf(epay1, transfer, epay2, stripe)))
        // 只有非易支付的方式：等于没有
        assertEquals(emptyList<String>(), ShopLogic.currencies(s, listOf(transfer, stripe)))
    }

    @Test
    fun paymentOptionsPerCurrency() {
        val s = summary()
        assertEquals(listOf(PayOption.Classic(alipay), PayOption.Classic(wechat)), ShopLogic.options(s, "CNY", listOf(alipay, wechat)))
        // 外币在 App 里没有付款方式（PayPal、Stripe 只在网页上用）
        assertEquals(emptyList<PayOption>(), ShopLogic.options(s, "CAD", listOf(alipay)))
        assertEquals(emptyList<PayOption>(), ShopLogic.addonOptions(s, "CAD", listOf(alipay)))
        assertEquals(listOf(PayOption.Classic(alipay)), ShopLogic.addonOptions(s, "CNY", listOf(alipay)))
        assertEquals(28L, wechat.fee(1388))
        assertEquals(0L, alipay.fee(1388))
    }

    @Test
    fun columnsGroupByTierAndSortByTraffic() {
        val s = FatbeeShop.parseSummary("""{"data":{"checkout_currencies":["CNY"],"prices":{
            "1":{"CNY":{"monthly":1388}},"2":{"CNY":{"monthly":2688}},"3":{"CNY":{"monthly":5288}},"9":{"CNY":{"monthly":100}},"8":{"CNY":{}}}}}""")
        val plans = listOf(
            ShopPlan(2, 1, "B", null, "", 220, null, false),
            ShopPlan(1, 1, "A", null, "", 100, null, false),
            ShopPlan(3, 2, "C", null, "", 100, null, false),
            ShopPlan(9, 7, "Other", null, "", 10, null, false),
            ShopPlan(8, 1, "No price", null, "", 50, null, false),
        )
        val layout = BuyLayout(listOf(BuyLayout.Tier("标准", "Std", listOf(1), false), BuyLayout.Tier("至尊", "Pro", listOf(2), true)), null, null, emptyMap())
        val cols = ShopLogic.columns(plans, s, "CNY", layout)
        assertEquals(listOf(listOf(1, 2), listOf(3), listOf(9)), cols.map { c -> c.plans.map { it.id } })
        assertNull(cols.last().tier)
        // 没设档位：一列，按原顺序
        assertEquals(listOf(listOf(2, 1, 3, 9)), ShopLogic.columns(plans, s, "CNY", null).map { c -> c.plans.map { it.id } })
    }

    @Test
    fun planNameAndContentSplitByLanguage() {
        val p = ShopPlan(1, 1, "标准组 --- Standard", null, "中文说明\n---\nEnglish text", 100, 3, false)
        assertEquals("标准组", p.displayName(false))
        assertEquals("Standard", p.displayName(true))
        assertEquals("Own EN", p.copy(nameEn = "Own EN").displayName(true))
        assertTrue(p.displayContent(false).contains("中文说明"))
        assertTrue(p.displayContent(true).contains("English text"))
        assertFalse(p.displayContent(true).contains("中文说明"))
    }

    @Test
    fun plansSoldOutWhenCapacityIsText() {
        val plans = FatbeeShop.parsePlans("""{"data":[
            {"id":1,"group_id":1,"name":"A","transfer_enable":100,"capacity_limit":5},
            {"id":2,"group_id":1,"name":"B","transfer_enable":200,"capacity_limit":"已售罄"},
            {"id":3,"name":"C","device_limit":0}]}""")
        assertEquals(listOf(false, true, false), plans.map { it.soldOut })
        assertNull(plans[2].deviceLimit)
        assertNull(plans[2].groupId)
    }

    @Test
    fun layoutBannerAndNotes() {
        val l = FatbeeShop.parseLayout("""{"data":{"tiers":[{"name":{"zh":"标准","en":"Std"},"groups":[1,2],"style":"dark"}],
            "popular_plan_id":2,"banner":{"enabled":true,"title":{"zh":"优惠","en":"Deal"},"text":{"zh":"","en":""},"code":"X"},
            "method_notes":[{"payment_id":2,"text":{"zh":"手续费 {percent}%","en":"{percent}% fee"}}]}}""")
        assertEquals(listOf(1, 2), l.tiers.single().groups)
        assertTrue(l.tiers.single().dark)
        assertEquals(2, l.popularPlanId)
        assertEquals("Deal", l.banner?.titleEn)
        assertEquals("手续费 {percent}%" to "{percent}% fee", l.methodNotes[2])
        assertNull(FatbeeShop.parseLayout("""{"data":{"banner":{"enabled":false,"title":{"zh":"x"}}}}""").banner)
    }

    @Test
    fun quoteAndPriceChangedQuote() {
        val q = FatbeeShop.parseQuote("""{"status":"success","data":{"plan_id":1,"period":"monthly","currency":"CAD","price":399,
            "discount":40,"discount_source":"promo","change_kind":"queue","starts_at":1800000000,"upgrade_credit":0,"payable":359,
            "promo":{"code":"FATBEE10","applied":true}}}""")
        assertEquals(359L, q.payable)
        assertTrue(q.promoApplied)
        assertEquals("queue", q.changeKind)
        val fresh = FatbeeShop.quoteFromError("""{"status":"fail","code":"order.price_changed","quote":{"plan_id":1,"payable":420}}""")
        assertEquals(420L, fresh?.payable)
        assertNull(FatbeeShop.quoteFromError("""{"status":"fail","code":"order.pending"}"""))
        assertNull(FatbeeShop.quoteFromError(null))
    }

    @Test
    fun placedOrder() {
        val p = FatbeeShop.parsePlaced("""{"data":{"trade_no":"T1","currency":"CAD","status":0,"paid":false,"payable":359,"checkout":false,"paypal":true}}""")
        assertEquals("T1", p.tradeNo)
        assertTrue(p.foreignGateway)
        assertFalse(p.checkout)
        assertThrows<XboardException> { FatbeeShop.parsePlaced("""{"data":{"status":0}}""") }
    }

    @Test
    fun checkoutAcceptsOnlyPanelPathsAndHttpLinks() {
        val panel = "https://panel.example/"
        assertEquals(PayStep.Paid, FatbeeShop.parseCheckout("""{"type":-1,"data":true}""", panel))
        assertEquals(PayStep.QrCode("weixin://x"), FatbeeShop.parseCheckout("""{"type":0,"data":"weixin://x"}""", panel))
        assertEquals(PayStep.OpenUrl("https://panel.example/pay/abc"), FatbeeShop.parseCheckout("""{"type":1,"data":"/pay/abc"}""", panel))
        assertEquals(PayStep.OpenUrl("https://pay.example/x?a=1"), FatbeeShop.parseCheckout("""{"type":1,"data":"https://pay.example/x?a=1"}""", panel))
        assertThrows<XboardException> { FatbeeShop.parseCheckout("""{"type":1,"data":"//evil.example/x"}""", panel) }
        assertThrows<XboardException> { FatbeeShop.parseCheckout("""{"type":1,"data":"javascript:alert(1)"}""", panel) }
        assertThrows<XboardException> { FatbeeShop.parseCheckout("""{"message":"支付方式不可用"}""", panel) }
    }

    @Test
    fun ordersAndStatus() {
        val o = FatbeeShop.parseOrders("""{"data":[{"trade_no":"A","currency":"CNY","status":0,"online":1416,"payment_id":2,"created_at":10},
            {"trade_no":"B","status":3},{"status":0}]}""")
        assertEquals(listOf("A", "B"), o.map { it.tradeNo })
        assertEquals(2, o[0].paymentId)
        assertEquals("CNY", o[1].currency)
        assertTrue(OrderStatus.isPaid(OrderStatus.PROCESSING))
        assertTrue(OrderStatus.isPaid(OrderStatus.COMPLETED))
        assertFalse(OrderStatus.isPaid(OrderStatus.PENDING))
        assertFalse(OrderStatus.isPaid(OrderStatus.CANCELLED))
    }

    @Test
    fun addonOnlyForActivePaidPlanWithPrice() {
        val pack = AddonPack(300, 20, 10, allowCoupon = true, allowBalance = true, foreignCents = mapOf("CAD" to 119L))
        val info = SubscribeInfo("", "x", "A", 0, 0, 100, expiredAt = 2_000, resetDay = null, planId = 1, addon = pack)
        assertEquals(pack, ShopLogic.addonFor(info, "CNY", 1_000))
        assertEquals(119L, ShopLogic.addonFor(info, "CAD", 1_000)?.unitCents("CAD"))
        assertNull(ShopLogic.addonFor(info, "USD", 1_000), "no USD price")
        assertNull(ShopLogic.addonFor(info, "CNY", 3_000), "expired")
        assertNull(ShopLogic.addonFor(info.copy(trial = true), "CNY", 1_000), "trial")
        assertNull(ShopLogic.addonFor(info.copy(planId = null), "CNY", 1_000))
        assertNull(ShopLogic.addonFor(null, "CNY", 1_000))
    }

    @Test
    fun clientTokensAreFresh() {
        val a = FatbeeShop.newClientToken()
        assertTrue(a.length >= 16)
        assertFalse(a == FatbeeShop.newClientToken())
    }

    @Test
    fun premiumTabComesFirst() {
        val std = ShopLogic.Column(BuyLayout.Tier("标准系列", "Standard", listOf(1), false), emptyList())
        val pre = ShopLogic.Column(BuyLayout.Tier("至尊专线", "Premium", listOf(2), true), emptyList())
        val rest = ShopLogic.Column(null, emptyList())
        // 高端排最前（进购买页先看到它），其余顺序不变
        assertEquals(listOf(pre, std, rest), ShopLogic.tabs(listOf(std, pre, rest)))
        assertEquals(listOf(pre, std), ShopLogic.tabs(listOf(pre, std)))
        // 没有标成高端的档：原样
        assertEquals(listOf(std, rest), ShopLogic.tabs(listOf(std, rest)))
    }

    /** 横幅过了“最后一天”：中文界面不显示，英文界面不受这项管（和网页一样） */
    @Test
    fun bannerEndsOnlyInChinese() {
        fun banner(until: String) = FatbeeShop.parseLayout("""{"data":{"banner":{"enabled":true,"title":{"zh":"圣诞优惠","en":"Deal"}$until}}}""").banner!!
        val b = banner(""","until":"2026-12-25","until_at":1798268400""")
        assertEquals(1798268400L, b.untilAt)
        assertFalse(b.ended(english = false, nowMs = 1798268400_000L - 1))
        assertTrue(b.ended(english = false, nowMs = 1798268400_000L))
        assertFalse(b.ended(english = true, nowMs = 1798268400_000L))
        listOf("", ""","until_at":null""", ""","until_at":0""").forEach { assertFalse(banner(it).ended(english = false, nowMs = Long.MAX_VALUE / 2000)) }
    }

    /** 后台勾了“只在中文页显示”的档位：英文界面没有，会员正在用的那个套餐留着 */
    @Test
    fun chineseOnlyTiers() {
        val layout = FatbeeShop.parseLayout("""{"data":{"tiers":[{"name":{"zh":"标准","en":"Std"},"groups":[1]},
            {"name":{"zh":"团队","en":""},"groups":[],"plan_ids":[2,3],"zh_only":true}]}}""")
        val plans = FatbeeShop.parsePlans("""{"data":[{"id":1,"group_id":1,"name":"A"},{"id":2,"group_id":1,"name":"B"},{"id":3,"group_id":9,"name":"C"},{"id":4,"group_id":9,"name":"D"}]}""")
        fun shown(english: Boolean, mine: Int?) = ShopLogic.plansFor(plans, layout, english, mine).map { it.id }
        assertEquals(listOf(1, 2, 3, 4), shown(english = false, mine = null))
        assertEquals(listOf(1, 4), shown(english = true, mine = null))
        assertEquals(listOf(1, 3, 4), shown(english = true, mine = 3))
        assertEquals(listOf(1, 2, 3, 4), ShopLogic.plansFor(plans, null, true, null).map { it.id })
    }
}
