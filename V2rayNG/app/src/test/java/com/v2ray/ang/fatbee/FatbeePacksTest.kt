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

import com.google.gson.Gson
import com.google.gson.JsonParser
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 不过期流量包、付款方式的单笔上限和满额免手续费（1.4.0） */
class FatbeePacksTest {

    private fun pack(id: Int, gb: Long, price: Long = gb * 10, blocked: Boolean = false) =
        DataPack(id, 1, "P$id", null, gb, price, 0, price, 0, null, if (blocked) "不能买" to "No" else null)

    private fun tier(ids: List<Int>, popular: Int? = null) =
        BuyLayout.PackTier("组" to "Group", ids, popular, false, emptyList(), emptyList(), emptyMap())

    private fun layout(vararg tiers: BuyLayout.PackTier, manual: Boolean = false) =
        BuyLayout(emptyList(), null, null, emptyMap(), packTiers = tiers.toList(), manualOrder = manual)

    // ---------- 列表和分组 ----------

    @Test
    fun parsesPanelList() {
        val list = FatbeeShop.parseDataPacks("""{"status":"success","data":[
            {"id":21,"group_id":2,"name":"流量包 300G","name_en":"Pack 300","gb":300,"device_limit":null,"price":29800,"discount":5960,
             "after_discount":23840,"per_10gb":795,"promo_code":"FATBEE20","percent_off":20,"mode":"upgrade","blocked":null},
            {"id":22,"group_id":null,"name":"B","name_en":null,"gb":500,"price":100,"discount":0,"after_discount":100,"per_10gb":2,
             "percent_off":null,"mode":null,"blocked":{"zh":"有排队的套餐","en":"Plan queued"}},
            {"id":23,"name":"没有价格","gb":500},{"name":"没有编号","gb":1,"price":1},"乱写的"]}""")
        assertEquals(listOf(21, 22), list.map { it.id })
        assertEquals(23840L, list[0].afterDiscount)
        assertEquals("Pack 300", list[0].displayName(true))
        assertNull(list[0].blocked)
        assertEquals("Plan queued", list[1].blocked.pick(true))
        assertEquals(emptyList<DataPack>(), FatbeeShop.parseDataPacks("""{"data":null}"""))
    }

    @Test
    fun groupsFollowPanelAndSortBySize() {
        val packs = listOf(pack(3, 900), pack(1, 300), pack(2, 500), pack(9, 50))
        val g = PackLogic.groups(packs, layout(tier(listOf(1, 2, 3, 77))))
        assertEquals(listOf(listOf(1, 2, 3), listOf(9)), g.map { x -> x.packs.map { it.id } })
        assertNull(g[1].tier)
        // 没选推荐：第一个有三种以上的组的中间那个，整页只有一个
        assertEquals(listOf(2, null), g.map { it.recommended })
        // 后台选了推荐就用它，几组都选只认第一组的
        val chosen = PackLogic.groups(packs, layout(tier(listOf(1, 2), 1), tier(listOf(3, 9), 3)))
        assertEquals(listOf(1, null), chosen.map { it.recommended })
        // 手动排：照面板给的先后
        assertEquals(listOf(3, 1, 2), PackLogic.groups(packs, layout(tier(listOf(1, 2, 3)), manual = true))[0].packs.map { it.id })
        // 没有设置（旧面板）：一组，不标推荐也不崩
        assertEquals(1, PackLogic.groups(packs.take(2), null).size)
        assertEquals(emptyList<PackGroup>(), PackLogic.groups(emptyList(), null))
    }

    @Test
    fun defaultPackSkipsBlockedOnes() {
        val t = layout(tier(listOf(1, 2), 2))
        assertEquals(2, PackLogic.defaultPack(PackLogic.groups(listOf(pack(1, 300), pack(2, 500)), t)))
        assertEquals(1, PackLogic.defaultPack(PackLogic.groups(listOf(pack(1, 300), pack(2, 500, blocked = true)), t)))
        assertEquals(2, PackLogic.defaultPack(PackLogic.groups(listOf(pack(1, 300, blocked = true), pack(2, 500, blocked = true)), t)))
        assertNull(PackLogic.defaultPack(emptyList()))
    }

    @Test
    fun layoutReadsPackSettings() {
        val l = FatbeeShop.parseLayout("""{"data":{"plan_order":"manual","tiers":[{"name":{"zh":"至尊线路","en":"Premium"},"groups":[2],"plan_ids":[7]}],
            "pack_tiers":[{"name":{"zh":"至尊","en":""},"points":{"zh":["快"," "],"en":[]},"style":"dark","plan_ids":[21,22],"popular_plan_id":22,
              "diff":{"zh":"区别","en":""}}],
            "pack_card":{"pack":{"custom":true,"text":"流量卡"},"badge":{"custom":true,"text":""},"hint":{"custom":false,"text":""}},
            "pay_tips":{"high":{"custom":true,"text":"用{ok}"}},"mode_notes":{"pack":{"zh":"小字","en":""}},"auto_promo":{"enabled":true,"code":"Fatbee20"}}}""")
        val t = l.packTiers.single()
        assertEquals("至尊", t.name.pick(true), "没写英文就用中文")
        assertEquals(listOf("快"), t.points(true))
        assertEquals("区别", t.texts["diff"].pick(false))
        assertNull(t.texts["foot"])
        assertTrue(l.manualOrder && t.dark)
        assertEquals("流量卡", PackLogic.cardText(l.packCard["pack"], "按流量", false))
        assertEquals("Data pack", PackLogic.cardText(l.packCard["pack"], "Data pack", true), "后台只有中文，英文界面用自带的")
        assertEquals("", PackLogic.cardText(l.packCard["badge"], "新款", false), "清空 = 不显示")
        assertEquals("用不过期", PackLogic.cardText(l.packCard["hint"], "用不过期", false))
        assertEquals("小字", l.packNote.pick(false))
        assertEquals("Fatbee20", PackLogic.codeAsWritten("FATBEE20", l))
        // 点名的套餐优先于权限组
        assertEquals("至尊线路", PackLogic.tierOf(7, 1, l)?.nameZh)
        assertEquals("至尊线路", PackLogic.tierOf(0, 2, l)?.nameZh)
        assertNull(PackLogic.tierOf(0, 1, l))
        // 旧面板没有这些：全是空的
        val old = FatbeeShop.parseLayout("""{"data":{"tiers":[]}}""")
        assertTrue(old.packTiers.isEmpty() && old.packCard.isEmpty() && !old.manualOrder)
    }

    @Test
    fun wording() {
        assertEquals("8", PackLogic.zhe(20))
        assertEquals("8.5", PackLogic.zhe(15))
        assertNull(PackLogic.zhe(0))
        assertNull(PackLogic.zhe(100))
        assertNull(PackLogic.zhe(null))
        assertEquals("至尊", PackLogic.tierWord("至尊线路", false))
        assertEquals("线路", PackLogic.tierWord("线路", false))
        assertEquals("Premium", PackLogic.tierWord("Premium line", true))
    }

    // ---------- 报价和下单 ----------

    @Test
    fun packQuoteAndOrder() {
        val q = FatbeeShop.parseQuote("""{"data":{"plan_id":21,"period":"reset_traffic","currency":"CNY","price":29800,"discount":5960,
            "discount_source":"promo","change_kind":"upgrade","upgrade_credit":820,"payable":23020,"promo":{"code":"FATBEE20","applied":true},
            "auto_promo":true,"pack_mode":"upgrade"}}""")
        assertEquals("upgrade", q.packMode)
        assertEquals("", FatbeeShop.orderPromo(q), "自动带的码下单时不带，和网页一样")
        assertEquals("FATBEE20", FatbeeShop.orderPromo(q.copy(autoPromo = false)))
        assertEquals("", FatbeeShop.orderPromo(q.copy(autoPromo = false, promoApplied = false)))
        val body = FatbeeShop.quoteBody(21, "reset_traffic", "CNY", "", null, 1)
        assertFalse(body.has("pack"), "流量包不带 pack 参数（那是旧的补充包）")
        // 包月的报价没有这两项
        val plan = FatbeeShop.parseQuote("""{"data":{"plan_id":1,"payable":100}}""")
        assertNull(plan.packMode)
        assertFalse(plan.autoPromo)
    }

    @Test
    fun onlyPacksOnSaleStillOpensTheShop() {
        val s = FatbeeShop.parseSummary("""{"data":{"checkout_currencies":["CNY"],"prices":{}}}""")
        val m = listOf(PayMethod(1, "支付宝", "EPay", 0, 0.0))
        assertEquals(emptyList<String>(), ShopLogic.currencies(s, m))
        assertEquals(listOf("CNY"), ShopLogic.currencies(s, m, hasPacks = true))
        assertEquals(emptyList<String>(), ShopLogic.currencies(s, emptyList(), hasPacks = true))
    }

    // ---------- 会员手里的流量 ----------

    private val gib = 1L shl 30

    @Test
    fun subscribeShowsPackTraffic() {
        val info = XboardApi.parseSubscribe("""{"data":{"subscribe_url":"x","plan_id":21,"u":0,"d":${10 * gib},"transfer_enable":${100 * gib},"expired_at":null,
            "plan":{"name":"流量包","group_id":2},"addons":[{"id":1,"left_bytes":${70 * gib},"data_pack":true},{"id":2,"left_bytes":${20 * gib},"data_pack":false}],
            "packs":{"addon":{"price_cents":300,"unit_gb":20,"max_units":5,"expiry":"never","expires_at":null},"trial":false}}}""")
        assertEquals(70 * gib, info.packRemaining)
        assertTrue(info.packHolder)
        assertNull(info.expiredAt)
        assertEquals(2, info.groupId)
        assertEquals("never", info.addon?.expiry)
        // 有到期日的包月会员手里也可以有流量包
        assertFalse(info.copy(expiredAt = 2_000_000_000).packHolder)
        // 不会显示得比总剩余还多
        assertEquals(5 * gib, info.copy(download = 95 * gib).packRemaining)
    }

    @Test
    fun oldPanelAndOldCacheStillWork() {
        val old = XboardApi.parseSubscribe("""{"data":{"subscribe_url":"x","plan_id":1,"u":0,"d":0,"transfer_enable":10}}""")
        assertEquals(0L, old.packRemaining)
        // 1.3.0 存在手机里的信息没有 addons、expiry：读出来不能崩
        val saved = Gson().fromJson("""{"subscribeUrl":"x","email":"e","upload":0,"download":0,"total":10,"planId":1,
            "addon":{"priceCents":300,"unitGb":20,"maxUnits":1,"allowCoupon":true,"allowBalance":true,"foreignCents":{}}}""", SubscribeInfo::class.java)
        assertEquals(0L, saved.packRemaining)
        assertFalse(saved.packHolder)
        assertNull(saved.addon?.expiry)
        val again = Gson().fromJson(Gson().toJson(old.copy(total = 10, addons = listOf(AddonRecord(4, true)))), SubscribeInfo::class.java)
        assertEquals(4L, again.packRemaining)
    }

    // ---------- 付款方式 ----------

    /** 和面板、网页共用的例子（fatbee-board tests/Fixtures/payment-rules.json 原样复制） */
    @Test
    fun sharedPaymentCases() {
        val text = javaClass.classLoader!!.getResourceAsStream("payment-rules.json")!!.reader().readText()
        val root = JsonParser.parseString(text).asJsonObject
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

    private val ali = PayMethod(1, "支付宝", "EPay", 0, 0.0, maxAmount = 50100)
    private val wx = PayMethod(2, "微信", "EPay", 0, 2.0, maxAmount = 50100)
    private val big = PayMethod(3, "微信（大额支付）", "EPay", 0, 2.0, maxAmount = 100100, feeFreeFrom = 50000)
    private val options = listOf(ali, wx, big).map { PayOption.Classic(it) }

    @Test
    fun picksAMethodThatWorksForTheAmount() {
        assertEquals(options[0], PayRules.usable(options, null, 1388))
        assertEquals(options[1], PayRules.usable(options, options[1], 50099))
        // 正好 501 元：支付宝、微信都不行，自动换大额；金额变回来又是会员原来选的
        assertEquals(options[2], PayRules.usable(options, options[1], 50100))
        assertEquals(options[1], PayRules.usable(options, options[1], 1388))
        assertNull(PayRules.usable(options, options[0], 100100))
        assertNull(PayRules.usable(emptyList(), null, 0))
    }

    @Test
    fun tipSaysWhichMethodToUse() {
        val all = listOf(ali, wx, big)
        val high = PayRules.tip(all, 60000, false)!!
        assertEquals(PayRules.TipKind.HIGH_FREE, high.kind)
        assertEquals("微信（大额支付）", high.ok)
        assertEquals("支付宝、微信", high.off)
        assertEquals("501", high.max)
        val over = PayRules.tip(all, 100100, false)!!
        assertEquals(PayRules.TipKind.OVER, over.kind)
        assertEquals("1001", over.max)
        val low = PayRules.tip(all, 1388, false)!!
        assertEquals(PayRules.TipKind.LOW, low.kind)
        assertEquals("2%", low.fee)
        assertNull(PayRules.tip(listOf(ali), 1388, false))
        assertNull(PayRules.tip(all, 0, false))
        assertEquals("用微信（大额支付），{n}", PayRules.fill("用{ok}，{n}", high))
        assertEquals("500.5", PayRules.yuan(50050))
    }

    @Test
    fun brandAndOldPanels() {
        fun one(extra: String) = FatbeeShop.parseMethods("""{"data":[{"id":1,"name":"微信","payment":"EPay"$extra}]}""").single()
        assertEquals("wechat", PayRules.brand(one("")))
        assertNull(PayRules.brand(one(""","brand":null""")), "面板说不是这两种，就不按名字猜")
        assertEquals("alipay", PayRules.brand(one(""","brand":"alipay"""")))
        val old = one("")
        assertFalse(PayRules.refused(old, 99_999_999))
        assertEquals(0L, old.fee(1000))
        assertNotNull(PayRules.usable(listOf(PayOption.Classic(old)), null, 99_999_999))
    }
}
