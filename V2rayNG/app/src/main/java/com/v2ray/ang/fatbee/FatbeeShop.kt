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
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.v2ray.ang.fatbee.XboardApi.long
import com.v2ray.ang.fatbee.XboardApi.str
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.security.SecureRandom

// ============================== 数据 ==============================

/** 一种币的写法。金额一律是“分”（日元也是分，总是整百） */
object Money {
    fun symbol(currency: String): String = when (currency) {
        "CNY" -> "¥"
        "USD" -> "US$"
        "CAD" -> "C$"
        "EUR" -> "€"
        "GBP" -> "£"
        "JPY" -> "JP¥"
        else -> "$currency "
    }

    fun format(cents: Long, currency: String): String {
        val sign = if (cents < 0) "−" else ""
        val abs = kotlin.math.abs(cents)
        val body = if (currency == "JPY") "${abs / 100}" else "${abs / 100}.${(abs % 100).toString().padStart(2, '0')}"
        return sign + symbol(currency) + body
    }
}

/** 付款周期，顺序和网页一样 */
enum class Period(val key: String) {
    MONTHLY("monthly"), QUARTERLY("quarterly"), HALF_YEARLY("half_yearly"),
    YEARLY("yearly"), TWO_YEARLY("two_yearly"), THREE_YEARLY("three_yearly");

    companion object {
        fun of(key: String): Period? = entries.firstOrNull { it.key == key }
    }
}

/** /fatbee/wallet/summary：开了哪些币、余额（只显示）、各套餐各周期的价格（分） */
data class ShopSummary(
    val currencies: List<String>,
    val balances: Map<String, Long>,
    val vipPercent: Int,
    val paypal: Boolean,
    val stripeCurrencies: List<String>,
    /** planId → 币种 → 周期 key → 分 */
    val prices: Map<Int, Map<String, Map<String, Long>>>,
) {
    fun price(planId: Int, currency: String, period: String): Long? = prices[planId]?.get(currency)?.get(period)?.takeIf { it > 0 }
    fun periods(planId: Int, currency: String): List<Period> =
        Period.entries.filter { price(planId, currency, it.key) != null }
}

/** /user/plan/fetch 里显示用的部分 */
data class ShopPlan(
    val id: Int,
    val groupId: Int?,
    val name: String,
    val nameEn: String?,
    val content: String,
    val transferGb: Long?,
    val deviceLimit: Int?,
    val soldOut: Boolean,
) {
    /** 名字：英文界面优先用 name_en；“中文 --- English”这种写法按语言取一半（和网页一样） */
    fun displayName(english: Boolean): String = shopName(name, nameEn, english)

    /** 说明：一行只有 --- 的上面是中文、下面是英文（正好两段时才拆） */
    fun displayContent(english: Boolean): String {
        val parts = content.split(Regex("(?m)^\\s*---\\s*$"))
        val text = if (parts.size == 2) (if (english) parts[1] else parts[0]) else content
        return FatbeeText.plain(text)
    }
}

/** 购买页分档（后台“套餐 → 购买页”）：只取 App 用得到的部分 */
data class BuyLayout(
    val tiers: List<Tier>,
    val popularPlanId: Int?,
    val banner: Banner?,
    val methodNotes: Map<Int, Pair<String, String>>,
    /** “按流量”页的分组（1.4.0） */
    val packTiers: List<PackTier> = emptyList(),
    /** 后台设成“手动排”：组里照后台的先后，不按流量大小排 */
    val manualOrder: Boolean = false,
    /** “按包月 / 按流量”两个按钮和推荐标签上的字（后台可改，只有中文）：month、month_hint、pack、hint、badge、line、pick */
    val packCard: Map<String, CustomText> = emptyMap(),
    /** 付款方式的提示（后台可改，只有中文）：high、low、over */
    val payTips: Map<String, CustomText> = emptyMap(),
    /** “按包月”“按流量”两页最下面各一句小字 */
    val monthNote: Pair<String, String>? = null,
    val packNote: Pair<String, String>? = null,
    /** 买流量包自动用的优惠码（只用来照站长写的大小写显示） */
    val autoPromoCode: String? = null,
) {
    /** zhOnly = 后台勾了“只在中文页显示” */
    data class Tier(val nameZh: String, val nameEn: String, val groups: List<Int>, val dark: Boolean, val planIds: List<Int> = emptyList(), val zhOnly: Boolean = false)
    /** custom = 站长改过；改过又清空 = 不显示 */
    data class CustomText(val custom: Boolean, val text: String)
    data class PackTier(
        val name: Pair<String, String>,
        val planIds: List<Int>,
        val popularPlanId: Int?,
        val dark: Boolean,
        val pointsZh: List<String>,
        val pointsEn: List<String>,
        /** desc、badge、foot、order_note、slogan、diff：填了才有 */
        val texts: Map<String, Pair<String, String>>,
    ) {
        fun points(english: Boolean): List<String> =
            if (english) pointsEn.ifEmpty { pointsZh } else pointsZh.ifEmpty { pointsEn }
    }
    /** [untilAt]：后台填的“最后一天”结束的时刻（Unix 秒），没填是 null */
    data class Banner(val titleZh: String, val titleEn: String, val textZh: String, val textEn: String, val code: String, val untilAt: Long? = null) {
        /** 过了最后一天就不显示。只管中文界面，英文的没有截止日（和网页一样） */
        fun ended(english: Boolean, nowMs: Long): Boolean = !english && untilAt != null && nowMs >= untilAt * 1000
    }
}

/** 算价结果（/fatbee/wallet/quote），金额都是分 */
data class Quote(
    val planId: Int,
    val period: String,
    val currency: String,
    val price: Long,
    val discount: Long,
    val discountSource: String,
    val changeKind: String?,
    val startsAt: Long?,
    val upgradeCredit: Long,
    val upgradeExcess: Long,
    val balanceUsed: Long,
    val payable: Long,
    val promoCode: String?,
    val promoApplied: Boolean,
    val promoErrorZh: String?,
    val promoErrorEn: String?,
    val promoErrorCode: String?,
    val promoNoteZh: String?,
    val promoNoteEn: String?,
    /** 折扣码是面板自动带上的（流量包） */
    val autoPromo: Boolean = false,
    /** 流量包付款后走哪条路：new / add / switch / upgrade（换到更高线路，要先问会员）；套餐是 null */
    val packMode: String? = null,
)

/** 下单结果（/fatbee/wallet/order） */
data class PlacedOrder(
    val tradeNo: String,
    val currency: String,
    val status: Int,
    val paid: Boolean,
    val payable: Long,
    /** 人民币：接着走面板的付款方式 */
    val checkout: Boolean,
    /** 外币：接着走 PayPal / Stripe */
    val foreignGateway: Boolean,
)

/** 人民币付款方式（/user/order/getPaymentMethod；App 里只留易支付的） */
data class PayMethod(
    val id: Int, val name: String, val payment: String, val feeFixed: Long, val feePercent: Double,
    /** 应付满这么多（分）就不能用；旧面板没有这几项 */
    val maxAmount: Long? = null,
    /** 应付满这么多（分）免手续费 */
    val feeFreeFrom: Long? = null,
    /** alipay / wechat，画图标用 */
    val brand: String? = null,
) {
    fun fee(cents: Long): Long = PayRules.fee(this, cents)
}

/** 付款下一步：打开网址 / 已经付好 / 显示二维码（网页才有，App 里退回网页） */
sealed interface PayStep {
    data class OpenUrl(val url: String) : PayStep
    data object Paid : PayStep
    data class QrCode(val content: String) : PayStep
}

/** “我的订单”里的一条（/fatbee/wallet/orders） */
/** online = 还要在线付的钱（含手续费）；paymentId = 人民币订单已经选定的付款方式 */
data class ShopOrder(val tradeNo: String, val currency: String, val status: Int, val online: Long, val paymentId: Int?, val createdAt: Long)

/** 订单状态：0 待付款、1 处理中（已付款在开通）、2 已取消、3 已完成、4 已折抵 */
object OrderStatus {
    const val PENDING = 0
    const val PROCESSING = 1
    const val CANCELLED = 2
    const val COMPLETED = 3
    const val DISCOUNTED = 4
    fun isPaid(s: Int) = s == PROCESSING || s == COMPLETED
}

// ============================== 接口 ==============================

/**
 * 购买用的面板接口（和网页购买页是同一套）：价格、优惠、能不能买全由面板算，App 只显示和转交。
 * App 不做余额抵扣：算价、下单时一律 use_balance = false。
 * 都是阻塞调用，必须在后台线程里用。
 */
object FatbeeShop {

    private val JSON = "application/json; charset=utf-8".toMediaType()
    private val random = SecureRandom()

    private fun auth(): String = FatbeeSession.authData ?: throw XboardException("Not signed in", 403)

    private fun get(path: String, query: Map<String, String> = emptyMap()): Request {
        val url = "${FatbeeConfig.PANEL_URL}$path".toHttpUrl().newBuilder().apply {
            query.forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()
        return Request.Builder().url(url).get()
            .header("Accept", "application/json")
            .header("Content-Language", XboardApi.language())
            .header("Authorization", auth())
            .build()
    }

    private fun post(path: String, body: JsonObject): Request =
        Request.Builder().url("${FatbeeConfig.PANEL_URL}$path")
            .post(body.toString().toRequestBody(JSON))
            .header("Accept", "application/json")
            .header("Content-Language", XboardApi.language())
            .header("Authorization", auth())
            .build()

    @Throws(IOException::class)
    fun summary(): ShopSummary = XboardApi.execute(get("/api/v1/fatbee/wallet/summary"), ::parseSummary)

    @Throws(IOException::class)
    fun plans(): List<ShopPlan> = XboardApi.execute(get("/api/v1/user/plan/fetch"), ::parsePlans)

    /** 购买页分档；拿不到就当没有分档（照套餐顺序排） */
    fun layout(): BuyLayout? = runCatching { XboardApi.execute(get("/api/v1/fatbee/wallet/buy-page"), ::parseLayout) }.getOrNull()

    /** 在卖的不过期流量包；旧面板没有这个接口、接口出错都当作没有在卖，不影响包月购买 */
    fun dataPacks(): List<DataPack> = runCatching {
        XboardApi.execute(get("/api/v1/fatbee/wallet/data-packs", mapOf("currency" to "CNY")), ::parseDataPacks)
    }.getOrDefault(emptyList())

    /** 算价。pack = "addon" 时是流量补充包（period 用 reset_traffic，units 是份数） */
    @Throws(IOException::class)
    fun quote(planId: Int, period: String, currency: String, promo: String, pack: String? = null, units: Int = 1): Quote =
        XboardApi.execute(post("/api/v1/fatbee/wallet/quote", quoteBody(planId, period, currency, promo, pack, units)), ::parseQuote)

    /** 下单：把刚才算价看到的金额一起带上，面板对不上就拒绝（order.price_changed），不会多扣钱 */
    @Throws(IOException::class)
    fun order(q: Quote, clientToken: String, pack: String? = null, units: Int = 1): PlacedOrder {
        val body = quoteBody(q.planId, q.period, q.currency, orderPromo(q), pack, units).apply {
            addProperty("expect_payable", q.payable)
            addProperty("expect_balance", q.balanceUsed)
            if (q.changeKind != null) addProperty("expect_kind", q.changeKind) else add("expect_kind", JsonNull.INSTANCE)
            if (q.startsAt != null) addProperty("expect_start", q.startsAt) else add("expect_start", JsonNull.INSTANCE)
            addProperty("expect_credit", q.upgradeCredit)
            addProperty("expect_excess", q.upgradeExcess)
            addProperty("client_token", clientToken)
        }
        return XboardApi.execute(post("/api/v1/fatbee/wallet/order", body), ::parsePlaced)
    }

    /** 下单时带的折扣码：没用上的不带；面板自动带的也不带（和网页一样，下单时面板自己再带一次） */
    internal fun orderPromo(q: Quote): String = if (q.promoApplied && !q.autoPromo) q.promoCode.orEmpty() else ""

    internal fun quoteBody(planId: Int, period: String, currency: String, promo: String, pack: String?, units: Int) = JsonObject().apply {
        addProperty("plan_id", planId)
        addProperty("period", period)
        addProperty("currency", currency)
        addProperty("promo_code", promo.trim().uppercase())
        addProperty("use_balance", false)   // App 不做余额抵扣（站长 12-09 定）
        if (pack != null) {
            addProperty("pack", pack)
            addProperty("units", units)
        }
    }

    /** 下单用的“这一次”记号：同一次选择重试时不变，面板据此不会重复下单 */
    fun newClientToken(): String = ByteArray(16).also(random::nextBytes).joinToString("") { "%02x".format(it) }

    @Throws(IOException::class)
    fun paymentMethods(): List<PayMethod> =
        ShopLogic.epayOnly(XboardApi.execute(get("/api/v1/user/order/getPaymentMethod", mapOf("currency" to "CNY")), ::parseMethods))

    /** 人民币订单付款（易支付）：返回要打开的网址（面板自己的页面会补上面板地址） */
    @Throws(IOException::class)
    fun checkout(tradeNo: String, methodId: Int): PayStep {
        val body = JsonObject().apply {
            addProperty("trade_no", tradeNo)
            addProperty("method", methodId)
        }
        return XboardApi.execute(post("/api/v1/user/order/checkout", body)) { parseCheckout(it, FatbeeConfig.PANEL_URL) }
    }

    /** 查订单状态。外币订单付清之前面板订单表里还没有它，会回“订单不存在”：这时返回 null（当作还在等） */
    @Throws(IOException::class)
    fun check(tradeNo: String): Int? = try {
        XboardApi.execute(get("/api/v1/user/order/check", mapOf("trade_no" to tradeNo))) { dataInt(it) }
    } catch (e: XboardException) {
        if (e.httpCode == 400 || e.httpCode == 404) null else throw e
    }

    @Throws(IOException::class)
    fun orders(): List<ShopOrder> = XboardApi.execute(get("/api/v1/fatbee/wallet/orders"), ::parseOrders)

    /** 取消待付款订单：先用钱包接口（人民币、外币都行），找不到再用原版接口 */
    @Throws(IOException::class)
    fun cancel(tradeNo: String) {
        try {
            XboardApi.execute(post("/api/v1/fatbee/wallet/order/cancel", JsonObject().apply { addProperty("trade_no", tradeNo) })) { }
        } catch (e: XboardException) {
            if (e.code != "order.not_found" && e.httpCode != 404) throw e
            XboardApi.execute(post("/api/v1/user/order/cancel", JsonObject().apply { addProperty("trade_no", tradeNo) })) { }
        }
    }

    /**
     * 人民币流量补充包：走原版下单接口（钱包接口只管外币补充包）。
     * 注意：这条路面板会自动先用人民币余额抵扣（面板规则，没有开关）。返回订单号。
     */
    @Throws(IOException::class)
    fun orderCnyAddon(planId: Int, units: Int, coupon: String): String {
        val body = JsonObject().apply {
            addProperty("plan_id", planId)
            addProperty("period", "reset_price")
            addProperty("pack", "addon")
            addProperty("units", units)
            if (coupon.isNotBlank()) addProperty("coupon_code", coupon.trim())
        }
        return XboardApi.execute(post("/api/v1/user/order/save", body)) { text ->
            val trade = try {
                JsonParser.parseString(text).asJsonObject.str("data")
            } catch (e: Exception) {
                null
            }
            trade?.takeIf { it.isNotBlank() } ?: throw XboardException("Bad response")
        }
    }

    /** 原版订单详情里的还要付多少（分） */
    @Throws(IOException::class)
    fun orderTotal(tradeNo: String): Long =
        XboardApi.execute(get("/api/v1/user/order/detail", mapOf("trade_no" to tradeNo))) { XboardApi.dataObject(it).long("total_amount") ?: 0L }

    // ---------- 解析（单独拿出来，方便单元测试） ----------

    private fun root(text: String): JsonObject = try {
        JsonParser.parseString(text).asJsonObject
    } catch (e: Exception) {
        throw XboardException("Bad response")
    }

    private fun JsonObject.obj(key: String): JsonObject? = get(key)?.takeIf { it.isJsonObject }?.asJsonObject
    private fun JsonObject.arr(key: String): JsonArray? = get(key)?.takeIf { it.isJsonArray }?.asJsonArray
    private fun JsonObject.bool(key: String): Boolean =
        get(key)?.takeIf { it.isJsonPrimitive }?.let { p -> runCatching { p.asBoolean }.getOrNull() ?: runCatching { p.asInt != 0 }.getOrNull() } ?: false
    private fun JsonObject.bi(key: String): Pair<String, String> {
        val o = obj(key)
        return (o?.str("zh")?.trim().orEmpty()) to (o?.str("en")?.trim().orEmpty())
    }
    private fun JsonObject.ints(key: String): List<Int> = arr(key)?.mapNotNull { runCatching { it.asInt }.getOrNull() }.orEmpty()
    private fun JsonObject.custom(key: String): Map<String, BuyLayout.CustomText> = obj(key)?.entrySet()?.mapNotNull { (k, v) ->
        v.takeIf { it.isJsonObject }?.asJsonObject?.let { k to BuyLayout.CustomText(it.bool("custom"), it.str("text").orEmpty()) }
    }?.toMap().orEmpty()
    private fun JsonElement.strings(): List<String> =
        if (isJsonArray) asJsonArray.mapNotNull { it.takeIf { e -> e.isJsonPrimitive }?.asString } else emptyList()

    internal fun parseSummary(text: String): ShopSummary {
        val d = XboardApi.dataObject(text)
        val balances = d.obj("balances")?.entrySet()?.mapNotNull { (k, v) ->
            v.takeIf { it.isJsonPrimitive }?.let { runCatching { k to it.asLong }.getOrNull() }
        }?.toMap().orEmpty()
        val prices = d.obj("prices")?.entrySet()?.mapNotNull { (planId, byCur) ->
            val id = planId.toIntOrNull() ?: return@mapNotNull null
            val cur = byCur.takeIf { it.isJsonObject }?.asJsonObject?.entrySet()?.associate { (c, periods) ->
                c to (periods.takeIf { it.isJsonObject }?.asJsonObject?.entrySet()?.mapNotNull { (p, v) ->
                    v.takeIf { it.isJsonPrimitive }?.let { runCatching { p to it.asLong }.getOrNull() }
                }?.toMap().orEmpty())
            }.orEmpty()
            id to cur
        }?.toMap().orEmpty()
        return ShopSummary(
            currencies = d.get("checkout_currencies")?.strings().orEmpty(),
            balances = balances,
            vipPercent = d.long("vip_percent")?.toInt() ?: 0,
            paypal = d.bool("usd_checkout"),
            stripeCurrencies = d.get("stripe_currencies")?.strings().orEmpty(),
            prices = prices,
        )
    }

    internal fun parsePlans(text: String): List<ShopPlan> {
        val arr = root(text).arr("data") ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val id = o.long("id")?.toInt() ?: return@mapNotNull null
            val cap = o.get("capacity_limit")
            ShopPlan(
                id = id,
                groupId = o.long("group_id")?.toInt(),
                name = o.str("name").orEmpty(),
                nameEn = o.str("name_en"),
                content = o.str("content").orEmpty(),
                transferGb = o.long("transfer_enable"),
                deviceLimit = o.long("device_limit")?.toInt()?.takeIf { it > 0 },
                // capacity_limit 是数字（还剩几个）或“已售罄”这类字
                soldOut = cap != null && cap.isJsonPrimitive && cap.asJsonPrimitive.isString && cap.asString.toLongOrNull() == null,
            )
        }
    }

    internal fun parseLayout(text: String): BuyLayout {
        val d = XboardApi.dataObject(text)
        val tiers = d.arr("tiers")?.mapNotNull { el ->
            val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val (zh, en) = o.bi("name")
            BuyLayout.Tier(zh, en, o.ints("groups"), o.str("style") == "dark", o.ints("plan_ids"), o.bool("zh_only"))
        }.orEmpty()
        val banner = d.obj("banner")?.takeIf { it.bool("enabled") }?.let { b ->
            val (tz, te) = b.bi("title")
            val (xz, xe) = b.bi("text")
            val code = b.str("code")?.trim().orEmpty()
            if (tz.isEmpty() && te.isEmpty() && xz.isEmpty() && xe.isEmpty() && code.isEmpty()) null
            else BuyLayout.Banner(tz, te, xz, xe, code, b.long("until_at")?.takeIf { it > 0 })
        }
        val notes = d.arr("method_notes")?.mapNotNull { el ->
            val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val id = o.long("payment_id")?.toInt() ?: return@mapNotNull null
            id to o.bi("text")
        }?.toMap().orEmpty()
        val packTiers = d.arr("pack_tiers")?.mapNotNull { el ->
            val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            BuyLayout.PackTier(
                name = o.bi("name"),
                planIds = o.ints("plan_ids"),
                popularPlanId = o.long("popular_plan_id")?.toInt(),
                dark = o.str("style") == "dark",
                pointsZh = o.obj("points")?.get("zh")?.strings().orEmpty().filter { it.isNotBlank() },
                pointsEn = o.obj("points")?.get("en")?.strings().orEmpty().filter { it.isNotBlank() },
                texts = PACK_TEXTS.associateWith { o.bi(it) }.filterValues { it.first.isNotEmpty() || it.second.isNotEmpty() },
            )
        }.orEmpty()
        val modeNotes = d.obj("mode_notes")
        return BuyLayout(
            tiers, d.long("popular_plan_id")?.toInt(), banner, notes,
            packTiers = packTiers,
            manualOrder = d.str("plan_order") == "manual",
            packCard = d.custom("pack_card"),
            payTips = d.custom("pay_tips"),
            monthNote = modeNotes?.bi("month"),
            packNote = modeNotes?.bi("pack"),
            autoPromoCode = d.obj("auto_promo")?.str("code"),
        )
    }

    private val PACK_TEXTS = listOf("desc", "badge", "foot", "order_note", "slogan", "diff")

    internal fun parseDataPacks(text: String): List<DataPack> {
        val arr = root(text).arr("data") ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val price = o.long("price")?.takeIf { it > 0 } ?: return@mapNotNull null
            DataPack(
                id = o.long("id")?.toInt() ?: return@mapNotNull null,
                groupId = o.long("group_id")?.toInt(),
                name = o.str("name").orEmpty(),
                nameEn = o.str("name_en"),
                gb = o.long("gb")?.takeIf { it > 0 } ?: return@mapNotNull null,
                price = price,
                discount = o.long("discount") ?: 0,
                afterDiscount = o.long("after_discount") ?: price,
                per10gb = o.long("per_10gb") ?: 0,
                percentOff = o.long("percent_off")?.toInt(),
                blocked = o.obj("blocked")?.let { it.str("zh").orEmpty() to it.str("en").orEmpty() },
            )
        }
    }

    internal fun parseQuote(text: String): Quote = quoteFrom(XboardApi.dataObject(text))

    internal fun quoteFrom(d: JsonObject): Quote {
        val promo = d.obj("promo")
        val err = d.obj("promo_error")
        val note = d.obj("promo_note")
        return Quote(
            planId = d.long("plan_id")?.toInt() ?: 0,
            period = d.str("period").orEmpty(),
            currency = d.str("currency").orEmpty(),
            price = d.long("price") ?: 0,
            discount = d.long("discount") ?: 0,
            discountSource = d.str("discount_source") ?: "none",
            changeKind = d.str("change_kind"),
            startsAt = d.long("starts_at"),
            upgradeCredit = d.long("upgrade_credit") ?: 0,
            upgradeExcess = d.long("upgrade_excess") ?: 0,
            balanceUsed = d.long("balance_used") ?: 0,
            payable = d.long("payable") ?: 0,
            promoCode = promo?.str("code"),
            promoApplied = promo?.bool("applied") ?: false,
            promoErrorZh = err?.str("zh"),
            promoErrorEn = err?.str("en"),
            promoErrorCode = err?.str("code"),
            promoNoteZh = note?.str("zh"),
            promoNoteEn = note?.str("en"),
            autoPromo = d.bool("auto_promo"),
            packMode = d.str("pack_mode"),
        )
    }

    /** order.price_changed 时面板会带上新的算价（quote 字段） */
    internal fun quoteFromError(body: String?): Quote? = runCatching {
        root(body.orEmpty()).obj("quote")?.let(::quoteFrom)
    }.getOrNull()

    internal fun parsePlaced(text: String): PlacedOrder {
        val d = XboardApi.dataObject(text)
        return PlacedOrder(
            tradeNo = d.str("trade_no") ?: throw XboardException("Bad response"),
            currency = d.str("currency").orEmpty(),
            status = d.long("status")?.toInt() ?: 0,
            paid = d.bool("paid"),
            payable = d.long("payable") ?: 0,
            checkout = d.bool("checkout"),
            foreignGateway = d.bool("paypal"),
        )
    }

    internal fun parseMethods(text: String): List<PayMethod> {
        val arr = root(text).arr("data") ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            PayMethod(
                id = o.long("id")?.toInt() ?: return@mapNotNull null,
                name = o.str("name").orEmpty(),
                payment = o.str("payment").orEmpty(),
                feeFixed = o.long("handling_fee_fixed") ?: 0,
                feePercent = o.get("handling_fee_percent")?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asDouble }.getOrNull() } ?: 0.0,
                maxAmount = o.long("max_amount"),
                feeFreeFrom = o.long("fee_free_from"),
                // 面板给了 brand 但是 null（例如 QQ 钱包）：存空字，用通用样子，不按名字猜
                brand = if (o.has("brand")) o.str("brand").orEmpty() else null,
            )
        }
    }

    /**
     * 原版付款接口的回答（外面没有 status 包装）：
     * type -1 = 不用付钱已开通；0 = 二维码内容；1 = 网址（面板自己的页面是 /开头的路径）。
     * 只接受面板自己的路径和 http(s) 网址，别的一律不打开。
     */
    internal fun parseCheckout(text: String, panelUrl: String): PayStep {
        val o = root(text)
        val type = o.long("type")?.toInt() ?: throw XboardException(o.str("message") ?: "Bad response")
        return when (type) {
            -1 -> PayStep.Paid
            0 -> PayStep.QrCode(o.str("data") ?: throw XboardException("Bad response"))
            1 -> {
                val url = o.str("data")?.trim().orEmpty()
                when {
                    Regex("^/(?!/)[^\\s\\\\]*$").matches(url) && url.none { it.isISOControl() } -> PayStep.OpenUrl(panelUrl.trimEnd('/') + url)
                    Regex("^https?://\\S+$", RegexOption.IGNORE_CASE).matches(url) -> PayStep.OpenUrl(url)
                    else -> throw XboardException("Bad payment link")
                }
            }
            else -> throw XboardException("Bad response")
        }
    }

    internal fun parseOrders(text: String): List<ShopOrder> {
        val arr = root(text).arr("data") ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            ShopOrder(
                tradeNo = o.str("trade_no") ?: return@mapNotNull null,
                currency = o.str("currency") ?: "CNY",
                status = o.long("status")?.toInt() ?: return@mapNotNull null,
                online = o.long("online") ?: 0,
                paymentId = o.long("payment_id")?.toInt(),
                createdAt = o.long("created_at") ?: 0,
            )
        }
    }

    private fun dataInt(text: String): Int =
        root(text).get("data")?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asInt }.getOrNull() } ?: throw XboardException("Bad response")
}
