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

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * 购买页“按流量”（1.3.1）。名字、几档、价格、能不能买都是面板给的（data-packs、custom-packs、quote），
 * App 只显示，不自己算钱。金额都是分。
 */
data class DataPack(
    val id: Int,
    val groupId: Int?,
    val name: String,
    val nameEn: String?,
    val gb: Long,
    /** 另外送几 G，不含在 [gb] 里 */
    val bonusGb: Long,
    /** 标价和这位会员实付的价 */
    val price: Long,
    val afterDiscount: Long,
    /** 付款后走哪条路：new / add / switch / upgrade（换到更高线路，原套餐折抵） */
    val mode: String?,
    /** 现在不能买的原因（中、英文）；能买是 null */
    val blocked: Pair<String, String>?,
) {
    fun displayName(english: Boolean): String = shopName(name, nameEn, english)
}

/** 自己选多少 G 的那一栏。具体多少钱要问面板（quote 带 custom_gb），这里的单价只用来写“每 G 多少” */
data class CustomPack(
    /** 属于购买页“按流量”的第几栏 */
    val column: Int,
    val planId: Int,
    val groupId: Int?,
    val name: String,
    val nameEn: String?,
    val minGb: Int,
    val maxGb: Int,
    val stepGb: Int,
    /** 每 G 实付、每 G 标价（元，面板给的原文）；几档不一样时没有 */
    val unitPrice: BigDecimal?,
    val listPrice: BigDecimal?,
    /** 同一栏的固定档（编号 → G 数），从小到大 */
    val fixed: List<Pair<Int, Int>>,
    val mode: String?,
    val blocked: Pair<String, String>?,
) {
    fun displayName(english: Boolean): String = shopName(name, nameEn, english)
}

/** 面板给 App 的一句话，三种写法 */
data class Words(val zh: String, val hant: String, val en: String) {
    fun of(lang: FatbeeLang.Lang): String = when (lang) {
        FatbeeLang.Lang.ZH_CN -> zh
        FatbeeLang.Lang.ZH_TW -> hant
        FatbeeLang.Lang.EN -> en
    }.trim()
}

/** 名字：英文界面优先用 name_en；“中文 --- English”这种写法按语言取一半（和网页一样） */
internal fun shopName(name: String, nameEn: String?, english: Boolean): String {
    if (english && !nameEn.isNullOrBlank()) return nameEn.trim()
    val parts = name.split(" --- ", " || ").map { it.trim() }.filter { it.isNotEmpty() }
    if (parts.size == 2) return if (english) parts[1] else parts[0]
    return name.trim()
}

/** 后台填的双语文字按界面语言取；这种语言没填就用另一种 */
internal fun Pair<String, String>?.pick(english: Boolean): String =
    if (this == null) "" else (if (english) second.ifBlank { first } else first.ifBlank { second }).trim()

/** 只要当前语言的那句，没写就是空的（英文界面不冒出中文） */
internal fun Pair<String, String>?.only(english: Boolean): String =
    if (this == null) "" else (if (english) second else first).trim()

/** “按流量”的一栏。tier = null：站长没分进任何一栏的；recommended：整页最多一个，不在这栏就是 null */
data class PackGroup(val tier: BuyLayout.PackTier?, val packs: List<DataPack>, val custom: CustomPack?, val recommended: Int?) {
    fun holds(planId: Int): Boolean = custom?.planId == planId || packs.any { it.id == planId }
}

/** “按流量”页怎么摆，和网页 buy-packs.ts、buy-simple.ts 同一套规矩（不碰网络，方便单元测试） */
object PackLogic {

    /** 按站长设的几栏分，每栏从小到大（后台设成手动排时照后台顺序）；剩下的另成一栏；没有在卖的那栏不出现 */
    fun groups(packs: List<DataPack>, customs: List<CustomPack>, layout: BuyLayout?): List<PackGroup> {
        fun sorted(list: List<DataPack>) =
            if (layout?.manualOrder == true) list else list.sortedWith(compareBy<DataPack>({ it.gb }, { it.price }))
        val used = mutableSetOf<Int>()
        val out = mutableListOf<PackGroup>()
        layout?.packTiers.orEmpty().forEachIndexed { i, tier ->
            val mine = sorted(packs.filter { it.id in tier.planIds && it.id !in used })
            used += mine.map { it.id }
            if (mine.isNotEmpty()) out += PackGroup(tier, mine, customs.firstOrNull { it.column == i }, null)
        }
        sorted(packs.filter { it.id !in used }).takeIf { it.isNotEmpty() }?.let { out += PackGroup(null, it, null, null) }
        val best = recommended(out)
        return out.map { g -> g.copy(recommended = best?.takeIf { id -> g.packs.any { it.id == id } }) }
    }

    /** 整页只推荐一个：站长选的在卖就用它（几栏都选了只认第一个）；没选时用第一个有三种以上的栏的中间那个 */
    private fun recommended(groups: List<PackGroup>): Int? {
        groups.forEach { g -> g.tier?.popularPlanId?.let { id -> if (g.packs.any { it.id == id }) return id } }
        val list = groups.firstOrNull { it.packs.size >= 3 }?.packs ?: return null
        return list[(list.size - 1) / 2].id
    }

    /** 1000G 以上、整百的写成 T：1T、1.5T；别的写 G */
    fun sizeText(gb: Long, english: Boolean): String {
        val (n, unit) = if (gb >= 1000 && gb % 100 == 0L) plain(BigDecimal.valueOf(gb).movePointLeft(3)) to "T" else "$gb" to "G"
        return if (english) "$n ${unit}B" else "$n$unit"
    }

    /** 每 G 的价写成 ¥0.625、¥0.5：最多三位小数，末尾的 0 不写 */
    fun eachGb(price: BigDecimal): String = "¥" + plain(price.setScale(3, RoundingMode.HALF_UP))

    private fun plain(n: BigDecimal): String = n.stripTrailingZeros().toPlainString()

    enum class GbError { EMPTY, RANGE, STEP }

    /** 会员填的字 → G 数。不替他改：不是整数、超出上下限是 RANGE，不在档上是 STEP（near = 最近的一档） */
    data class GbInput(val gb: Int?, val error: GbError?, val near: Int = 0)

    fun readGb(raw: String, c: CustomPack): GbInput {
        val s = raw.trim()
        if (s.isEmpty()) return GbInput(null, GbError.EMPTY)
        val n = if (Regex("[1-9]\\d{0,8}").matches(s)) s.toInt() else -1
        if (n < c.minGb || n > c.maxGb) return GbInput(null, GbError.RANGE)
        if (n % c.stepGb != 0) {
            val near = ((n * 2L + c.stepGb) / (c.stepGb * 2L) * c.stepGb).toInt().coerceIn(c.minGb, c.maxGb)
            return GbInput(null, GbError.STEP, near)
        }
        return GbInput(n, null)
    }

    /** 加减按钮：从现在的数走一档，夹在上下限里；填着不对的数时先回到最近的一档 */
    fun stepGb(raw: String, up: Boolean, c: CustomPack): Int {
        val now = raw.trim().toLongOrNull()?.coerceIn(0, 1_000_000)?.toInt() ?: return c.minGb
        val at = if (up) now / c.stepGb + 1 else (now + c.stepGb - 1) / c.stepGb - 1
        return (at * c.stepGb).coerceIn(c.minGb, c.maxGb)
    }

    /** 一点开先填多少：上下限中间偏小的整百（200–500 是 300），没有整百就用最少的 */
    fun startGb(c: CustomPack): Int {
        val n = (c.minGb + (c.maxGb - c.minGb) / 3 + 99) / 100 * 100
        return if (n in c.minGb..c.maxGb && n % c.stepGb == 0) n else c.minGb
    }

    /** 能不能填折扣码照哪个套餐看：自选的照靠近的固定档（不超过所填数的最大一档，没有就最小一档），和面板一样 */
    fun codePlan(c: CustomPack, gb: Int): Int? = (c.fixed.lastOrNull { it.second <= gb } ?: c.fixed.firstOrNull())?.first

    /** 套餐（或流量包）属于购买页哪一档：先看站长点名的套餐，再看权限组；哪档都不是返回 null */
    fun tierOf(planId: Int, groupId: Int?, layout: BuyLayout?): BuyLayout.Tier? {
        val tiers = layout?.tiers.orEmpty()
        return tiers.firstOrNull { planId in it.planIds } ?: groupId?.let { g -> tiers.firstOrNull { g in it.groups } }
    }

    /** 档位名放进句子里用：去掉末尾的“线路”“会员”，免得写成“至尊线路线路” */
    fun tierWord(name: String, english: Boolean): String {
        val s = name.trim()
        val cut = if (english) s.replace(Regex("\\s*\\b(member(ship|s)?|lines?)$", RegexOption.IGNORE_CASE), "")
        else s.replace(Regex("\\s*(会员|會員|线路|線路)$"), "")
        return cut.trim().ifEmpty { s }
    }

    /** 加赠是不是正好整数百分比（30G 送 3G = 10）；不是返回 null，页面改写送几 G */
    fun bonusPercent(gb: Long, bonus: Long): Long? = if (gb > 0 && bonus > 0 && bonus * 100 % gb == 0L) bonus * 100 / gb else null

    /** 句子里的 {n}、{max} 换成实际的；别的占位符原样留着 */
    fun fill(text: String, vararg vars: Pair<String, Any>): String =
        vars.fold(text) { s, (k, v) -> s.replace("{$k}", v.toString()) }
}

/**
 * 付款方式按金额的规矩，和面板 app/Support/PaymentRules.php、网页 pay-rules.ts 同一个算法
 * （共用例子在 app/src/test/resources/payment-rules.json）。金额都是加手续费之前的应付（分）。
 * 这里只决定怎么显示、用哪个；收多少、能不能用以面板为准。
 */
object PayRules {
    /** 应付满了 max_amount，这个付款方式不能用（正好等于也不行） */
    fun refused(m: PayMethod, cents: Long): Boolean = (m.maxAmount ?: 0) > 0 && cents >= m.maxAmount!!

    private fun regularFee(m: PayMethod, cents: Long): Long =
        if (cents <= 0 || (m.feePercent == 0.0 && m.feeFixed == 0L)) 0 else Math.round(cents * (m.feePercent / 100.0) + m.feeFixed)

    /** 这笔满额，不收手续费 */
    fun feeWaived(m: PayMethod, cents: Long): Boolean = (m.feeFreeFrom ?: 0) > 0 && cents >= m.feeFreeFrom!!

    fun fee(m: PayMethod, cents: Long): Long = if (feeWaived(m, cents)) 0 else regularFee(m, cents)

    /** 真正用哪个：会员选的能用就用它；这个金额不能用就换成第一个能用的（金额变回来又是他选的那个） */
    fun usable(options: List<PayOption>, picked: PayOption?, cents: Long): PayOption? {
        val ok = options.filter { it !is PayOption.Classic || !refused(it.method, cents) }
        return ok.firstOrNull { it == picked } ?: ok.firstOrNull()
    }

    /** 上限写成元：50100 → 501，50050 → 500.5 */
    fun yuan(cents: Long): String = BigDecimal.valueOf(cents, 2).stripTrailingZeros().toPlainString()

    /** 这个金额一个能用的付款方式都没有：返回（上限最宽的那几个的名字，上限几元）；有能用的返回 null */
    fun over(options: List<PayOption>, cents: Long, english: Boolean): Pair<String, String>? {
        val methods = options.mapNotNull { (it as? PayOption.Classic)?.method }
        if (methods.isEmpty() || cents <= 0 || methods.any { !refused(it, cents) }) return null
        val max = methods.maxOf { it.maxAmount!! }
        return methods.filter { it.maxAmount == max }.joinToString(if (english) ", " else "、") { it.name } to yuan(max)
    }
}
