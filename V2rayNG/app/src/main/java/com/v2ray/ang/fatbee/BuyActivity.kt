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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.R
import com.v2ray.ang.ui.base.BaseComponentActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
 * 不做余额抵扣、预充值（这些在网页上用）。付钱那一步跳到支付宝 / 微信（易支付页）。App 只收易支付、只用人民币（站长 12-10 定，和 iPhone 版一样）。
 */
class BuyActivity : BaseComponentActivity() {

    companion object {
        /** 调试版截图用：打开演示数据（正式版忽略） */
        const val EXTRA_DEMO = "fatbee_demo"

        /** 调试版的演示页打开时设成 true：之后打开的购买页也用演示数据（正式版忽略） */
        @Volatile
        var demoNext = false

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
        runCatching { Class.forName("com.v2ray.ang.fatbee.DemoShop").getField("INSTANCE").get(null) as ShopSource }.getOrDefault(RealShop)
}

/** 选中的东西：一个套餐的某个周期，或者流量补充包几份 */
private sealed interface Pick {
    data class Plan(val planId: Int, val period: String) : Pick
    data class Addon(val units: Int) : Pick
}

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

@Composable
private fun BuyScreen(
    source: ShopSource,
    onBack: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onOpenWebShop: (CoroutineScope) -> Unit,
    onOpenWebOrders: (CoroutineScope) -> Unit,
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
    var option by remember { mutableStateOf<PayOption?>(null) }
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
            val available = ShopLogic.currencies(loaded.summary, loaded.cnyMethods)
            if (currency == null || currency !in available) currency = ShopLogic.defaultCurrency(available, english)
        } catch (e: IOException) {
            loadError = errorText(e)
        }
    }

    val d = data
    val cur = currency

    // 选中的东西变了：重新算价（流量补充包人民币没有算价接口，直接按单价 × 份数显示）
    fun requote(newPromo: String = promo, keepError: Boolean = false) {
        val p = pick ?: return
        val c = cur ?: return
        // 重新算价 = 选的套餐、周期或促销码可能变了：换一个下单凭证。
        // 不换的话，上一次下单如果是“超时但面板其实已经下好”，这一次会被面板当成重复点击，拿回旧的那一笔去付款
        clientToken = FatbeeShop.newClientToken()
        quoting = true
        if (!keepError) error = null
        scope.launch {
            try {
                val q = withContext(Dispatchers.IO) {
                    when (p) {
                        is Pick.Plan -> source.quote(p.planId, p.period, c, newPromo)
                        is Pick.Addon -> if (c == "CNY") null
                        else source.quote(d!!.account!!.planId!!, "reset_traffic", c, newPromo, "addon", p.units)
                    }
                }
                quote = q
                // 面板说码不存在：清掉，免得下单时被拦
                if (q?.promoErrorCode == "promo.not_found") promo = ""
            } catch (e: XboardException) {
                if (e.code?.startsWith("promo.") == true && newPromo.isNotEmpty()) {
                    promo = ""
                    error = errorText(e)
                    requote("", keepError = true)
                    return@launch
                }
                error = errorText(e)
                quote = null
            } catch (e: IOException) {
                error = errorText(e)
                quote = null
            } finally {
                quoting = false
            }
        }
    }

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
            ?: (opt as? PayOption.Classic)?.method?.id
            ?: d?.cnyMethods?.firstOrNull()?.id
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
        val opt = option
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
                        val placed = if (p is Pick.Addon) source.order(q, clientToken, "addon", p.units) else source.order(q, clientToken)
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
                        onNext = {
                            val opts = if (pick is Pick.Addon) ShopLogic.addonOptions(d.summary, cur, d.cnyMethods) else ShopLogic.options(d.summary, cur, d.cnyMethods)
                            option = option?.takeIf { it in opts } ?: opts.firstOrNull()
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
                        option = option, onOption = { option = it },
                        error = error, paying = paying, onPay = ::pay,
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
                    val opts = d?.let { ShopLogic.options(it.summary, order.currency, it.cnyMethods) }.orEmpty()
                    payExisting(order, option?.takeIf { it in opts } ?: opts.firstOrNull())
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
    onPick: (Pick) -> Unit,
    onNext: () -> Unit,
    onWebShop: () -> Unit,
) {
    val available = ShopLogic.currencies(d.summary, d.cnyMethods)
    // 分档做成页面顶上的按钮（站长 12-11 定）：高端排最前，进页面先看到高端，会员可以点到标准
    val columns = ShopLogic.tabs(ShopLogic.columns(d.plans, d.summary, currency, d.layout))
    val tabbed = columns.size > 1
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val shown = if (tabbed) listOfNotNull(columns.getOrNull(tab) ?: columns.firstOrNull()) else columns
    val addon = ShopLogic.addonFor(d.account, currency, System.currentTimeMillis() / 1000)
    val currentPlan = d.account?.planId

    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        ) {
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

            shown.forEach { col ->
                // 顶上已经有分档按钮时，不再重复写档名
                if (!tabbed) col.tier?.let { t ->
                    Spacer(Modifier.height(14.dp))
                    Text(pickText(t.nameZh, t.nameEn, english), fontWeight = FontWeight.Bold, fontSize = 15.sp)
                }
                col.plans.forEach { plan ->
                    Spacer(Modifier.height(10.dp))
                    PlanCard(
                        plan = plan, summary = d.summary, currency = currency, english = english,
                        current = plan.id == currentPlan, popular = plan.id == d.layout?.popularPlanId,
                        selectedPeriod = (pick as? Pick.Plan)?.takeIf { it.planId == plan.id }?.period,
                        onPick = { period -> onPick(Pick.Plan(plan.id, period)) },
                    )
                }
            }
            if (columns.isEmpty()) {
                Spacer(Modifier.height(24.dp))
                Text(stringResource(R.string.fatbee_shop_no_plans), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            if (addon != null) {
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
            null -> null
        }
        BottomBar(
            left = summaryLine?.first ?: stringResource(R.string.fatbee_shop_pick_first),
            amount = summaryLine?.second?.let { Money.format(it, currency) },
            button = stringResource(R.string.fatbee_shop_checkout),
            enabled = summaryLine != null,
            busy = false,
            onClick = onNext,
        )
    }
}

@Composable
private fun PlanCard(
    plan: ShopPlan,
    summary: ShopSummary,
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
            }
            val facts = listOfNotNull(
                plan.transferGb?.takeIf { it > 0 }?.let { stringResource(R.string.fatbee_shop_gb_month, it) },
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
    option: PayOption?,
    onOption: (PayOption) -> Unit,
    error: String?,
    paying: Boolean,
    onPay: () -> Unit,
) {
    val addon = (pick as? Pick.Addon)?.let { ShopLogic.addonFor(d.account, currency, System.currentTimeMillis() / 1000) }
    val cnyAddon = pick is Pick.Addon && currency == "CNY"
    val options = if (pick is Pick.Addon) ShopLogic.addonOptions(d.summary, currency, d.cnyMethods) else ShopLogic.options(d.summary, currency, d.cnyMethods)
    // 还要付（不含手续费）：人民币补充包没有算价接口，按单价 × 份数
    val payable: Long? = when {
        cnyAddon -> addon?.unitCents(currency)?.let { it * (pick as Pick.Addon).units }
        else -> quote?.payable
    }
    val fee = (option as? PayOption.Classic)?.method?.fee(payable ?: 0) ?: 0
    val promoAllowed = addon?.allowCoupon ?: true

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
                    }
                    val price = if (cnyAddon) payable else quote?.price
                    Line(title, price?.let { Money.format(it, currency) } ?: "…", bold = true)
                    quote?.let { q ->
                        when (q.changeKind) {
                            "queue" -> q.startsAt?.let { Line(stringResource(R.string.fatbee_shop_starts_at, date(it)), "", muted = true) }
                            "upgrade" -> Line(stringResource(R.string.fatbee_shop_upgrade), "", muted = true)
                        }
                        if (q.upgradeCredit > 0) Line(stringResource(R.string.fatbee_shop_upgrade_credit), "−" + Money.format(q.upgradeCredit, currency).removePrefix("−"), muted = true)
                        if (q.discount > 0) {
                            val label = when (q.discountSource) {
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
                        MethodRow(o, selected = o == option, english = english, notes = d.layout?.methodNotes.orEmpty()) { onOption(o) }
                    }
                }
            }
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
                else -> stringResource(R.string.fatbee_shop_pay_with, methodLabel(option, english))
            },
            enabled = canPay && !paying,
            busy = paying || quoting,
            onClick = onPay,
        )
    }
}

@Composable
private fun MethodRow(o: PayOption, selected: Boolean, english: Boolean, notes: Map<Int, Pair<String, String>>, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(methodLabel(o, english), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.fatbee_shop_external), fontSize = 10.5.sp, color = Color(0xFF3949AB),
                    modifier = Modifier.background(Color(0xFFEEF2FF), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 1.dp))
            }
            if (o is PayOption.Classic) {
                val m = o.method
                val note = notes[m.id]?.let { pickText(it.first, it.second, english) }
                    ?.takeUnless { it.contains("{percent}") && m.feePercent <= 0.0 }
                    ?.replace("{percent}", trimNumber(m.feePercent))
                val feeText = if (m.feePercent > 0 || m.feeFixed > 0) stringResource(R.string.fatbee_shop_fee_percent, trimNumber(m.feePercent)) else null
                (note ?: feeText)?.let { Text(it, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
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

