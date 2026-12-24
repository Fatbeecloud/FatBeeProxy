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
 * 不过期流量包（购买页“按流量”，网页 2026-12-20 上线，App 1.4.0 跟上）。
 * 价格、折扣、每 10GB 多少钱、能不能买都是面板算好的（/fatbee/wallet/data-packs），App 只显示，不自己算。金额都是分。
 */
data class DataPack(
    val id: Int,
    val groupId: Int?,
    val name: String,
    val nameEn: String?,
    val gb: Long,
    val price: Long,
    val discount: Long,
    val afterDiscount: Long,
    val per10gb: Long,
    /** 整单正好减了百分之几（写“8 折”用）；说不清时是 null */
    val percentOff: Int?,
    /** 现在不能买的原因（中、英文）；能买是 null */
    val blocked: Pair<String, String>?,
) {
    fun displayName(english: Boolean): String = shopName(name, nameEn, english)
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

/** 按流量页的一组。tier = null：站长没分进任何一组的；recommended：整页最多一个，不在这组就是 null */
data class PackGroup(val tier: BuyLayout.PackTier?, val packs: List<DataPack>, val recommended: Int?)

/** “按流量”页怎么摆，和网页 fatbee-ui/src/utils/buy-packs.ts 同一套规矩（不碰网络，方便单元测试） */
object PackLogic {

    /** 整页只推荐一个：站长选的在卖就用它（几组都选了只认第一个）；没选时用第一个有三种以上的组的中间那个 */
    private fun recommended(groups: List<Pair<BuyLayout.PackTier?, List<DataPack>>>): Int? {
        groups.forEach { (tier, packs) ->
            tier?.popularPlanId?.let { id -> if (packs.any { it.id == id }) return id }
        }
        val list = groups.firstOrNull { it.second.size >= 3 }?.second ?: return null
        return list[(list.size - 1) / 2].id
    }

    /** 按站长设的几组分，每组从小到大（后台设成手动排时照后台顺序）；剩下的另成一组。没有在卖的那组不出现 */
    fun groups(packs: List<DataPack>, layout: BuyLayout?): List<PackGroup> {
        fun sorted(list: List<DataPack>) =
            if (layout?.manualOrder == true) list else list.sortedWith(compareBy<DataPack>({ it.gb }, { it.price }))
        val used = mutableSetOf<Int>()
        val out = mutableListOf<Pair<BuyLayout.PackTier?, List<DataPack>>>()
        layout?.packTiers.orEmpty().forEach { tier ->
            val mine = sorted(packs.filter { it.id in tier.planIds && it.id !in used })
            used += mine.map { it.id }
            if (mine.isNotEmpty()) out += tier to mine
        }
        sorted(packs.filter { it.id !in used }).takeIf { it.isNotEmpty() }?.let { out += null to it }
        val best = recommended(out)
        return out.map { (tier, list) -> PackGroup(tier, list, best?.takeIf { id -> list.any { it.id == id } }) }
    }

    /** 一进“按流量”默认选哪个：推荐的；买不了就用第一个能买的；都不能买还是选推荐的（好显示原因） */
    fun defaultPack(groups: List<PackGroup>): Int? {
        fun from(ok: (DataPack) -> Boolean): Int? {
            val list = groups.flatMap { g -> g.packs.filter(ok).map { it.id to (it.id == g.recommended) } }
            return (list.firstOrNull { it.second } ?: list.firstOrNull())?.first
        }
        return from { it.blocked == null } ?: from { true }
    }

    /** 减 20% = 8 折，减 15% = 8.5 折；说不清的（0、100、没有）返回 null */
    fun zhe(percentOff: Int?): String? {
        if (percentOff == null || percentOff <= 0 || percentOff >= 100) return null
        val left = 100 - percentOff
        return if (left % 10 == 0) "${left / 10}" else "${left / 10}.${left % 10}"
    }

    /** 优惠码照站长写的大小写显示（面板里一律是大写） */
    fun codeAsWritten(code: String, layout: BuyLayout?): String =
        listOf(layout?.autoPromoCode, layout?.banner?.code).firstOrNull { it?.trim().equals(code, ignoreCase = true) }?.trim() ?: code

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

    /** 后台可以改的一句话（只有中文）：改过用后台的（清空 = 不显示），没改过、英文界面用 App 自带的 */
    fun cardText(text: BuyLayout.CustomText?, builtIn: String, english: Boolean): String =
        if (!english && text?.custom == true) text.text.trim() else builtIn
}

/**
 * 付款方式按金额的规矩，和面板 app/Support/PaymentRules.php、网页 pay-rules.ts 同一个算法
 * （共用例子在 app/src/test/resources/payment-rules.json）。金额都是加手续费之前的应付（分）。
 * 这里只决定怎么显示、默认选哪个；收多少、能不能用以面板为准。
 */
object PayRules {
    /** 应付满了 max_amount，这个付款方式不能用（正好等于也不行） */
    fun refused(m: PayMethod, cents: Long): Boolean = (m.maxAmount ?: 0) > 0 && cents >= m.maxAmount!!

    private fun regularFee(m: PayMethod, cents: Long): Long =
        if (cents <= 0 || (m.feePercent == 0.0 && m.feeFixed == 0L)) 0 else Math.round(cents * (m.feePercent / 100.0) + m.feeFixed)

    /** 本来有手续费、这笔满额免了 */
    fun feeWaived(m: PayMethod, cents: Long): Boolean = (m.feeFreeFrom ?: 0) > 0 && cents >= m.feeFreeFrom!! && regularFee(m, cents) > 0

    fun fee(m: PayMethod, cents: Long): Long = if (feeWaived(m, cents)) 0 else regularFee(m, cents)

    /** 真正用哪个：会员选的能用就用它；这个金额不能用就换成第一个能用的（金额变回来又是他选的那个） */
    fun usable(options: List<PayOption>, picked: PayOption?, cents: Long): PayOption? {
        val ok = options.filter { it !is PayOption.Classic || !refused(it.method, cents) }
        return ok.firstOrNull { it == picked } ?: ok.firstOrNull()
    }

    /** 上限写成元：50000 → 500，50050 → 500.5 */
    fun yuan(cents: Long): String = java.math.BigDecimal.valueOf(cents, 2).stripTrailingZeros().toPlainString()

    /** 图标：面板给的 brand；很旧的面板不给时按名字猜；都不是返回 null */
    fun brand(m: PayMethod): String? = when {
        m.brand != null -> m.brand.takeIf { it == "alipay" || it == "wechat" }
        Regex("支付宝|ali\\s*pay", RegexOption.IGNORE_CASE).containsMatchIn(m.name) -> "alipay"
        Regex("微信|we\\s*chat|wx\\s*pay", RegexOption.IGNORE_CASE).containsMatchIn(m.name) -> "wechat"
        else -> null
    }

    enum class TipKind { HIGH, HIGH_FREE, LOW, OVER }

    /** 付款方式下面的一句提示。ok = 建议用的，off = 不能用的（LOW 时是要手续费的） */
    data class Tip(val kind: TipKind, val ok: String, val off: String, val max: String, val fee: String)

    /** 这个金额该提示哪一句（网页 pay-tips.ts 的 amountTip）；没什么要说的返回 null */
    fun tip(methods: List<PayMethod>, cents: Long, english: Boolean): Tip? {
        if (methods.isEmpty() || cents <= 0) return null
        fun names(list: List<PayMethod>) = list.joinToString(if (english) ", " else "、") { it.name }
        val (off, ok) = methods.partition { refused(it, cents) }
        if (ok.isEmpty()) {
            val top = off.maxBy { it.maxAmount!! }
            return Tip(TipKind.OVER, "", top.name, yuan(top.maxAmount!!), "")
        }
        if (off.isNotEmpty()) {
            val kind = if (ok.all { fee(it, cents) == 0L }) TipKind.HIGH_FREE else TipKind.HIGH
            return Tip(kind, names(ok), names(off), yuan(off.minOf { it.maxAmount!! }), "")
        }
        val (free, costly) = ok.partition { fee(it, cents) == 0L }
        if (free.isEmpty() || costly.isEmpty()) return null
        val c = costly.first()
        val fee = if (c.feePercent > 0 && c.feeFixed == 0L) "${java.math.BigDecimal.valueOf(c.feePercent).stripTrailingZeros().toPlainString()}%"
        else Money.format(fee(c, cents), "CNY")
        return Tip(TipKind.LOW, names(free), names(costly), "", fee)
    }

    /** 后台改过的提示：{ok} {off} {max} {fee} 换成实际的；别的占位符原样留着 */
    fun fill(text: String, t: Tip): String =
        text.replace("{ok}", t.ok).replace("{off}", t.off).replace("{max}", t.max).replace("{fee}", t.fee).trim()
}
