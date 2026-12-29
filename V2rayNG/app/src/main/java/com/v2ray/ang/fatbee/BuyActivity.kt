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

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.R
import com.v2ray.ang.ui.base.BaseComponentActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Instant
import java.time.ZoneId

private val Honey = Color(0xFFF5B800)
private val HoneyPale = Color(0xFFFFF4CC)
private val HoneyInk = Color(0xFF3D2E00)
private val Good = Color(0xFF16A34A)

/**
 * 原生购买页（1.1，站长 12-09 定的范围）：套餐和周期、余额（只显示）、折扣码、流量补充包、跳转付款、回到 App 查到账。
 * 1.3.1：多一页“按流量”，卖不过期流量包（固定几档和自己选多少 G）；付款方式认单笔上限，超过的指去网页预充值。
 * 不做余额抵扣、预充值（这些在网页上用）。付钱那一步跳到支付宝 / 微信（易支付页）。App 只收易支付、只用人民币（站长 12-10 定，和 iPhone 版一样）。
 */
class BuyActivity : BaseComponentActivity() {

    companion object {
        /** 调试版截图用：打开演示数据（正式版忽略） */
        const val EXTRA_DEMO = "fatbee_demo"

        /** 调试版的演示页打开时设成 true：之后打开的购买页也用演示数据（正式版忽略） */
        @Volatile
        var demoNext = false

        /** 只给调试版用：演示时换成别的数据来源（假面板）；正式版一直是 null */
        internal var demoShop: ShopSource? = null

        /** 进过购买页：回主界面时要跟面板同步一次、重读线路（买完线路会整批换新） */
        @Volatile
        private var visited = false

        /** 主界面回到前台时问一次：刚才是不是去过购买页（问完就清掉） */
        fun takeVisited(): Boolean = visited.also { visited = false }

        fun open(context: Context) {
            visited = true
            context.startActivity(Intent(context, BuyActivity::class.java).putExtra(EXTRA_DEMO, BuildConfig.DEBUG && demoNext))
        }
    }

    @Composable
    override fun ScreenContent() {
        val demo = BuildConfig.DEBUG && intent.getBooleanExtra(EXTRA_DEMO, false)
        val source = remember { if (demo) demoShop() else RealShop }
        BuyScreen(
            source = source,
            onBack = { finish() },
            onOpenUrl = { if (!demo) FatbeeWeb.openUrl(this, it) },   // 演示不真的打开付款页
            onOpenWebShop = { scope -> FatbeeWeb.openMemberPage(this, scope, "plan") },
            onOpenWebOrders = { scope -> FatbeeWeb.openMemberPage(this, scope, "order") },
            // 网页首页的“预充值”，带上这一单要付多少（分），那边会先把金额填好
            onOpenTopUp = { scope, need -> FatbeeWeb.openMemberPage(this, scope, "?topup=1&need=$need") },
            onOpenSupport = { TicketActivity.open(this) },
            onSessionExpired = {
                startActivity(Intent(this, LoginActivity::class.java)
                    .putExtra(LoginActivity.EXTRA_MESSAGE, getString(R.string.fatbee_session_expired))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                finish()
            },
        )
    }

    /** 演示数据只在调试版里（用反射找，正式版里根本没有这个类） */
    private fun demoShop(): ShopSource =
        demoShop ?: runCatching { Class.forName("com.v2ray.ang.fatbee.DemoShop").getField("INSTANCE").get(null) as ShopSource }.getOrDefault(RealShop)
}

/** 选中的东西：一个套餐的某个周期，或者流量补充包几份 */
private sealed interface Pick {
    data class Plan(val planId: Int, val period: String) : Pick
    data class Addon(val units: Int) : Pick
    /** 不过期流量包（按流量）。custom = 自己选多少 G，gb 是填的数，填得不对是 null */
    data class Pack(val planId: Int, val custom: Boolean = false, val gb: Int? = null) : Pick
}

/** 流量包的付款周期，和网页一样 */
private const val PACK_PERIOD = "reset_traffic"

/** 一页一页：选套餐 → 确认订单 → 等付款结果 */
private sealed interface Step {
    data object Choose : Step
    data object Confirm : Step
    data class Waiting(val tradeNo: String, val url: String?) : Step
    data class Done(val tradeNo: String) : Step
}

private class Loaded(
    val summary: ShopSummary,
    val plans: List<ShopPlan>,
    val layout: BuyLayout?,
    val account: SubscribeInfo?,
    val cnyMethods: List<PayMethod>,
)

/** “按流量”那一页的东西。单独读、和别的一起开始读，读不到就是空的，不耽误包月 */
private class Shelf(val packs: List<DataPack> = emptyList(), val customs: List<CustomPack> = emptyList())

@Composable
private fun BuyScreen(
    source: ShopSource,
    onBack: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onOpenWebShop: (CoroutineScope) -> Unit,
    onOpenWebOrders: (CoroutineScope) -> Unit,
    onOpenTopUp: (CoroutineScope, Long) -> Unit,
    onOpenSupport: () -> Unit,
    onSessionExpired: () -> Unit,
) {
    val english = !FatbeeLang.isChinese
    val scope = rememberCoroutineScope()
    val msgNetwork = stringResource(R.string.fatbee_error_network)

    var data by remember { mutableStateOf<Loaded?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var currency by remember { mutableStateOf<String?>(null) }
    var pick by remember { mutableStateOf<Pick?>(null) }
    // 等付款时页面被系统重建（付款时 App 被系统回收、切深色等）：回来接着等这一笔，不退回套餐列表
    var savedTrade by rememberSaveable { mutableStateOf<String?>(null) }
    var savedUrl by rememberSaveable { mutableStateOf<String?>(null) }
    var savedDone by rememberSaveable { mutableStateOf(false) }
    var step by remember {
        mutableStateOf<Step>(savedTrade?.let { if (savedDone) Step.Done(it) else Step.Waiting(it, savedUrl) } ?: Step.Choose)
    }
    var promo by remember { mutableStateOf("") }
    var quote by remember { mutableStateOf<Quote?>(null) }
    var quoting by remember { mutableStateOf(false) }
    // 第几次算价：只认最后一次的结果，免得换了商品以后显示（或按）前一个商品的价下单
    var quoteSeq by remember { mutableIntStateOf(0) }
    // 会员点的付款方式；真正用哪个看 chosen()（这个金额不能用就换成能用的）
    var option by remember { mutableStateOf<PayOption?>(null) }
    var shelf by remember { mutableStateOf(Shelf()) }
    // 停在“按流量”那边。一打开一直是“按包月”，和网页一样
    var packMode by rememberSaveable { mutableStateOf(false) }
    // 自己选多少 G：框里的字
    var gbText by rememberSaveable { mutableStateOf("") }
    // 换到更高线路的流量包：下单前先问会员
    var askUpgrade by remember { mutableStateOf(false) }
    var paying by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by rememberSaveable { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<ShopOrder?>(null) }
    var clientToken by remember { mutableStateOf(FatbeeShop.newClientToken()) }

    fun show(s: Step) {
        step = s
        savedTrade = (s as? Step.Waiting)?.tradeNo ?: (s as? Step.Done)?.tradeNo
        savedUrl = (s as? Step.Waiting)?.url
        savedDone = s is Step.Done
    }

    fun errorText(e: Throwable): String {
        if (e is XboardException && e.isUnauthorized) {
            onSessionExpired()
        }
        return (e as? XboardException)?.message?.takeIf { it.isNotBlank() } ?: msgNetwork
    }

    // 读数据
    LaunchedEffect(reload) {
        loadError = null
        try {
            val loaded = withContext(Dispatchers.IO) {
                val summary = source.summary()
                val methods = if ("CNY" in summary.currencies) runCatching { source.paymentMethods() }.getOrDefault(emptyList()) else emptyList()
                Loaded(summary, source.plans(), source.layout(), source.account(), methods)
            }
            data = loaded
            val available = ShopLogic.currencies(loaded.summary, loaded.cnyMethods, shelf.packs.isNotEmpty())
            if (currency == null || currency !in available) currency = ShopLogic.defaultCurrency(available, english)
        } catch (e: IOException) {
            loadError = errorText(e)
        }
    }
    LaunchedEffect(reload) {
        shelf = withContext(Dispatchers.IO) {
            val packs = async { source.dataPacks() }
            val customs = async { source.customPacks() }
            Shelf(packs.await(), customs.await())
        }
        // 包月一个都没定价、只有流量包在卖：读到流量包才知道有东西可买
        data?.let { if (currency == null && shelf.packs.isNotEmpty()) currency = ShopLogic.currencies(it.summary, it.cnyMethods, true).firstOrNull() }
    }

    val d = data
    val cur = currency
    val packGroups = remember(d, shelf) {
        if (d == null || (english && d.layout?.packsInEnglish == false)) emptyList() else PackLogic.groups(shelf.packs, shelf.customs, d.layout)
    }

    /** 这个流量包不能用折扣码（站长标了特价）：不显示输入框，也不把别处填过的码带过去 */
    fun codesOff(p: Pick): Boolean {
        if (p !is Pick.Pack) return false
        val id = if (p.custom) shelf.customs.firstOrNull { it.planId == p.planId }?.let { PackLogic.codePlan(it, p.gb ?: 0) } else p.planId
        return id != null && d?.summary?.noCodes?.contains(id) == true
    }

    // 选中的东西变了：重新算价（流量补充包人民币没有算价接口，直接按单价 × 份数显示）
    fun requote(newPromo: String = promo, keepError: Boolean = false) {
        val p = pick ?: return
        val c = cur ?: return
        // 重新算价 = 选的套餐、周期或促销码可能变了：换一个下单凭证。
        // 不换的话，上一次下单如果是“超时但面板其实已经下好”，这一次会被面板当成重复点击，拿回旧的那一笔去付款
        clientToken = FatbeeShop.newClientToken()
        val seq = ++quoteSeq
        quoting = true
        if (!keepError) error = null
        scope.launch {
            try {
                val q = withContext(Dispatchers.IO) {
                    when (p) {
                        is Pick.Plan -> source.quote(p.planId, p.period, c, newPromo)
                        is Pick.Pack -> source.quote(p.planId, PACK_PERIOD, c, if (codesOff(p)) "" else newPromo, customGb = p.gb)
                        is Pick.Addon -> if (c == "CNY") null
                        else source.quote(d!!.account!!.planId!!, "reset_traffic", c, newPromo, "addon", p.units)
                    }
                }
                if (seq != quoteSeq) return@launch
                // 流量包：会员自己填的码用不了，留下原因、清掉重算一次（会换回面板自动带的码），看到的金额才和下单时一样
                if (p is Pick.Pack && newPromo.isNotEmpty() && (q?.promoErrorZh != null || q?.promoErrorEn != null)) {
                    promo = ""
                    error = pickText(q.promoErrorZh.orEmpty(), q.promoErrorEn.orEmpty(), english)
                    requote("", keepError = true)
                    return@launch
                }
                quote = q
                // 面板说码不存在：清掉，免得下单时被拦
                if (q?.promoErrorCode == "promo.not_found") promo = ""
            } catch (e: XboardException) {
                if (seq != quoteSeq) return@launch
                if (e.code?.startsWith("promo.") == true && newPromo.isNotEmpty()) {
                    promo = ""
                    error = errorText(e)
                    requote("", keepError = true)
                    return@launch
                }
                error = errorText(e)
                quote = null
            } catch (e: IOException) {
                if (seq != quoteSeq) return@launch
                error = errorText(e)
                quote = null
            } finally {
                if (seq == quoteSeq) quoting = false
            }
        }
    }

    // 自己选多少 G：停下 0.3 秒才问面板要价；数一变，旧价马上作废
    val customPick = (pick as? Pick.Pack)?.takeIf { it.custom && step == Step.Choose }
    LaunchedEffect(customPick) {
        if (step != Step.Choose) return@LaunchedEffect
        quoteSeq++
        quote = null
        error = null
        quoting = customPick?.gb != null
        if (customPick?.gb == null) return@LaunchedEffect
        delay(300)
        requote()
    }

    /** 还要付多少（不含手续费）；还没算好是 null。人民币补充包没有算价接口，按单价 × 份数 */
    fun payable(): Long? {
        val p = pick
        return if (p is Pick.Addon && cur == "CNY") {
            d?.let { ShopLogic.addonFor(it.account, "CNY", System.currentTimeMillis() / 1000) }?.unitCents("CNY")?.let { it * p.units }
        } else quote?.payable
    }

    fun payOptions(): List<PayOption> {
        val loaded = d ?: return emptyList()
        val c = cur ?: return emptyList()
        return if (pick is Pick.Addon) ShopLogic.addonOptions(loaded.summary, c, loaded.cnyMethods) else ShopLogic.options(loaded.summary, c, loaded.cnyMethods)
    }

    /** 真正用哪个付款方式：会员选的能用就用它，这个金额不能用就换成第一个能用的；都不能用是 null，下不了单 */
    fun chosen(): PayOption? = PayRules.usable(payOptions(), option, payable() ?: 0)

    // 付款下一步
    fun go(stepResult: PayStep, tradeNo: String) {
        when (stepResult) {
            is PayStep.OpenUrl -> {
                // 先记下在等哪一笔，再跳去付款页
                show(Step.Waiting(tradeNo, stepResult.url))
                onOpenUrl(stepResult.url)
            }
            PayStep.Paid -> show(Step.Done(tradeNo))
            is PayStep.QrCode -> {
                notice = "qr"
                show(Step.Waiting(tradeNo, null))
            }
        }
    }

    fun payExisting(order: ShopOrder, opt: PayOption?) {
        // 以前留下的未付款订单：人民币的用易支付在 App 里接着付；
        // 不是人民币的（比如以前在网页下的外币单）或没有易支付可用时，打开网页“我的订单”让会员自己处理
        // 订单已经定了付款方式的，面板只让用那一个；换方式要取消重下
        val methodId = order.paymentId?.takeIf { id -> d?.cnyMethods?.any { it.id == id } == true }
            ?: (PayRules.usable(d?.cnyMethods.orEmpty().map { PayOption.Classic(it) }, opt, order.online) as? PayOption.Classic)?.method?.id
        if (order.currency != "CNY" || methodId == null) {
            onOpenWebOrders(scope)
            return
        }
        paying = true
        scope.launch {
            try {
                val r = withContext(Dispatchers.IO) { source.checkout(order.tradeNo, methodId) }
                go(r, order.tradeNo)
            } catch (e: IOException) {
                error = errorText(e)
            } finally {
                paying = false
            }
        }
    }

    fun pay() {
        val p = pick ?: return
        val c = cur ?: return
        val opt = chosen()
        val loaded = d ?: return
        paying = true
        error = null
        scope.launch {
            try {
                val result: Pair<PayStep?, String> = withContext(Dispatchers.IO) {
                    if (p is Pick.Addon && c == "CNY") {
                        // 人民币补充包：原版下单（面板会自动先用人民币余额抵扣）→ 付款
                        val trade = source.orderCnyAddon(loaded.account!!.planId!!, p.units, promo)
                        val total = source.orderTotal(trade)
                        val method = (opt as? PayOption.Classic)?.method?.id ?: 0
                        (if (total <= 0) source.checkout(trade, 0) else source.checkout(trade, method)) to trade
                    } else {
                        val q = quote ?: throw XboardException("Bad response")
                        val placed = when (p) {
                            is Pick.Addon -> source.order(q, clientToken, "addon", p.units)
                            is Pick.Pack -> source.order(q, clientToken, planId = p.planId, customGb = p.gb)
                            is Pick.Plan -> source.order(q, clientToken)
                        }
                        val next: PayStep? = when {
                            placed.paid -> PayStep.Paid
                            placed.status == OrderStatus.CANCELLED -> null
                            opt is PayOption.Classic && placed.checkout -> source.checkout(placed.tradeNo, opt.method.id)
                            else -> throw XboardException("unavailable")
                        }
                        next to placed.tradeNo
                    }
                }
                clientToken = FatbeeShop.newClientToken()
                val (next, trade) = result
                if (next == null) error = "cancelled" else go(next, trade)
            } catch (e: XboardException) {
                clientToken = FatbeeShop.newClientToken()
                when (e.code) {
                    "order.price_changed" -> {
                        FatbeeShop.quoteFromError(e.body)?.let { quote = it }
                        error = errorText(e)
                    }
                    "order.pending" -> {
                        val orders = runCatching { withContext(Dispatchers.IO) { source.orders() } }.getOrDefault(emptyList())
                        val waiting = orders.filter { it.status == OrderStatus.PENDING }.maxByOrNull { it.createdAt }
                        if (waiting != null) pending = waiting else error = errorText(e)
                    }
                    else -> {
                        val waiting = if (p is Pick.Addon && c == "CNY") {
                            runCatching { withContext(Dispatchers.IO) { source.orders() } }.getOrDefault(emptyList())
                                .filter { it.status == OrderStatus.PENDING }.maxByOrNull { it.createdAt }
                        } else null
                        if (waiting != null) pending = waiting
                        else error = if (e.message == "unavailable") "unavailable" else errorText(e)
                    }
                }
            } catch (e: IOException) {
                error = errorText(e)
            } finally {
                paying = false
            }
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            // 顶栏
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    onClick = {
                        when (step) {
                            Step.Confirm -> { step = Step.Choose; error = null }
                            else -> onBack()
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                ) { Text("‹", fontSize = 26.sp) }
                Text(
                    stringResource(
                        when (step) {
                            Step.Choose -> R.string.fatbee_buy
                            Step.Confirm -> R.string.fatbee_shop_confirm_title
                            is Step.Waiting, is Step.Done -> R.string.fatbee_shop_order_title
                        }
                    ),
                    fontSize = 21.sp, fontWeight = FontWeight.Bold,
                )
            }

            when {
                d == null && loadError != null -> LoadFailed(loadError!!) { reload++ }
                d == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Honey) }
                cur == null -> NothingToBuy { onOpenWebShop(scope) }
                else -> when (val s = step) {
                    Step.Choose -> ChooseStep(
                        d = d, currency = cur, english = english, pick = pick,
                        onCurrency = { currency = it; pick = null; quote = null; option = null },
                        onPick = { pick = it },
                        packGroups = packGroups, packMode = packMode,
                        onPackMode = { packMode = it; pick = null; error = null },
                        gbText = gbText, onGbText = { gbText = it },
                        quote = quote, quoting = quoting, error = error,
                        onTopUp = { onOpenTopUp(scope, it) }, onSupport = onOpenSupport,
                        onNext = {
                            quote = null
                            step = Step.Confirm
                            requote()
                        },
                        onWebShop = { onOpenWebShop(scope) },
                    )
                    Step.Confirm -> ConfirmStep(
                        d = d, currency = cur, english = english, pick = pick!!, quote = quote, quoting = quoting,
                        promo = promo, onPromo = { promo = it.uppercase().filter { ch -> !ch.isWhitespace() } },
                        onApplyPromo = { requote(promo) },
                        promoOff = codesOff(pick!!), packGroups = packGroups,
                        payable = payable(), options = payOptions(), option = chosen(), onOption = { option = it },
                        error = error, paying = paying,
                        // 线路比流量包低的会员：先说清楚会换线路、原套餐折抵，同意了才下单
                        onPay = { if (pick is Pick.Pack && quote?.packMode == "upgrade") askUpgrade = true else pay() },
                        onTopUp = { onOpenTopUp(scope, it) },
                    )
                    is Step.Waiting -> WaitingStep(
                        source = source, tradeNo = s.tradeNo, qr = notice == "qr",
                        onReopen = s.url?.let { u -> { onOpenUrl(u) } },
                        onPaid = { show(Step.Done(s.tradeNo)) },
                        onWebOrders = { onOpenWebOrders(scope) },
                        onCancelled = { show(Step.Choose); error = null; notice = null },
                        onHome = onBack,
                    )
                    is Step.Done -> DoneStep(source = source, onHome = onBack)
                }
            }
        }
    }

    val upgradeQuote = quote
    val upgradePick = pick as? Pick.Pack
    if (askUpgrade && d != null && upgradeQuote != null && upgradePick != null) {
        UpgradeDialog(
            d = d, groups = packGroups, pick = upgradePick, quote = upgradeQuote, english = english,
            onDismiss = { askUpgrade = false },
            onAgree = { askUpgrade = false; pay() },
        )
    }

    pending?.let { order ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(stringResource(R.string.fatbee_shop_pending_title)) },
            text = { Text(stringResource(R.string.fatbee_shop_pending_text, Money.format(order.online, order.currency))) },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    paying = true
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { source.cancel(order.tradeNo) }
                            paying = false
                            pay()
                        } catch (e: IOException) {
                            paying = false
                            error = errorText(e)
                        }
                    }
                }) { Text(stringResource(R.string.fatbee_shop_pending_cancel)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    pending = null
                    payExisting(order, option)
                }) { Text(stringResource(R.string.fatbee_shop_pending_pay)) }
            },
        )
    }
}

// ============================== 第 1 页：选套餐 ==============================

@Composable
private fun ChooseStep(
    d: Loaded,
    currency: String,
    english: Boolean,
    pick: Pick?,
    onCurrency: (String) -> Unit,
    onPick: (Pick?) -> Unit,
    packGroups: List<PackGroup>,
    packMode: Boolean,
    onPackMode: (Boolean) -> Unit,
    gbText: String,
    onGbText: (String) -> Unit,
    /** 自己选多少 G 时，边选边问的价 */
    quote: Quote?,
    quoting: Boolean,
    error: String?,
    onTopUp: (Long) -> Unit,
    onSupport: () -> Unit,
    onNext: () -> Unit,
    onWebShop: () -> Unit,
) {
    val available = ShopLogic.currencies(d.summary, d.cnyMethods, packGroups.isNotEmpty())
    // 分档做成页面顶上的按钮（站长 12-11 定）：高端排最前，进页面先看到高端，会员可以点到标准
    val columns = ShopLogic.tabs(ShopLogic.columns(d.plans, d.summary, currency, d.layout))
    // 没有流量包在卖就没有“按流量”这一页，和以前一样；只有流量包在卖就直接是这一页
    val byPack = packGroups.isNotEmpty() && (packMode || columns.isEmpty())
    val tabbed = !byPack && columns.size > 1
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val shown = if (tabbed) listOfNotNull(columns.getOrNull(tab) ?: columns.firstOrNull()) else columns
    val addon = ShopLogic.addonFor(d.account, currency, System.currentTimeMillis() / 1000)
    val currentPlan = d.account?.planId

    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        ) {
            if (packGroups.isNotEmpty() && columns.isNotEmpty()) {
                ModeSwitch(d.layout, byPack, english) { if (it != byPack) onPackMode(it) }
                Spacer(Modifier.height(10.dp))
            }
            if (tabbed) {
                Row(
                    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(14.dp)).padding(4.dp),
                ) {
                    columns.forEachIndexed { i, col ->
                        val on = i == tab
                        Box(
                            Modifier.weight(1f)
                                .background(if (on) Honey else Color.Transparent, RoundedCornerShape(11.dp))
                                .clickable { tab = i }
                                .padding(vertical = 11.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                tabName(col, columns, english), fontSize = 14.5.sp,
                                fontWeight = if (on) FontWeight.ExtraBold else FontWeight.Medium,
                                color = if (on) Color(0xFF14130F) else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
            if (available.size > 1) {
                Row(
                    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(12.dp)).padding(3.dp),
                ) {
                    available.forEach { c ->
                        val on = c == currency
                        Box(
                            Modifier.weight(1f)
                                .background(if (on) MaterialTheme.colorScheme.surface else Color.Transparent, RoundedCornerShape(9.dp))
                                .clickable { onCurrency(c) }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(currencyName(c), fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }

            // 余额：只显示
            val balanceLine = d.summary.balances.filter { it.value > 0 }.map { (c, v) -> Money.format(v, c) }
            Text(
                stringResource(R.string.fatbee_shop_balance, if (balanceLine.isEmpty()) Money.format(0, currency) else balanceLine.joinToString(" · ")),
                fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            d.layout?.banner?.let { b ->
                Spacer(Modifier.height(10.dp))
                Surface(color = HoneyPale, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        pickText(b.titleZh, b.titleEn, english).takeIf { it.isNotEmpty() }?.let {
                            Text(it, fontWeight = FontWeight.Bold, color = HoneyInk, fontSize = 14.sp)
                        }
                        pickText(b.textZh, b.textEn, english).takeIf { it.isNotEmpty() }?.let {
                            Text(it, color = HoneyInk, fontSize = 13.sp)
                        }
                    }
                }
            }

            if (byPack) {
                PackShelf(packGroups, d.layout, english, pick as? Pick.Pack, gbText, onGbText, quote, quoting, onPick)
            } else shown.forEach { col ->
                // 顶上已经有分档按钮时，不再重复写档名
                if (!tabbed) col.tier?.let { t ->
                    Spacer(Modifier.height(14.dp))
                    Text(pickText(t.nameZh, t.nameEn, english), fontWeight = FontWeight.Bold, fontSize = 15.sp)
                }
                col.plans.forEach { plan ->
                    Spacer(Modifier.height(10.dp))
                    PlanCard(
                        plan = plan, summary = d.summary, layout = d.layout, currency = currency, english = english,
                        current = plan.id == currentPlan, popular = plan.id == d.layout?.popularPlanId,
                        selectedPeriod = (pick as? Pick.Plan)?.takeIf { it.planId == plan.id }?.period,
                        onPick = { period -> onPick(Pick.Plan(plan.id, period)) },
                    )
                }
            }
            if (columns.isEmpty() && !byPack) {
                Spacer(Modifier.height(24.dp))
                Text(stringResource(R.string.fatbee_shop_no_plans), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            if (addon != null && !byPack) {
                Spacer(Modifier.height(16.dp))
                AddonCard(addon, currency, (pick as? Pick.Addon)?.units, onPick)
            }

            Spacer(Modifier.height(10.dp))
            TextButton(onClick = onWebShop) { Text(stringResource(R.string.fatbee_shop_more_on_web), fontSize = 13.sp) }
            Spacer(Modifier.height(16.dp))
        }

        // 底部：选了什么、多少钱、去结算
        val summaryLine: Pair<String, Long>? = when (pick) {
            is Pick.Plan -> d.summary.price(pick.planId, currency, pick.period)?.let { price ->
                val name = d.plans.firstOrNull { it.id == pick.planId }?.displayName(english).orEmpty()
                "$name · ${periodName(pick.period)}" to price
            }
            is Pick.Addon -> addon?.unitCents(currency)?.let { unit ->
                stringResource(R.string.fatbee_shop_addon_line, pick.units * addon.unitGb) to unit * pick.units
            }
            is Pick.Pack -> packGroups.firstOrNull { it.holds(pick.planId) }?.let { g ->
                if (pick.custom) quote?.takeIf { pick.gb != null && it.customGb == pick.gb }?.let { customName(g.custom!!, pick.gb!!, english) to it.afterDiscount }
                else g.packs.firstOrNull { it.id == pick.planId }?.let { it.displayName(english) to it.afterDiscount }
            }
            null -> null
        }
        val packPick = pick as? Pick.Pack
        val group = packPick?.let { p -> packGroups.firstOrNull { it.holds(p.planId) } }
        val fixed = group?.packs?.firstOrNull { it.id == packPick?.planId }
        // 现在不能买的流量包：说明原因，不让往下走
        val blocked = if (packPick?.custom == true) group?.custom?.blocked else fixed?.blocked
        // 后台打开了“要订制的不能直接付款”：按钮换成联系客服
        val askFirst = group?.tier?.customMade == true && d.layout?.customMadeBlocked == true
        when {
            blocked != null -> BarNote(blocked.pick(english).ifEmpty { say(d.layout, "buy.unavailable", R.string.fatbee_pack_blocked) })
            packPick != null && !error.isNullOrBlank() -> BarNote(error)
            // 超过所有付款方式的单笔上限：现在就说，不等下单。会折抵旧套餐的要到下一页算好才知道
            packPick != null && !askFirst && summaryLine != null && (fixed?.mode ?: group?.custom?.mode) != "upgrade" ->
                OverLimit(ShopLogic.options(d.summary, currency, d.cnyMethods), summaryLine.second, d.layout, english, Modifier.padding(horizontal = 16.dp, vertical = 6.dp), onTopUp)
        }
        BottomBar(
            left = summaryLine?.first ?: stringResource(if (byPack) R.string.fatbee_pack_pick_first else R.string.fatbee_shop_pick_first),
            amount = summaryLine?.second?.let { Money.format(it, currency) },
            button = stringResource(if (askFirst) R.string.fatbee_pack_contact else R.string.fatbee_shop_checkout),
            enabled = askFirst || (summaryLine != null && blocked == null && !(packPick?.custom == true && quoting)),
            busy = false,
            onClick = if (askFirst) onSupport else onNext,
        )
    }
}

@Composable
private fun PlanCard(
    plan: ShopPlan,
    summary: ShopSummary,
    layout: BuyLayout?,
    currency: String,
    english: Boolean,
    current: Boolean,
    popular: Boolean,
    selectedPeriod: String?,
    onPick: (String) -> Unit,
) {
    val periods = summary.periods(plan.id, currency)
    val selected = selectedPeriod != null
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (selected) Color(0xFFFFFCF0) else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) Honey else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().clickable { onPick(selectedPeriod ?: periods.first().key) },
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(plan.displayName(english), fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f, fill = false))
                if (current) Badge(stringResource(R.string.fatbee_shop_current), Good)
                if (popular) Badge(stringResource(R.string.fatbee_shop_popular), Color(0xFF8A6500))
                // 多送的流量：正好整数百分比写“送 10%”，不是就写送几 G
                if (plan.bonusGb > 0 && plan.transferGb != null) PackLogic.bonusPercent(plan.transferGb, plan.bonusGb).let { n ->
                    Badge(
                        if (n != null) say(layout, "buyCn.bonusPercent", R.string.fatbee_pack_bonus_percent, "n" to n)
                        else say(layout, "buyCn.bonusGb", R.string.fatbee_pack_bonus_gb, "n" to plan.bonusGb),
                        Color(0xFFD92D20),
                    )
                }
            }
            val facts = listOfNotNull(
                plan.transferGb?.takeIf { it > 0 }?.let { gb ->
                    if (plan.bonusGb > 0) monthlyText(layout, gb, plan.bonusGb) else stringResource(R.string.fatbee_shop_gb_month, gb)
                },
                plan.deviceLimit?.let { stringResource(R.string.fatbee_shop_devices, it) },
            )
            if (facts.isNotEmpty()) {
                Text(facts.joinToString(" · "), fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val content = plan.displayContent(english)
            if (content.isNotBlank()) {
                Text(content, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = if (selected) 12 else 2, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(10.dp))
            // 周期按钮，一行最多 4 个
            periods.chunked(4).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 6.dp)) {
                    row.forEach { p ->
                        val on = p.key == selectedPeriod
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(if (on) 2.dp else 1.dp, if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.weight(1f).clickable { onPick(p.key) },
                        ) {
                            Column(Modifier.padding(vertical = 7.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(periodName(p.key), fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                summary.wasPrice(plan.id, currency, p.key)?.let { Was(it, currency) }
                                Text(Money.format(summary.price(plan.id, currency, p.key) ?: 0, currency), fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                        }
                    }
                    repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun AddonCard(addon: AddonPack, currency: String, units: Int?, onPick: (Pick) -> Unit) {
    val unit = addon.unitCents(currency) ?: return
    val selected = units != null
    val n = units ?: 1
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (selected) Color(0xFFFFFCF0) else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) Honey else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().clickable { onPick(Pick.Addon(n)) },
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.fatbee_shop_addon_title), fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f))
                Text(stringResource(R.string.fatbee_shop_addon_unit, Money.format(unit, currency), addon.unitGb), fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
            Text(stringResource(R.string.fatbee_shop_addon_desc), fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                StepperButton("−", enabled = n > 1) { onPick(Pick.Addon(n - 1)) }
                Text(stringResource(R.string.fatbee_shop_addon_count, n, n * addon.unitGb), fontSize = 14.sp, modifier = Modifier.padding(horizontal = 14.dp))
                StepperButton("+", enabled = n < addon.maxUnits) { onPick(Pick.Addon(n + 1)) }
                Spacer(Modifier.weight(1f))
                Text(Money.format(unit * n, currency), fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
            }
        }
    }
}

// ============================== 按流量 ==============================

/** 面板给的那句（站长能改）；旧面板没有就用 App 自带的。{n} 这类占位符在这里换成实际的 */
@Composable
private fun say(layout: BuyLayout?, key: String, builtIn: Int, vararg vars: Pair<String, Any>): String =
    PackLogic.fill(layout?.texts?.get(key)?.of(FatbeeLang.current())?.ifEmpty { null } ?: stringResource(builtIn), *vars)

/** “按流量”相关按钮、标签上的字：站长在“购买页”改过就用他的（只有中文；清空 = 不显示），没改过用 [say] 那一套 */
@Composable
private fun cardText(layout: BuyLayout?, key: String, wordsKey: String, builtIn: Int, english: Boolean): String =
    layout?.packCard?.get(key)?.takeUnless { english } ?: say(layout, wordsKey, builtIn)

/** 包月每月多少流量，含送的 */
@Composable
private fun monthlyText(layout: BuyLayout?, gb: Long, bonus: Long): String =
    say(layout, "buy.list.monthlyBonus", R.string.fatbee_pack_monthly_bonus, "total" to gb + bonus, "n" to gb, "x" to bonus)

private fun customName(c: CustomPack, gb: Int, english: Boolean): String = "${c.displayName(english)} ${PackLogic.sizeText(gb.toLong(), english)}"

private fun packName(group: PackGroup?, pick: Pick.Pack, english: Boolean): String =
    if (pick.custom) group?.custom?.let { customName(it, pick.gb ?: 0, english) }.orEmpty()
    else group?.packs?.firstOrNull { it.id == pick.planId }?.displayName(english).orEmpty()

/** “按包月 / 按流量”两个大按钮 */
@Composable
private fun ModeSwitch(layout: BuyLayout?, byPack: Boolean, english: Boolean, onChange: (Boolean) -> Unit) {
    // 按钮名称清空 = 还是用自带的（和网页一样）
    val month = cardText(layout, "month", "buyCn.month", R.string.fatbee_pack_mode_month, english).ifEmpty { stringResource(R.string.fatbee_pack_mode_month) }
    val pack = cardText(layout, "pack", "buyCn.pack", R.string.fatbee_pack_mode_pack, english).ifEmpty { stringResource(R.string.fatbee_pack_mode_pack) }
    val badge = cardText(layout, "badge", "buyCn.packBadge", R.string.fatbee_pack_mode_badge, english)
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf(false, true).forEach { isPack ->
            val on = isPack == byPack
            val ink = if (on) HoneyInk else MaterialTheme.colorScheme.onSurface
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (on) HoneyPale else MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(if (on) 2.dp else 1.dp, if (on) Honey else MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.weight(1f).fillMaxHeight().clickable { onChange(isPack) },
            ) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (isPack) pack else month, fontSize = 15.5.sp, fontWeight = FontWeight.ExtraBold, color = ink, modifier = Modifier.weight(1f, fill = false))
                        if (isPack && badge.isNotEmpty()) Tag(badge)
                    }
                    Text(
                        if (isPack) say(layout, "buy.list.never", R.string.fatbee_pack_never) else say(layout, "buyCn.monthHint", R.string.fatbee_pack_mode_month_hint),
                        fontSize = 12.sp, color = ink.copy(alpha = 0.75f),
                    )
                }
            }
        }
    }
}

/** “按流量”那一页：几栏线路切换，一栏里先是自己选多少 G，再是固定几档 */
@Composable
private fun PackShelf(
    groups: List<PackGroup>,
    layout: BuyLayout?,
    english: Boolean,
    pick: Pick.Pack?,
    gbText: String,
    onGbText: (String) -> Unit,
    quote: Quote?,
    quoting: Boolean,
    onPick: (Pick?) -> Unit,
) {
    var tab by remember(groups.size) { mutableIntStateOf(groups.indexOfFirst { g -> pick != null && g.holds(pick.planId) }.coerceAtLeast(0)) }
    val group = groups[tab.coerceIn(groups.indices)]

    // 至少五年不过期，用完再买……：站长在“购买页”写的，没写用自带的
    val says = layout?.packSays.only(english).ifEmpty { stringResource(R.string.fatbee_pack_says) }
    Spacer(Modifier.height(8.dp))
    says.lines().filter { it.isNotBlank() }.forEach { Text(boldText("✓ " + it.trim()), fontSize = 13.sp, lineHeight = 20.sp) }

    if (groups.size > 1) {
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(14.dp)).padding(4.dp)) {
            groups.forEachIndexed { i, g ->
                val on = g === group
                Box(
                    Modifier.weight(1f)
                        .background(if (on) Honey else Color.Transparent, RoundedCornerShape(11.dp))
                        .clickable { if (!on) { tab = i; onPick(null) } }
                        .padding(vertical = 11.dp, horizontal = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        g.tier?.label(english).orEmpty().ifEmpty { say(layout, "buyCn.packsTitle", R.string.fatbee_pack_group) }, fontSize = 14.5.sp,
                        fontWeight = if (on) FontWeight.ExtraBold else FontWeight.Medium, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        color = if (on) Color(0xFF14130F) else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    // 促销话只跟第一栏走，而且真有划掉的原价才写
    val onSale = group.packs.any { it.price > it.afterDiscount }
    layout?.packSale.only(english).takeIf { it.isNotEmpty() && onSale && group.tier != null && group.tier === layout?.packTiers?.firstOrNull() }?.let {
        Spacer(Modifier.height(10.dp))
        Text(boldText(it), fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFFD92D20))
    }
    PackAlert(group.tier, english)

    group.custom?.let { c ->
        Spacer(Modifier.height(10.dp))
        CustomCard(c, layout, english, pick?.takeIf { it.custom && it.planId == c.planId }, gbText, quote, quoting) { text ->
            onGbText(text)
            onPick(Pick.Pack(c.planId, custom = true, gb = PackLogic.readGb(text, c).gb))
        }
    }
    val star = cardText(layout, "pick", "buyCn.recommended", R.string.fatbee_pack_recommended, english)
    group.packs.forEach { p ->
        Spacer(Modifier.height(10.dp))
        PackRow(p, layout, english, on = pick?.custom == false && pick.planId == p.id, star = star.takeIf { p.id == group.recommended && it.isNotEmpty() }) {
            onPick(Pick.Pack(p.id))
        }
    }
}

/** 要先联系客服订制的那一栏的提醒；别的栏站长写了才有 */
@Composable
private fun PackAlert(tier: BuyLayout.PackTier?, english: Boolean) {
    if (tier == null || tier.alertOff) return
    val own = tier.alert.only(english)
    if (own.isEmpty() && !tier.customMade) return
    val text = if (own.isEmpty()) stringResource(R.string.fatbee_pack_alert) else own
    Spacer(Modifier.height(10.dp))
    Surface(color = HoneyPale, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text(boldText(text), fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = HoneyInk)
            if (tier.customMade) Text(stringResource(R.string.fatbee_pack_alert_small), fontSize = 12.sp, color = HoneyInk)
        }
    }
}

@Composable
private fun PackRow(p: DataPack, layout: BuyLayout?, english: Boolean, on: Boolean, star: String?, onClick: () -> Unit) {
    PackBox(on, onClick) { ink ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(PackLogic.sizeText(p.gb, english), fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = ink)
                    if (star != null) Tag(star)
                }
                if (p.bonusGb > 0) Text(
                    say(layout, "buy.list.untilUsedBonus", R.string.fatbee_pack_until_used_bonus, "total" to p.gb + p.bonusGb, "n" to p.gb, "x" to p.bonusGb),
                    fontSize = 12.sp, color = ink.copy(alpha = 0.75f),
                )
            }
            PriceColumn(p.price.takeIf { it > p.afterDiscount }, p.afterDiscount, ink)
        }
    }
}

/** 自己选多少 G：收着时写能选多少到多少、每 G 多少钱；点开可以填、可以加减，价钱等面板算 */
@Composable
private fun CustomCard(
    c: CustomPack, layout: BuyLayout?, english: Boolean, pick: Pick.Pack?, gbText: String, quote: Quote?, quoting: Boolean, onText: (String) -> Unit,
) {
    val on = pick != null
    fun open() { if (!on) onText(gbText.ifBlank { PackLogic.startGb(c).toString() }) }
    PackBox(on, ::open) { ink ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${c.minGb}–${PackLogic.sizeText(c.maxGb.toLong(), english)}", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = ink)
                Text(stringResource(R.string.fatbee_pack_custom), fontSize = 12.sp, color = ink.copy(alpha = 0.75f))
            }
            c.unitPrice?.let { unit ->
                Column(horizontalAlignment = Alignment.End) {
                    c.listPrice?.takeIf { it > unit }?.let {
                        Text(PackLogic.eachGb(it), fontSize = 12.sp, textDecoration = TextDecoration.LineThrough, color = ink.copy(alpha = 0.6f))
                    }
                    Text(say(layout, "buyCn.perGb", R.string.fatbee_pack_per_gb, "price" to PackLogic.eachGb(unit)), fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = ink)
                }
            }
        }
        if (on) {
            val input = PackLogic.readGb(gbText, c)
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                StepperButton("−", enabled = input.gb != c.minGb) { onText(PackLogic.stepGb(gbText, false, c).toString()) }
                OutlinedTextField(
                    value = gbText,
                    onValueChange = { t -> onText(t.filter(Char::isDigit).take(6)) },
                    label = { Text(stringResource(R.string.fatbee_pack_amount)) },
                    suffix = { Text(if (english) "GB" else "G") },
                    singleLine = true,
                    isError = input.error != null,
                    shape = RoundedCornerShape(12.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.padding(horizontal = 8.dp).weight(1f),   // 右边的价钱先占位，字调大了也不折行
                )
                StepperButton("+", enabled = input.gb != c.maxGb) { onText(PackLogic.stepGb(gbText, true, c).toString()) }
                Box(Modifier.widthIn(min = 92.dp).padding(start = 8.dp), contentAlignment = Alignment.CenterEnd) {
                    val q = quote?.takeIf { input.gb != null && it.customGb == input.gb }
                    if (q != null) PriceColumn(q.price.takeIf { it > q.afterDiscount }, q.afterDiscount, ink)
                    else if (quoting) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Honey)
                }
            }
            when (input.error) {
                PackLogic.GbError.RANGE -> stringResource(R.string.fatbee_pack_range, c.minGb, c.maxGb, c.stepGb)
                PackLogic.GbError.STEP -> stringResource(R.string.fatbee_pack_step, c.stepGb, input.near)
                else -> null
            }?.let { Text(it, fontSize = 12.5.sp, color = Color(0xFFB3261E), modifier = Modifier.padding(top = 4.dp)) }
        }
    }
}

/** 一个流量包的方框；选中时浅黄底，字固定用深色（深色界面也看得清） */
@Composable
private fun PackBox(on: Boolean, onClick: () -> Unit, content: @Composable (Color) -> Unit) {
    val ink = if (on) HoneyInk else MaterialTheme.colorScheme.onSurface
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (on) Color(0xFFFFFCF0) else MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = ink,
        border = BorderStroke(if (on) 2.dp else 1.dp, if (on) Honey else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) { content(ink) }
    }
}

/** 右边的价：有优惠时上面一行划掉的原价 */
@Composable
private fun PriceColumn(was: Long?, now: Long, ink: Color) {
    Column(horizontalAlignment = Alignment.End) {
        if (was != null) Text(Money.format(was, "CNY"), fontSize = 12.sp, textDecoration = TextDecoration.LineThrough, color = ink.copy(alpha = 0.6f))
        Text(Money.format(now, "CNY"), fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false, color = ink)
    }
}

/** 包月周期按钮里划掉的原价 */
@Composable
private fun Was(cents: Long, currency: String) {
    Text(Money.format(cents, currency), fontSize = 10.5.sp, textDecoration = TextDecoration.LineThrough, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** 金色小标签 */
@Composable
private fun Tag(text: String) {
    Spacer(Modifier.width(6.dp))
    Text(
        text, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFF231A00), maxLines = 1,
        modifier = Modifier.background(Color(0xFFF5B81C), RoundedCornerShape(99.dp)).padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/** 文字里 **两边夹着的字** 加粗；落单的 ** 去掉就行 */
private fun boldText(text: String): AnnotatedString = buildAnnotatedString {
    val parts = text.split("**")
    parts.forEachIndexed { i, part ->
        if (i % 2 == 1 && i < parts.lastIndex) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(part) } else append(part)
    }
}

/** 底部按钮上面的一句红字 */
@Composable
private fun BarNote(text: String) {
    Text(text, fontSize = 13.sp, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
}

/** 这个金额一个能用的付款方式都没有：说清楚上限，给一条去网页预充值的路。有能用的就什么都不显示 */
@Composable
private fun OverLimit(options: List<PayOption>, cents: Long, layout: BuyLayout?, english: Boolean, modifier: Modifier, onTopUp: (Long) -> Unit) {
    val (names, max) = PayRules.over(options, cents, english) ?: return
    val own = layout?.overTip?.takeUnless { english || it.isEmpty() }
    val text = own?.let { PackLogic.fill(it, "off" to names, "max" to max) } ?: say(layout, "buyCn.tipOver", R.string.fatbee_pack_over, "off" to names, "max" to max)
    Column(modifier) {
        Text(boldText(text), fontSize = 13.sp, color = MaterialTheme.colorScheme.error)
        Spacer(Modifier.height(6.dp))
        OutlinedButton(onClick = { onTopUp(cents) }, shape = RoundedCornerShape(12.dp)) { Text(stringResource(R.string.fatbee_pack_topup)) }
    }
}

/** 买的流量包线路比现在的高：原套餐到此结束、剩下的钱折抵。和网页同一套话，同意了才下单 */
@Composable
private fun UpgradeDialog(d: Loaded, groups: List<PackGroup>, pick: Pick.Pack, quote: Quote, english: Boolean, onDismiss: () -> Unit, onAgree: () -> Unit) {
    fun line(planId: Int, groupId: Int?, fallback: String): String =
        PackLogic.tierOf(planId, groupId, d.layout)?.let { PackLogic.tierWord((it.nameZh to it.nameEn).pick(english), english) }?.takeIf { it.isNotEmpty() } ?: fallback
    val mine = d.account?.planId ?: 0
    val from = line(mine, d.plans.firstOrNull { it.id == mine }?.groupId, shopName(d.account?.planName.orEmpty(), null, english))
    val group = groups.firstOrNull { it.holds(pick.planId) }
    val to = line(0, if (pick.custom) group?.custom?.groupId else group?.packs?.firstOrNull { it.id == pick.planId }?.groupId, packName(group, pick, english))
    fun money(v: Long) = Money.format(v, quote.currency)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(say(d.layout, "buyCn.upgradeTitle", R.string.fatbee_pack_upgrade_title, "to" to to)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(say(d.layout, "buyCn.upgradeText", R.string.fatbee_pack_upgrade_text, "to" to to, "from" to from), fontWeight = FontWeight.SemiBold)
                Text(
                    if (quote.upgradeCredit > 0) say(d.layout, "buyCn.upgradeCredit", R.string.fatbee_pack_upgrade_credit, "amount" to money(quote.upgradeCredit))
                    else say(d.layout, "buyCn.upgradeNoCredit", R.string.fatbee_pack_upgrade_no_credit, "from" to from)
                )
                if (quote.upgradeExcess > 0) Text(say(d.layout, "buyCn.upgradeExcess", R.string.fatbee_pack_upgrade_excess, "amount" to money(quote.upgradeExcess)))
                Text(say(d.layout, "buyCn.upgradeEnds", R.string.fatbee_pack_upgrade_ends, "from" to from))
            }
        },
        confirmButton = { TextButton(onClick = onAgree) { Text(say(d.layout, "buyCn.agree", R.string.fatbee_pack_upgrade_agree), fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.fatbee_pack_upgrade_cancel)) } },
    )
}

/** 订单里的一行事实：左边是什么，右边可以换行 */
@Composable
private fun Fact(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Text(value, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun StepperButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.size(34.dp).clickable(enabled = enabled, onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(text, fontSize = 18.sp, color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline)
        }
    }
}

// ============================== 第 2 页：确认订单 ==============================

@Composable
private fun ConfirmStep(
    d: Loaded,
    currency: String,
    english: Boolean,
    pick: Pick,
    quote: Quote?,
    quoting: Boolean,
    promo: String,
    onPromo: (String) -> Unit,
    onApplyPromo: () -> Unit,
    promoOff: Boolean,
    packGroups: List<PackGroup>,
    /** 还要付（不含手续费）；没算好是 null */
    payable: Long?,
    options: List<PayOption>,
    option: PayOption?,
    onOption: (PayOption) -> Unit,
    error: String?,
    paying: Boolean,
    onPay: () -> Unit,
    onTopUp: (Long) -> Unit,
) {
    val addon = (pick as? Pick.Addon)?.let { ShopLogic.addonFor(d.account, currency, System.currentTimeMillis() / 1000) }
    val cnyAddon = pick is Pick.Addon && currency == "CNY"
    val packGroup = (pick as? Pick.Pack)?.let { p -> packGroups.firstOrNull { it.holds(p.planId) } }
    val fee = (option as? PayOption.Classic)?.method?.fee(payable ?: 0) ?: 0
    val promoAllowed = (addon?.allowCoupon ?: true) && !promoOff

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(14.dp)) {
                    val title = when (pick) {
                        is Pick.Plan -> d.plans.firstOrNull { it.id == pick.planId }?.displayName(english).orEmpty() + " · " + periodName(pick.period)
                        is Pick.Addon -> stringResource(R.string.fatbee_shop_addon_line, pick.units * (addon?.unitGb ?: 0))
                        is Pick.Pack -> packName(packGroup, pick, english)
                    }
                    val price = if (cnyAddon) payable else quote?.price
                    Line(title, price?.let { Money.format(it, currency) } ?: "…", bold = true)
                    // 买的是多少流量、能用多久
                    if (pick is Pick.Pack) {
                        val gb = (if (pick.custom) pick.gb?.toLong() else packGroup?.packs?.firstOrNull { it.id == pick.planId }?.gb) ?: 0
                        val bonus = quote?.bonusGb ?: 0
                        Fact(
                            say(d.layout, "buy.list.data", R.string.fatbee_pack_data),
                            if (bonus > 0) say(d.layout, "buy.list.untilUsedBonus", R.string.fatbee_pack_until_used_bonus, "total" to gb + bonus, "n" to gb, "x" to bonus)
                            else say(d.layout, "buy.list.untilUsed", R.string.fatbee_pack_until_used, "n" to gb),
                        )
                        Fact(say(d.layout, "buy.list.validity", R.string.fatbee_pack_validity), say(d.layout, "buy.list.never", R.string.fatbee_pack_never))
                    }
                    if (pick is Pick.Plan && (quote?.bonusGb ?: 0) > 0) d.plans.firstOrNull { it.id == pick.planId }?.transferGb?.let { gb ->
                        Fact(say(d.layout, "buy.list.data", R.string.fatbee_pack_data), monthlyText(d.layout, gb, quote?.bonusGb ?: 0))
                    }
                    quote?.let { q ->
                        when (q.changeKind) {
                            "queue" -> q.startsAt?.let { Line(stringResource(R.string.fatbee_shop_starts_at, date(it)), "", muted = true) }
                            "upgrade" -> Line(stringResource(R.string.fatbee_shop_upgrade), "", muted = true)
                        }
                        if (q.upgradeCredit > 0) Line(stringResource(R.string.fatbee_shop_upgrade_credit), "−" + Money.format(q.upgradeCredit, currency).removePrefix("−"), muted = true)
                        if (q.discount > 0) {
                            val label = if (q.autoPromo) say(d.layout, "buyCn.promo", R.string.fatbee_pack_promo, "code" to q.promoCode.orEmpty()) else when (q.discountSource) {
                                "sale" -> say(d.layout, "buy.saleDiscount", R.string.fatbee_pack_sale_discount)
                                "vip" -> stringResource(R.string.fatbee_shop_vip_discount)
                                "both" -> stringResource(R.string.fatbee_shop_both_discount)
                                else -> stringResource(R.string.fatbee_shop_promo_discount)
                            }
                            Line(label, "−" + Money.format(q.discount, currency), muted = true)
                        }
                    }

                    if (promoAllowed) {
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = promo,
                                onValueChange = onPromo,
                                label = { Text(stringResource(R.string.fatbee_shop_promo)) },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            OutlinedButton(onClick = onApplyPromo, enabled = !quoting && !cnyAddon && promo.isNotBlank(), shape = RoundedCornerShape(12.dp)) {
                                Text(stringResource(R.string.fatbee_shop_promo_apply))
                            }
                        }
                        val promoMsg = quote?.let { q ->
                            when {
                                q.promoErrorZh != null || q.promoErrorEn != null -> pickText(q.promoErrorZh.orEmpty(), q.promoErrorEn.orEmpty(), english) to false
                                q.autoPromo -> null   // 自动带的码已经写在优惠那一行
                                q.promoApplied -> stringResource(R.string.fatbee_shop_promo_ok, q.promoCode.orEmpty()) to true
                                q.promoNoteZh != null || q.promoNoteEn != null -> pickText(q.promoNoteZh.orEmpty(), q.promoNoteEn.orEmpty(), english) to true
                                else -> null
                            }
                        }
                        promoMsg?.let { (text, ok) ->
                            Text(text, fontSize = 12.5.sp, color = if (ok) Good else MaterialTheme.colorScheme.error)
                        }
                        if (cnyAddon) {
                            Text(stringResource(R.string.fatbee_shop_cny_addon_promo), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (fee > 0) Line(stringResource(R.string.fatbee_shop_fee), "+" + Money.format(fee, currency), muted = true)
                    HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    Line(stringResource(R.string.fatbee_shop_to_pay), payable?.let { Money.format(it + fee, currency) } ?: "…", bold = true, big = true)
                }
            }

            // 手上有套餐的会员买流量包：先用哪个，说清楚
            if (pick is Pick.Pack && quote?.packMode == "add") {
                Spacer(Modifier.height(8.dp))
                Text(say(d.layout, "buyCn.addNote", R.string.fatbee_pack_add_note), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            if (cnyAddon && (d.summary.balances["CNY"] ?: 0) > 0 && addon?.allowBalance == true) {
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.fatbee_shop_cny_addon_balance), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Spacer(Modifier.height(14.dp))
            Text(stringResource(R.string.fatbee_shop_methods), fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            if (options.isEmpty()) {
                Text(stringResource(R.string.fatbee_shop_no_methods), color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
            }
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
                    options.forEachIndexed { i, o ->
                        if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        MethodRow(o, cents = payable ?: 0, selected = o == option, english = english, layout = d.layout) { onOption(o) }
                    }
                }
            }
            OverLimit(options, payable ?: 0, d.layout, english, Modifier.padding(top = 10.dp), onTopUp)
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.fatbee_shop_pay_note), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // 扫码后付不了怎么办（站长 12-11 定）
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.fatbee_shop_pay_fail_hint), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

            if (!error.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    when (error) {
                        "unavailable" -> stringResource(R.string.fatbee_shop_unavailable)
                        "cancelled" -> stringResource(R.string.fatbee_shop_order_cancelled)
                        else -> error
                    },
                    color = MaterialTheme.colorScheme.error, fontSize = 13.sp,
                )
            }
            Spacer(Modifier.height(16.dp))
        }
        val canPay = !quoting && payable != null && option != null && (cnyAddon || quote != null)
        BottomBar(
            left = stringResource(R.string.fatbee_shop_to_pay),
            amount = payable?.let { Money.format(it + fee, currency) },
            button = when {
                payable == 0L -> stringResource(R.string.fatbee_shop_get_free)
                option == null -> stringResource(R.string.fatbee_shop_checkout)
                else -> stringResource(R.string.fatbee_shop_pay_with, methodLabel(option, english))
            },
            enabled = canPay && !paying,
            busy = paying || quoting,
            onClick = onPay,
        )
    }
}

@Composable
private fun MethodRow(o: PayOption, cents: Long, selected: Boolean, english: Boolean, layout: BuyLayout?, onClick: () -> Unit) {
    val method = (o as? PayOption.Classic)?.method
    // cents 是应付（不含手续费）：满了单笔上限的变灰、点不了
    val refused = method != null && PayRules.refused(method, cents)
    Row(
        Modifier.fillMaxWidth().clickable(enabled = !refused, onClick = onClick).padding(vertical = 12.dp).alpha(if (refused) 0.55f else 1f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(methodLabel(o, english), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.fatbee_shop_external), fontSize = 10.5.sp, color = Color(0xFF3949AB),
                    modifier = Modifier.background(Color(0xFFEEF2FF), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 1.dp))
            }
            if (o is PayOption.Classic) {
                val m = o.method
                val note = layout?.methodNotes?.get(m.id)?.let { pickText(it.first, it.second, english) }
                    ?.takeUnless { it.contains("{percent}") && (m.feePercent <= 0.0 || PayRules.feeWaived(m, cents)) }
                    ?.replace("{percent}", trimNumber(m.feePercent))
                val feeText = if ((m.feePercent > 0 || m.feeFixed > 0) && !PayRules.feeWaived(m, cents)) stringResource(R.string.fatbee_shop_fee_percent, trimNumber(m.feePercent)) else null
                if (refused) Text(say(layout, "buy.methodLimit", R.string.fatbee_pack_method_limit, "amount" to PayRules.yuan(m.maxAmount ?: 0)), fontSize = 11.5.sp, color = MaterialTheme.colorScheme.error)
                else (note ?: feeText)?.let { Text(it, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        Box(
            Modifier.size(22.dp)
                .background(Color.Transparent, CircleShape)
                .then(Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                shape = CircleShape,
                color = Color.Transparent,
                border = BorderStroke(if (selected) 6.dp else 2.dp, if (selected) Honey else MaterialTheme.colorScheme.outline),
                modifier = Modifier.size(20.dp),
            ) {}
        }
    }
}

// ============================== 第 3 页：等付款结果 ==============================

@Composable
private fun WaitingStep(
    source: ShopSource,
    tradeNo: String,
    qr: Boolean,
    onReopen: (() -> Unit)?,
    onPaid: () -> Unit,
    onWebOrders: () -> Unit,
    onCancelled: () -> Unit,
    onHome: () -> Unit,
) {
    var status by remember { mutableStateOf<Int?>(null) }
    var cancelling by remember { mutableStateOf(false) }
    var checkNow by remember { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()

    // 页面在前台时每 3 秒查一次（从付款页回来马上查）
    LaunchedEffect(tradeNo, checkNow) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val s = runCatching { withContext(Dispatchers.IO) { source.check(tradeNo) } }.getOrNull()
                status = s
                if (s != null && OrderStatus.isPaid(s)) {
                    onPaid()
                    return@repeatOnLifecycle
                }
                if (s == OrderStatus.CANCELLED || s == OrderStatus.DISCOUNTED) return@repeatOnLifecycle
                delay(3000)
            }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(48.dp))
        val cancelled = status == OrderStatus.CANCELLED || status == OrderStatus.DISCOUNTED
        if (cancelled) {
            Text("✕", fontSize = 44.sp, color = MaterialTheme.colorScheme.error)
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.fatbee_shop_order_cancelled), fontSize = 20.sp, fontWeight = FontWeight.Bold)
        } else {
            CircularProgressIndicator(color = Honey, strokeWidth = 6.dp, modifier = Modifier.size(72.dp))
            Spacer(Modifier.height(20.dp))
            Text(stringResource(R.string.fatbee_shop_waiting), fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(if (qr) R.string.fatbee_shop_waiting_qr else R.string.fatbee_shop_waiting_text),
                fontSize = 13.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.fatbee_shop_pay_fail_hint), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.fatbee_shop_trade_no, tradeNo), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(28.dp))

        if (!cancelled) {
            Button(onClick = { checkNow++ }, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().height(50.dp)) {
                Text(stringResource(R.string.fatbee_shop_i_paid), fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(10.dp))
            if (onReopen != null) {
                OutlinedButton(onClick = onReopen, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().height(50.dp)) {
                    Text(stringResource(R.string.fatbee_shop_reopen))
                }
            } else {
                OutlinedButton(onClick = onWebOrders, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().height(50.dp)) {
                    Text(stringResource(R.string.fatbee_shop_pay_on_web))
                }
            }
            Spacer(Modifier.height(4.dp))
            TextButton(
                enabled = !cancelling,
                onClick = {
                    cancelling = true
                    scope.launch {
                        val ok = runCatching { withContext(Dispatchers.IO) { source.cancel(tradeNo) } }.isSuccess
                        cancelling = false
                        if (ok) onCancelled() else checkNow++
                    }
                },
            ) { Text(stringResource(R.string.fatbee_shop_cancel_order), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        } else {
            Button(onClick = onCancelled, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().height(50.dp)) {
                Text(stringResource(R.string.fatbee_shop_buy_again), fontWeight = FontWeight.Bold)
            }
        }
        TextButton(onClick = onHome) { Text(stringResource(R.string.fatbee_shop_home)) }
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.fatbee_shop_paid_but), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DoneStep(source: ShopSource, onHome: () -> Unit) {
    var info by remember { mutableStateOf(FatbeeSession.lastInfo()) }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { runCatching { source.afterPaid() } }
        info = FatbeeSession.lastInfo()
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(56.dp))
        Box(Modifier.size(84.dp).background(Color(0xFFE8F7EE), CircleShape), contentAlignment = Alignment.Center) {
            Text("✓", fontSize = 44.sp, color = Good, fontWeight = FontWeight.Black)
        }
        Spacer(Modifier.height(18.dp))
        Text(stringResource(R.string.fatbee_shop_done), fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.height(8.dp))
        info?.let { i ->
            val line = listOfNotNull(
                i.planName,
                i.expiredAt?.let { stringResource(R.string.fatbee_me_expires, date(it)) },
            ).joinToString(" · ")
            if (line.isNotEmpty()) Text(line, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(14.dp))
        Text(
            stringResource(R.string.fatbee_shop_done_tip),
            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Spacer(Modifier.height(28.dp))
        Button(
            onClick = onHome,
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.onSurface, contentColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth().height(50.dp),
        ) { Text(stringResource(R.string.fatbee_shop_home), fontWeight = FontWeight.Bold) }
    }
}

// ============================== 小部件 ==============================

@Composable
private fun LoadFailed(message: String, onRetry: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(message, color = MaterialTheme.colorScheme.error)
        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = onRetry) { Text(stringResource(R.string.fatbee_retry)) }
    }
}

@Composable
private fun NothingToBuy(onWeb: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(stringResource(R.string.fatbee_shop_no_plans), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = onWeb) { Text(stringResource(R.string.fatbee_shop_more_on_web)) }
    }
}

@Composable
private fun BottomBar(left: String, amount: String?, button: String, enabled: Boolean, busy: Boolean, onClick: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 6.dp) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(left, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (amount != null) Text(amount, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
            }
            Spacer(Modifier.width(10.dp))
            Button(
                onClick = onClick,
                enabled = enabled,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Honey, contentColor = Color(0xFF14130F)),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                modifier = Modifier.widthIn(min = 120.dp),
            ) {
                if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color(0xFF14130F))
                else Text(button, fontWeight = FontWeight.ExtraBold, maxLines = 1)
            }
        }
    }
}

@Composable
private fun Line(label: String, value: String, bold: Boolean = false, muted: Boolean = false, big: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            label, modifier = Modifier.weight(1f),
            fontSize = if (big) 17.sp else 14.sp,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            color = if (muted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
        )
        Text(
            value,
            fontSize = if (big) 18.sp else 14.sp,
            fontWeight = if (bold) FontWeight.ExtraBold else FontWeight.Normal,
            color = if (muted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun Badge(text: String, color: Color) {
    Spacer(Modifier.width(6.dp))
    Text(
        text, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = color,
        modifier = Modifier.background(color.copy(alpha = 0.12f), RoundedCornerShape(6.dp)).padding(horizontal = 7.dp, vertical = 2.dp),
    )
}

@Composable
private fun periodName(key: String): String = stringResource(
    when (key) {
        "monthly" -> R.string.fatbee_period_monthly
        "quarterly" -> R.string.fatbee_period_quarterly
        "half_yearly" -> R.string.fatbee_period_half_yearly
        "yearly" -> R.string.fatbee_period_yearly
        "two_yearly" -> R.string.fatbee_period_two_yearly
        "three_yearly" -> R.string.fatbee_period_three_yearly
        else -> R.string.fatbee_shop_addon_title
    }
)

/** 分档按钮上的字：正好“一档高端、一档标准”时用站长定的叫法，别的情况用后台填的档名 */
@Composable
private fun tabName(col: ShopLogic.Column, all: List<ShopLogic.Column>, english: Boolean): String {
    val simple = all.size == 2 && all.count { it.tier?.dark == true } == 1
    return when {
        simple && col.tier?.dark == true -> stringResource(R.string.fatbee_shop_tab_premium)
        simple -> stringResource(R.string.fatbee_shop_tab_standard)
        col.tier != null -> pickText(col.tier.nameZh, col.tier.nameEn, english)
        else -> stringResource(R.string.fatbee_shop_tab_other)
    }
}

@Composable
private fun currencyName(c: String): String = when (c) {
    "CNY" -> stringResource(R.string.fatbee_currency_cny)
    "CAD" -> stringResource(R.string.fatbee_currency_cad)
    "USD" -> stringResource(R.string.fatbee_currency_usd)
    else -> "${Money.symbol(c).trim()} $c"
}

@Composable
private fun methodLabel(o: PayOption?, english: Boolean): String = when (o) {
    is PayOption.Classic -> o.method.name
    null -> "—"
}

private fun pickText(zh: String, en: String, english: Boolean): String =
    (if (english) en.ifBlank { zh } else zh.ifBlank { en }).trim()

private fun trimNumber(d: Double): String = if (d == Math.floor(d)) d.toLong().toString() else d.toString()

private fun date(epochSec: Long): String = Instant.ofEpochSecond(epochSec).atZone(ZoneId.systemDefault()).toLocalDate().toString()

