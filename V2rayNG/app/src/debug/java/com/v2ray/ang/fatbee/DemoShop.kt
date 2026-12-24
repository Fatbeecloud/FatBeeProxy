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

/**
 * 只在调试版里：购买页的演示数据，用来截图给站长验收，不连面板、不下真单。
 * 打开方式：调试版 BuyActivity 带 extra fatbee_demo=true。
 */
object DemoShop : ShopSource {
    // 价格和线上面板一致（2026-12-09 站长批准的加币价，含年付）
    private val cny = mapOf(
        1 to listOf(1388L, 3888L, 7288L, 13888L), 2 to listOf(2688L, 7888L, 14888L, 28888L), 4 to listOf(3888L, 10888L, 20888L, 39888L),
        5 to listOf(2888L, 7888L, 14888L, 28800L), 3 to listOf(5288L, 14888L, 28888L, 52888L), 6 to listOf(6888L, 19888L, 38888L, 76888L),
    )
    private val cad = mapOf(
        1 to listOf(399L, 999L, 1899L, 3499L), 2 to listOf(699L, 1999L, 3799L, 7299L), 4 to listOf(999L, 2799L, 5299L, 9999L),
        5 to listOf(799L, 1999L, 3799L, 7299L), 3 to listOf(1399L, 3799L, 7299L, 13299L), 6 to listOf(1799L, 4999L, 9799L, 19299L),
    )
    private val keys = listOf("monthly", "quarterly", "half_yearly", "yearly")
    private var checks = 0

    override fun summary() = ShopSummary(
        currencies = listOf("CNY", "CAD"),
        balances = mapOf("CNY" to 1288L),
        vipPercent = 0,
        paypal = true,
        stripeCurrencies = listOf("CAD"),
        prices = (cny.keys).associateWith { id ->
            mapOf("CNY" to keys.zip(cny[id]!!).toMap(), "CAD" to keys.zip(cad[id]!!).toMap())
        },
    )

    override fun plans() = listOf(
        ShopPlan(1, 1, "💡标准组-100G/月 --- 💡Standard 100 GB/mo", null, "日常上网、看视频够用\n---\nEveryday browsing and video", 100, 3, false),
        ShopPlan(2, 1, "💡进阶版-220GB/月 --- 💡Plus 220 GB/mo", null, "高清视频、多设备\n---\nHD video, more devices", 220, 5, false),
        ShopPlan(4, 1, "💡豪华版-360GB/月 --- 💡Deluxe 360 GB/mo", null, "全家一起用\n---\nFor the whole family", 360, 8, false),
        ShopPlan(5, 2, "至尊专线顶级优化-50G/月 --- Premium line 50 GB/mo", null, "专线优化，晚高峰也稳\n---\nDedicated line, steady at peak hours", 50, 3, false),
        ShopPlan(3, 2, "至尊专线顶级优化-100G/月 --- Premium line 100 GB/mo", null, "专线优化，晚高峰也稳\n---\nDedicated line, steady at peak hours", 100, 5, false),
        ShopPlan(6, 2, "至尊专线顶级优化-150G/月 --- Premium line 150 GB/mo", null, "专线优化，晚高峰也稳\n---\nDedicated line, steady at peak hours", 150, 8, false),
    )

    override fun layout() = BuyLayout(
        tiers = listOf(
            BuyLayout.Tier("标准系列", "Standard", listOf(1), false),
            BuyLayout.Tier("至尊专线", "Premium line", listOf(2), true),
        ),
        popularPlanId = 2,
        banner = BuyLayout.Banner("新会员首单优惠", "New member offer", "结算时输入折扣码 FATBEE10 立减 10%", "Enter FATBEE10 at checkout for 10% off", "FATBEE10"),
        packTiers = listOf(
            BuyLayout.PackTier(
                "至尊线路流量包" to "Premium data packs", listOf(21, 22, 23), 22, dark = true,
                pointsZh = listOf("全部至尊线路", "设备数不限"), pointsEn = listOf("All premium lines", "Unlimited devices"),
                texts = mapOf(
                    "badge" to ("热卖" to "Popular"),
                    "desc" to ("晚高峰也稳，**用完为止**" to "Steady at peak hours, **use it until it runs out**"),
                    "diff" to ("**至尊线路**：专线优化，适合看视频、开会。" to "**Premium**: dedicated lines, good for video and meetings."),
                    "foot" to ("流量包在服务运营期间有效，线路可能会调整。" to "Data packs are valid while the service operates. Lines may change."),
                ),
            ),
            BuyLayout.PackTier(
                "高级线路流量包" to "Standard data packs", listOf(24, 25), null, dark = false,
                pointsZh = emptyList(), pointsEn = emptyList(), texts = emptyMap(),
            ),
        ),
        methodNotes = mapOf(2 to ("微信支付另收 {percent}% 手续费" to "WeChat Pay adds a {percent}% fee")),
    )

    private fun pack(id: Int, group: Int, gb: Long, price: Long, final: Long, blocked: Pair<String, String>? = null) =
        DataPack(id, group, "流量包 ${gb}G --- Data pack ${gb} GB", null, gb, price, price - final, final, (final * 20 + gb) / (gb * 2), 20.takeIf { price != final }, blocked)

    // 演示价，不是线上价
    override fun dataPacks() = listOf(
        pack(21, 2, 300, 29800, 23840), pack(22, 2, 500, 62600, 50080), pack(23, 2, 900, 128000, 102400),
        pack(24, 1, 300, 19800, 15840), pack(25, 1, 900, 49800, 39840, "你后面还排着别的套餐，请先联系客服" to "You have another plan queued. Please contact support first"),
    )

    override fun account() = SubscribeInfo(
        subscribeUrl = "", email = "demo", planName = "💡标准组-100G/月", upload = 0, download = 37L shl 30, total = 100L shl 30,
        expiredAt = System.currentTimeMillis() / 1000 + 20 * 86400, resetDay = null, planId = 1,
        addon = AddonPack(300, 20, 10, allowCoupon = true, allowBalance = true, foreignCents = mapOf("CAD" to 119L), expiry = "never"),
        addons = listOf(AddonRecord(12L shl 30, dataPack = true)),
    )

    private fun packQuote(p: DataPack, promo: String): Quote {
        val own = promo.isNotEmpty()
        val upgrade = p.groupId == 2
        val credit = if (upgrade) 820L else 0L
        return Quote(
            p.id, "reset_traffic", "CNY", p.price, p.discount, "promo", changeKind = if (upgrade) "upgrade" else null, startsAt = null,
            upgradeCredit = credit, upgradeExcess = 0, balanceUsed = 0, payable = p.afterDiscount - credit,
            promoCode = "DEMO20", promoApplied = true,
            promoErrorZh = if (own) "折扣码不存在或已过期" else null, promoErrorEn = if (own) "This code doesn't exist or has expired" else null,
            promoErrorCode = null, promoNoteZh = null, promoNoteEn = null, autoPromo = true, packMode = if (upgrade) "upgrade" else "add",
        )
    }

    override fun quote(planId: Int, period: String, currency: String, promo: String, pack: String?, units: Int): Quote {
        dataPacks().firstOrNull { it.id == planId }?.let { return packQuote(it, promo) }
        val price = if (pack == "addon") 119L * units
        else (if (currency == "CNY") cny else cad)[planId]!![keys.indexOf(period)]
        val ok = promo == "FATBEE10"
        val discount = if (ok) price / 10 else 0
        val bad = promo.isNotEmpty() && !ok
        return Quote(
            planId, period, currency, price, discount, if (ok) "promo" else "none",
            changeKind = if (pack == null && planId == 1) "queue" else if (pack == null) "upgrade" else null,
            startsAt = if (pack == null && planId == 1) account().expiredAt else null,
            upgradeCredit = if (pack == null && planId != 1) (if (currency == "CNY") 820 else 210) else 0,
            upgradeExcess = 0, balanceUsed = 0,
            payable = (price - discount - if (pack == null && planId != 1) (if (currency == "CNY") 820 else 210) else 0).coerceAtLeast(0),
            promoCode = promo.ifEmpty { null }, promoApplied = ok,
            promoErrorZh = if (bad) "折扣码不存在或已过期" else null, promoErrorEn = if (bad) "This code doesn't exist or has expired" else null,
            promoErrorCode = null, promoNoteZh = null, promoNoteEn = null,
        )
    }

    override fun order(q: Quote, clientToken: String, pack: String?, units: Int) =
        PlacedOrder("2026120912345678", q.currency, OrderStatus.PENDING, false, q.payable, q.currency == "CNY", q.currency != "CNY")

    override fun paymentMethods() = listOf(
        PayMethod(1, "支付宝", "EPay", 0, 0.0, maxAmount = 50100, brand = "alipay"),
        PayMethod(2, "微信", "EPay", 0, 2.0, maxAmount = 50100, brand = "wechat"),
        PayMethod(3, "微信（大额支付）", "EPay", 0, 2.0, maxAmount = 100100, feeFreeFrom = 50000, brand = "wechat"),
    )
    override fun checkout(tradeNo: String, methodId: Int): PayStep { checks = 0; return PayStep.OpenUrl("demo") }

    /** 前 6 次（约 18 秒）待付款，之后算付好了，方便截到“等待”和“成功”两页 */
    override fun check(tradeNo: String): Int = if (++checks > 6) OrderStatus.COMPLETED else OrderStatus.PENDING
    override fun orders() = emptyList<ShopOrder>()
    override fun cancel(tradeNo: String) {}
    override fun orderCnyAddon(planId: Int, units: Int, coupon: String) = "2026120912345679"
    override fun orderTotal(tradeNo: String) = 300L
    override fun afterPaid() {}
}
