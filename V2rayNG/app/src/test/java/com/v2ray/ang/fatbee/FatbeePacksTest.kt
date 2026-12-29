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
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigDecimal

/** 1.3.1 “按流量”：用线上面板的样本（pack-shop.json）核对价格、分栏、自选档位、下单内容、单笔上限，和取不到数据时照旧 */
class FatbeePacksTest {

    private fun resource(name: String) =
        JsonParser.parseString(javaClass.classLoader!!.getResourceAsStream(name)!!.reader().readText()).asJsonObject

    private val shop = resource("pack-shop.json")
    private fun data(e: JsonElement) = JsonObject().apply { add("data", e) }.toString()
    private fun answer(key: String) = data(shop.get(key))

    private val packs = FatbeeShop.parseDataPacks(answer("data_packs"))
    private val customs = FatbeeShop.parseCustomPacks(answer("custom_packs"))
    private val layout = FatbeeShop.parseLayout(answer("buy_page"))
    private val summary = FatbeeShop.parseSummary(answer("summary"))
    private val plans = FatbeeShop.parsePlans(answer("plans"))
    private val options = ShopLogic.options(summary, "CNY", FatbeeShop.parseMethods(answer("methods")))
    private fun quote(key: String) = FatbeeShop.parseQuote(data(shop.getAsJsonObject("quotes").get(key)))
    private val custom = customs.single()

    // ---------- 价格一分不差 ----------

    @Test
    fun packPricesMatchThePanel() {
        assertEquals(
            listOf("500G ¥312.50 ¥250.00", "1T ¥625.00 ¥500.00", "1.5T ¥937.50 ¥750.00", "500G ¥500.00 ¥500.00", "1T ¥1000.00 ¥1000.00", "1.5T ¥1500.00 ¥1500.00"),
            packs.map { "${PackLogic.sizeText(it.gb, false)} ${Money.format(it.price, "CNY")} ${Money.format(it.afterDiscount, "CNY")}" },
        )
        // 选的时候看到的价 = 报价里要付的价
        packs.forEach { p ->
            val q = quote("p${p.id}")
            assertEquals(p.price, q.price, "${p.id}")
            assertEquals(p.afterDiscount, q.afterDiscount, "${p.id}")
            assertEquals(p.afterDiscount, q.payable, "${p.id}")
        }
        assertEquals("sale", quote("p38").discountSource)
    }

    @Test
    fun monthlyPricesListPricesAndBonus() {
        val columns = ShopLogic.columns(plans, summary, "CNY", layout)
        val shown = columns.flatMap { it.plans }.associateBy { it.id }
        assertEquals(setOf(35, 11, 36, 3, 37, 17), shown.keys, "流量包没有月价，不出现在包月里")
        shown.values.forEach { p ->
            val q = quote("m${p.id}-monthly")
            assertEquals(q.payable, summary.price(p.id, "CNY", "monthly"))
            assertEquals(q.price, summary.wasPrice(p.id, "CNY", "monthly"))
            assertEquals(q.bonusGb, p.bonusGb)
            assertEquals(10L, PackLogic.bonusPercent(p.transferGb!!, p.bonusGb), "送 10%")
        }
        assertEquals("¥19.00 ¥30.00", Money.format(summary.price(35, "CNY", "monthly")!!, "CNY") + " " + Money.format(summary.wasPrice(35, "CNY", "monthly")!!, "CNY"))
    }

    @Test
    fun bonusPercentOnlyWhenExact() {
        assertEquals(10L, PackLogic.bonusPercent(30, 3))
        assertNull(PackLogic.bonusPercent(30, 4))
        assertNull(PackLogic.bonusPercent(30, 0))
        assertNull(PackLogic.bonusPercent(0, 3))
    }

    @Test
    fun customPricesComeFromThePanel() {
        mapOf(200 to (12500L to 10000L), 210 to (13125L to 10500L), 350 to (21875L to 17500L), 470 to (29375L to 23500L), 500 to (31250L to 25000L)).forEach { (gb, price) ->
            val q = quote("c40-$gb")
            assertEquals(gb, q.customGb)
            assertEquals(price.first, q.price)
            assertEquals(price.second, q.payable)
        }
        assertEquals("¥0.5", PackLogic.eachGb(custom.unitPrice!!))
        assertEquals("¥0.625", PackLogic.eachGb(custom.listPrice!!))
        assertEquals("¥1", PackLogic.eachGb(BigDecimal("1.000")))
    }

    // ---------- 分栏 ----------

    @Test
    fun columnsFollowTheAdminLayout() {
        val groups = PackLogic.groups(packs, customs, layout)
        assertEquals(listOf(listOf(38, 29, 30), listOf(39, 32, 33)), groups.map { g -> g.packs.map { it.id } })
        assertEquals(listOf("专线", "独享专线"), groups.map { it.tier!!.label(false) })
        assertEquals(listOf("Premium line", "Dedicated line"), groups.map { it.tier!!.label(true) })
        assertEquals(listOf(30, null), groups.map { it.recommended }, "整页只推荐一个")
        assertEquals(listOf(40, null), groups.map { it.custom?.planId })
        assertEquals(listOf(false, true), groups.map { it.tier!!.customMade }, "独享要先联系客服")
        assertTrue(groups[0].holds(40) && groups[0].holds(30) && !groups[1].holds(40))
        assertEquals("热销产品", layout.packCard["pick"])
        assertNull(layout.packCard["pack"], "没改过的用自带的")
        assertTrue(layout.packsInEnglish)
        assertFalse(layout.customMadeBlocked)
    }

    @Test
    fun wordsSayFiveYearsNeverForever() {
        assertTrue(layout.packSays!!.first.contains("至少五年不过期") && layout.packSays!!.first.contains("用完再买"))
        assertEquals("", layout.packSays.only(true), "英文没写就用 App 自带的，不冒中文")
        assertEquals("至少五年不过期", layout.texts["buy.list.never"]!!.of(FatbeeLang.Lang.ZH_CN))
        assertEquals("至少五年不過期", layout.texts["buy.list.never"]!!.of(FatbeeLang.Lang.ZH_TW))
        assertEquals("At least 5 years", layout.texts["buy.list.never"]!!.of(FatbeeLang.Lang.EN))
        assertEquals("每月 33G（30G + 送 3G）", PackLogic.fill(layout.texts["buy.list.monthlyBonus"]!!.zh, "total" to 33, "n" to 30, "x" to 3))
    }

    @Test
    fun withoutLayoutAllPacksAreInOneColumn() {
        val g = PackLogic.groups(packs, customs, null).single()
        assertNull(g.tier)
        assertEquals(listOf(38, 39, 29, 32, 30, 33), g.packs.map { it.id }, "从小到大，同样大的便宜在前")
        assertNull(g.custom)
        assertTrue(PackLogic.groups(emptyList(), customs, layout).isEmpty())
    }

    // ---------- 自己选多少 G ----------

    @Test
    fun customRangeAndSteps() {
        fun err(s: String) = PackLogic.readGb(s, custom).error
        assertEquals(listOf(200, 500, 10), listOf(custom.minGb, custom.maxGb, custom.stepGb))
        assertEquals(PackLogic.GbInput(200, null), PackLogic.readGb("200", custom))
        assertEquals(500, PackLogic.readGb(" 500 ", custom).gb)
        assertEquals(PackLogic.GbError.EMPTY, err(" "))
        listOf("190", "199", "501", "510", "0", "-300", "0300", "3e2", "300.5", "99999999999999").forEach { assertEquals(PackLogic.GbError.RANGE, err(it), it) }
        assertEquals(PackLogic.GbInput(null, PackLogic.GbError.STEP, 300), PackLogic.readGb("304", custom))
        assertEquals(310, PackLogic.readGb("305", custom).near)
        assertEquals(300, PackLogic.startGb(custom))
        assertEquals(310, PackLogic.stepGb("304", true, custom))
        assertEquals(300, PackLogic.stepGb("304", false, custom))
        assertEquals(500, PackLogic.stepGb("500", true, custom))
        assertEquals(200, PackLogic.stepGb("200", false, custom))
        assertEquals(200, PackLogic.stepGb("", true, custom))
        assertEquals(200, PackLogic.stepGb("5", true, custom))
    }

    @Test
    fun codesAreHiddenForSpecials() {
        assertEquals(setOf(29, 30, 38), summary.noCodes)
        assertEquals(38, PackLogic.codePlan(custom, 200), "自选的照靠近的固定档看")
        assertEquals(38, PackLogic.codePlan(custom, 500))
        assertEquals(29, PackLogic.codePlan(custom, 1200))
    }

    // ---------- 算价、下单内容 ----------

    @Test
    fun customOrderKeepsTheColumnsOwnPlan() {
        val q = quote("c40-500")
        assertEquals(38, q.planId, "正好 500G 时报价里是固定档的编号")
        val body = FatbeeShop.orderBody(q, "token", null, 1, planId = 40, customGb = 500)
        assertEquals(40, body.get("plan_id").asInt, "下单还是要传自选那一栏自己的编号")
        assertEquals(500, body.get("custom_gb").asInt)
        assertEquals(25000L, body.get("expect_payable").asLong)
        assertEquals(0L, body.get("expect_bonus").asLong)
        assertEquals("reset_traffic", body.get("period").asString)
        assertEquals("", body.get("promo_code").asString)
        assertFalse(body.get("use_balance").asBoolean)
        assertTrue(body.get("show_list").asBoolean)
    }

    @Test
    fun fixedPackAndPlanBodies() {
        val p = FatbeeShop.orderBody(quote("p30"), "t", null, 1, planId = 30, customGb = null)
        assertEquals(30, p.get("plan_id").asInt)
        assertFalse(p.has("custom_gb") || p.has("pack"))
        assertEquals(3L, FatbeeShop.orderBody(quote("m35-monthly"), "t", null, 1, 35, null).get("expect_bonus").asLong)
        // 旧面板的报价没有 bonus_gb：不带这一项
        val old = quote("m35-monthly").copy(bonusGb = null)
        assertFalse(FatbeeShop.orderBody(old, "t", null, 1, 35, null).has("expect_bonus"))
    }

    @Test
    fun panelsOwnCodeIsNotSentBack() {
        val q = quote("p39").copy(promoCode = "FATBEE20", promoApplied = true)
        assertEquals("FATBEE20", FatbeeShop.orderPromo(q))
        assertEquals("", FatbeeShop.orderPromo(q.copy(autoPromo = true)))
        assertEquals("", FatbeeShop.orderPromo(q.copy(promoApplied = false)))
    }

    // ---------- 单笔上限 ----------

    /** 和面板、网页共用的例子（fatbee-board tests/Fixtures/payment-rules.json 原样复制） */
    @Test
    fun sharedPaymentCases() {
        val root = resource("payment-rules.json")
        val methods = root.getAsJsonObject("methods").entrySet().associate { (k, v) ->
            val o = v.asJsonObject.deepCopy().apply { addProperty("id", 1); addProperty("name", k); addProperty("payment", "EPay") }
            k to FatbeeShop.parseMethods("""{"data":[$o]}""").single()
        }
        val cases = root.getAsJsonArray("cases").map { it.asJsonObject }
        assertTrue(cases.size >= 12)
        cases.forEach { c ->
            val m = methods.getValue(c.get("method").asString)
            val base = c.get("base").asLong
            assertEquals(c.get("refused").asBoolean, PayRules.refused(m, base), "$c")
            assertEquals(c.get("fee").asLong, PayRules.fee(m, base), "$c")
        }
    }

    @Test
    fun over501IsToldBeforeOrdering() {
        // 1T 500 元能付；正好 501 元和 1.5T 750 元不行
        assertNull(PayRules.over(options, 50000, false))
        assertNull(PayRules.over(options, 50099, false))
        assertEquals("支付宝、微信" to "501", PayRules.over(options, 50100, false))
        assertEquals("支付宝, 微信" to "501", PayRules.over(options, 75000, true))
        assertNull(PayRules.usable(options, options[0], 75000), "都不能用就不能付款")
        assertEquals(options[1], PayRules.usable(options, options[1], 50000))
        assertNull(PayRules.over(options, 0, false))
        assertNull(PayRules.over(emptyList(), 75000, false))
        assertEquals("500.5", PayRules.yuan(50050))
        assertEquals("支付宝、微信单笔只支持 501 元以下，请先预充值再用余额付款。",
            PackLogic.fill(layout.texts["buyCn.tipOver"]!!.zh, "off" to "支付宝、微信", "max" to "501"))
    }

    @Test
    fun switchesToAMethodThatStillWorks() {
        val small = PayOption.Classic(PayMethod(1, "支付宝", "EPay", 0, 0.0, maxAmount = 50100))
        val big = PayOption.Classic(PayMethod(3, "微信大额", "EPay", 0, 2.0, maxAmount = 100100, feeFreeFrom = 50000))
        assertEquals(big, PayRules.usable(listOf(small, big), small, 75000))
        assertEquals(small, PayRules.usable(listOf(small, big), small, 1900))
        assertNull(PayRules.over(listOf(small, big), 75000, false))
        assertEquals("微信大额" to "1001", PayRules.over(listOf(small, big), 100100, false))
    }

    // ---------- 旧面板、取不到数据：和 1.3.0 一样 ----------

    @Test
    fun oldPanelStillWorks() {
        val s = FatbeeShop.parseSummary("""{"data":{"checkout_currencies":["CNY"],"balances":{},"prices":{"1":{"CNY":{"monthly":1388}}},"list_prices":[],"specials":[]}}""")
        assertEquals(1388L, s.price(1, "CNY", "monthly"))
        assertNull(s.wasPrice(1, "CNY", "monthly"))
        assertTrue(s.noCodes.isEmpty())
        val l = FatbeeShop.parseLayout("""{"data":{"tiers":[{"name":{"zh":"标准","en":"Standard"},"groups":[1]}],"popular_plan_id":1}}""")
        assertTrue(l.packTiers.isEmpty() && l.texts.isEmpty() && l.packCard.isEmpty())
        assertNull(l.overTip)
        val m = FatbeeShop.parseMethods("""{"data":[{"id":1,"name":"支付宝","payment":"EPay","handling_fee_fixed":0,"handling_fee_percent":"0"}]}""")
        assertFalse(PayRules.refused(m.single(), 10_000_000))
        assertEquals(listOf("CNY"), ShopLogic.currencies(s, m))
        val p = FatbeeShop.parsePlans("""{"data":[{"id":1,"group_id":1,"name":"标准","transfer_enable":100}]}""").single()
        assertEquals(0L, p.bonusGb)
        assertTrue(PackLogic.groups(emptyList(), emptyList(), l).isEmpty(), "没有流量包就没有“按流量”")
    }

    @Test
    fun brokenPackAnswersMeanNoPacks() {
        assertTrue(FatbeeShop.parseDataPacks("""{"data":[]}""").isEmpty())
        assertTrue(FatbeeShop.parseDataPacks("""{"data":[null,1,{"id":1},{"id":2,"gb":0,"price":5},{"id":3,"gb":10,"price":0}]}""").isEmpty())
        assertTrue(FatbeeShop.parseCustomPacks("""{"data":[null,{"column":0,"plan_id":40},{"column":0,"plan_id":40,"min_gb":500,"max_gb":200}]}""").isEmpty())
        // 没登录（单元测试里没有凭证、也不联网）：不抛错，当作没有在卖
        assertTrue(FatbeeShop.dataPacks().isEmpty())
        assertTrue(FatbeeShop.customPacks().isEmpty())
    }

    @Test
    fun onlyPacksOnSaleStillOpensThePage() {
        val none = summary.copy(prices = emptyMap())
        val methods = options.map { (it as PayOption.Classic).method }
        assertEquals(emptyList<String>(), ShopLogic.currencies(none, methods))
        assertEquals(listOf("CNY"), ShopLogic.currencies(none, methods, hasPacks = true))
    }

    // ---------- 换到更高线路 ----------

    @Test
    fun blockedReasonAndMode() {
        val p = FatbeeShop.parseDataPacks("""{"data":[{"id":1,"gb":500,"price":100,"mode":"upgrade","blocked":{"zh":"暂停","en":"Paused"}}]}""").single()
        assertEquals("upgrade", p.mode)
        assertEquals("暂停" to "Paused", p.blocked)
        assertEquals(100L, p.afterDiscount, "没给折后价就按标价")
        assertNull(packs.first().blocked)
        assertNotNull(quote("p38").packMode)
    }

    @Test
    fun tierNamesInSentences() {
        assertEquals("专线包月", PackLogic.tierOf(3, 1, layout)!!.nameZh)
        assertEquals("专线独享", PackLogic.tierOf(26, 1, layout)!!.nameZh, "站长点名的套餐优先")
        assertNull(PackLogic.tierOf(99, 77, layout))
        assertEquals("至尊", PackLogic.tierWord("至尊线路", false))
        assertEquals("Premium", PackLogic.tierWord("Premium lines", true))
        assertEquals("会员", PackLogic.tierWord("会员", false))
    }
}
