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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import com.v2ray.ang.extension.toast
import com.v2ray.ang.ui.base.BaseComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * “我的 → 我的背包/返佣”（跟会员中心菜单同名）：上面是站长发的流量重置卡，点一下就用，不用输码；下面是推荐码和返佣概况（ReferralSection）。
 * 步骤跟会员中心的那张卡（MyGift.vue）一样：点“立即使用”先重新读一遍 → 用得少的先提醒 → 确认 → 用掉。
 */
class GiftsActivity : BaseComponentActivity() {

    companion object {
        fun open(context: Context) = context.startActivity(Intent(context, GiftsActivity::class.java))
    }

    @Composable
    override fun ScreenContent() = GiftsScreen(onBack = { finish() })
}

/** 这一页的每一句话：后台 app-config 的 gifts.[part] 写了就用后台的，没写用内置的。两边的代号都是 {used} 这种写法 */
internal enum class GiftText(val part: String, val builtIn: Int) {
    TITLE("title", R.string.fatbee_gifts_title),
    DESC("desc", R.string.fatbee_gifts_desc),
    EMPTY("empty", R.string.fatbee_gifts_empty),
    UNSEEN("unseen", R.string.fatbee_gifts_unseen),
    EFFECT("effect", R.string.fatbee_gifts_effect),
    EFFECT_OTHER("effect_other", R.string.fatbee_gifts_effect_other),
    EXTEND("extend", R.string.fatbee_gifts_extend),
    ONCE("once", R.string.fatbee_gifts_once),
    MANY("many", R.string.fatbee_gifts_many),
    TERMS("terms", R.string.fatbee_gifts_terms),
    TERMS_NO_DATE("terms_no_date", R.string.fatbee_gifts_terms_no_date),
    EXPIRED("expired", R.string.fatbee_gifts_expired),
    RENEW("renew", R.string.fatbee_gifts_renew),
    USE("use", R.string.fatbee_gifts_use),
    LOW_TITLE("low_title", R.string.fatbee_gifts_low_title),
    LOW_BODY("low_body", R.string.fatbee_gifts_low_body),
    LOW_WAIT("low_wait", R.string.fatbee_gifts_low_wait),
    LOW_CONTINUE("low_continue", R.string.fatbee_gifts_low_continue),
    CONFIRM_TITLE("confirm_title", R.string.fatbee_gifts_confirm_title),
    CONFIRM_RESET("confirm_reset", R.string.fatbee_gifts_confirm_reset),
    CONFIRM_OTHER("confirm_other", R.string.fatbee_gifts_confirm_other),
    CONFIRM_EXTEND("confirm_extend", R.string.fatbee_gifts_confirm_extend),
    CONFIRM_LEFT("confirm_left", R.string.fatbee_gifts_confirm_left),
    CONFIRM("confirm", R.string.fatbee_gifts_confirm),
    CANCEL("cancel", R.string.fatbee_gifts_cancel),
    DONE("done", R.string.fatbee_gifts_done),
    DONE_OTHER("done_other", R.string.fatbee_gifts_done_other),
    DONE_EXTEND("done_extend", R.string.fatbee_gifts_done_extend),
    FAILED("failed", R.string.fatbee_gifts_failed),
    CHANGED("changed", R.string.fatbee_gifts_changed),
    NO_GAIN("no_gain", R.string.fatbee_gifts_no_gain),
    CYCLE("cycle", R.string.fatbee_gifts_cycle),
    ERROR("error", R.string.fatbee_gifts_error),
    LOAD_FAILED("load_failed", R.string.fatbee_gifts_load_failed),
    RETRY("retry", R.string.fatbee_gifts_retry),
}

/** 入口和页面叫什么：重置卡那块在（[cards]），叫“我的背包/返佣”；只剩返佣，就叫“邀请返利”，跟网页一样 */
internal fun giftsTitle(context: Context, config: AppFeatureConfig, cards: Boolean): String =
    if (cards) giftText(context, config, GiftText.TITLE) else referralText(context, config, ReferralText.TITLE)

/** 弹窗和提示不在 Composable 里拼字，所以直接拿 context */
internal fun giftText(context: Context, config: AppFeatureConfig, text: GiftText, values: Map<String, String> = emptyMap()): String =
    FatbeeFeatures.fill(FatbeeFeatures.text(config, Feature.GIFTS, text.part) ?: context.getString(text.builtIn), values)

private val Honey = Color(0xFFF5B800)
private val HoneyPale = Color(0xFFFFF4CC)
private val HoneyInk = Color(0xFF3D2E00)

private enum class Asking { LOW, CONFIRM }

@Composable
private fun GiftsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val config by FatbeeFeatures.config.collectAsState()
    val state by FatbeeGifts.state.collectAsState()
    val unseen by FatbeeGifts.unseen.collectAsState()
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    /** 点的时候发现张数变了：这次不弹确认，卡片上写明，请会员看清再点 */
    var changed by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf<Asking?>(null) }
    /** 弹确认那一刻的卡：弹窗里写的张数、交给面板核对的张数都是它的 */
    var confirming by remember { mutableStateOf<GiftCard?>(null) }

    fun say(text: GiftText, vararg values: Pair<String, String>) = giftText(context, config, text, values.toMap())
    suspend fun load() {
        failed = !withContext(Dispatchers.IO) { FatbeeGifts.refresh() }
        loading = false
    }
    // 打开时读一次；去官网续费回来也重新读，不然还写着“先续费”
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { if (!busy) scope.launch { load() } }

    val card = (state as? FatbeeGifts.State.On)?.card
    val cards = FatbeeGifts.blockShown(config, state, waiting = loading || failed)
    // 会员真的看到这张卡了，才告诉面板“看过了”
    LaunchedEffect(card?.id, card?.left, card?.usable, unseen, loading, failed) {
        if (card != null && !loading && !failed && config.show(Feature.GIFTS) && FatbeeGifts.shouldMarkSeen(card, unseen)) {
            withContext(Dispatchers.IO) { FatbeeGifts.markSeen(card) }
        }
    }

    /** 弹窗里要写“现在已用多少、还剩几张”，打开前重新读一次 */
    fun ask(seen: GiftCard) {
        if (busy) return
        busy = true
        scope.launch {
            load()
            busy = false
            if (failed) {
                context.toast(say(GiftText.LOAD_FAILED), long = true)
                return@launch
            }
            val fresh = (FatbeeGifts.state.value as? FatbeeGifts.State.On)?.card
            val step = FatbeeGifts.nextStep(seen, fresh)
            changed = step == FatbeeGifts.Step.CHANGED
            when (step) {
                FatbeeGifts.Step.GONE -> context.toast(say(GiftText.FAILED), long = true)
                FatbeeGifts.Step.WAIT -> context.toast(fresh?.wait.orEmpty(), long = true)
                FatbeeGifts.Step.CHANGED -> context.toast(say(GiftText.CHANGED), long = true)
                FatbeeGifts.Step.RENEW -> Unit   // 卡片上已经换成“先续费再使用”
                FatbeeGifts.Step.LOW -> {
                    confirming = fresh
                    asking = Asking.LOW
                }
                FatbeeGifts.Step.CONFIRM -> {
                    confirming = fresh
                    asking = Asking.CONFIRM
                }
            }
        }
    }

    fun use(target: GiftCard) {
        if (busy) return
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) { FatbeeGifts.redeem(target) }
            // 说不准用没用成：提示里请会员看剩余张数，所以张数一定要是刚读到的；读不到就显示“没有读到，重试”，不留旧张数
            if ((result as? FatbeeGifts.Redeemed.Refused)?.why == FatbeeGifts.Refusal.ERROR) load()
            busy = false
            asking = null
            changed = (result as? FatbeeGifts.Redeemed.Refused)?.why == FatbeeGifts.Refusal.CHANGED
            context.toast(
                when (result) {
                    FatbeeGifts.Redeemed.Done -> when {
                        target.extendDays > 0 -> say(GiftText.DONE_EXTEND, "days" to target.extendDays.toString())
                        target.reset -> say(GiftText.DONE)
                        else -> say(GiftText.DONE_OTHER)
                    }
                    is FatbeeGifts.Redeemed.Refused -> when (result.why) {
                        FatbeeGifts.Refusal.EXPIRED -> say(GiftText.EXPIRED)
                        FatbeeGifts.Refusal.UNAVAILABLE -> say(GiftText.FAILED)
                        FatbeeGifts.Refusal.CHANGED -> say(GiftText.CHANGED)
                        FatbeeGifts.Refusal.NO_GAIN -> say(GiftText.NO_GAIN)
                        FatbeeGifts.Refusal.CYCLE -> say(GiftText.CYCLE)
                        FatbeeGifts.Refusal.WAIT -> result.message ?: say(GiftText.ERROR)
                        FatbeeGifts.Refusal.ERROR -> say(GiftText.ERROR)
                    }
                },
                long = true,
            )
        }
    }

    FeaturePage(giftsTitle(context, config, cards), onBack = onBack) {
        if (cards) {
            Text(
                say(GiftText.DESC), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
            when {
                failed -> Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(say(GiftText.LOAD_FAILED), fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = {
                        failed = false
                        loading = true
                        scope.launch { load() }
                    }) { Text(say(GiftText.RETRY), fontWeight = FontWeight.Bold) }
                }
                card != null -> GiftCardView(
                    card, busy = busy && asking == null, changed = changed, say = { text, values -> giftText(context, config, text, values) },
                    onUse = { ask(card) }, onRenew = { FatbeeBuy.open(context) },
                )
                loading -> Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Honey) }
                else -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text(say(GiftText.EMPTY), fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (config.show(Feature.INVITE)) ReferralSection(config)
    }

    val target = confirming
    if (target != null) when (asking) {
        Asking.LOW -> GiftDialog(
            title = say(GiftText.LOW_TITLE), busy = false,
            yes = say(GiftText.LOW_CONTINUE), no = say(GiftText.LOW_WAIT),
            onYes = { asking = Asking.CONFIRM }, onNo = { asking = null },
        ) { Text(say(GiftText.LOW_BODY, "used" to FatbeeGifts.gb(target.used))) }

        Asking.CONFIRM -> GiftDialog(
            title = say(GiftText.CONFIRM_TITLE), busy = busy,
            yes = say(GiftText.CONFIRM), no = say(GiftText.CANCEL),
            onYes = { use(target) }, onNo = { if (!busy) asking = null },
        ) {
            Text(giftName(target), fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Text(
                when {
                    target.extendDays > 0 -> say(GiftText.CONFIRM_EXTEND, "days" to target.extendDays.toString())
                    target.reset -> say(GiftText.CONFIRM_RESET, "used" to FatbeeGifts.gb(target.used))
                    else -> say(GiftText.CONFIRM_OTHER)
                }
            )
            Spacer(Modifier.height(8.dp))
            Text(
                say(GiftText.CONFIRM_LEFT, "before" to target.left.toString(), "after" to (target.left - 1).toString()),
                fontSize = 13.sp, fontWeight = FontWeight.Medium,
            )
        }

        null -> Unit
    }
}

private fun giftName(card: GiftCard): String = card.name.pick(FatbeeLang.current()).orEmpty()

@Composable
private fun GiftCardView(
    card: GiftCard,
    busy: Boolean,
    changed: Boolean,
    say: (GiftText, Map<String, String>) -> String,
    onUse: () -> Unit,
    onRenew: () -> Unit,
) {
    val lang = FatbeeLang.current()
    val none = emptyMap<String, String>()
    val effect = when {
        card.extendDays > 0 -> say(GiftText.EXTEND, mapOf("days" to card.extendDays.toString()))
        card.reset -> say(GiftText.EFFECT, none)
        else -> card.description.pick(lang) ?: say(GiftText.EFFECT_OTHER, none)
    }
    val times = if (card.total > 1) say(GiftText.MANY, mapOf("total" to card.total.toString(), "left" to card.left.toString())) else say(GiftText.ONCE, none)
    val terms = when {
        // “请在套餐到期前使用”对已经到期的说不通，只写张数
        card.extendDays > 0 -> times
        card.expiresOn != null -> say(GiftText.TERMS, mapOf("times" to times, "date" to FatbeeGifts.date(card.expiresOn, lang)))
        else -> say(GiftText.TERMS_NO_DATE, mapOf("times" to times))
    }
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, Honey),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).background(HoneyPale, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                    Text("🎟️", fontSize = 24.sp)
                }
                Spacer(Modifier.width(12.dp))
                Text(giftName(card), fontSize = 17.sp, fontWeight = FontWeight.Bold, lineHeight = 23.sp, modifier = Modifier.weight(1f))
                Text(
                    "× ${card.left}", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = HoneyInk,
                    modifier = Modifier.background(HoneyPale, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(effect, fontSize = 15.sp, lineHeight = 22.sp)
            Spacer(Modifier.height(4.dp))
            Text(terms, fontSize = 13.sp, lineHeight = 19.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // 现在的状态：要先续费 / 还要等几天 / 张数刚变过
            val status = if (card.needsRenew) say(GiftText.EXPIRED, none) else card.wait
            listOfNotNull(status, if (changed) say(GiftText.CHANGED, none) else null).forEach {
                Spacer(Modifier.height(8.dp))
                Text(it, fontSize = 13.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = if (card.needsRenew) onRenew else onUse,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Honey, contentColor = Color(0xFF14130F)),
            ) { Text(say(if (card.needsRenew) GiftText.RENEW else GiftText.USE, none), fontWeight = FontWeight.Bold) }
        }
    }
}

@Composable
private fun GiftDialog(title: String, busy: Boolean, yes: String, no: String, onYes: () -> Unit, onNo: () -> Unit, content: @Composable () -> Unit) {
    AlertDialog(
        onDismissRequest = onNo,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = { Column { content() } },
        confirmButton = {
            Button(onClick = onYes, enabled = !busy, colors = ButtonDefaults.buttonColors(containerColor = Honey, contentColor = Color(0xFF14130F))) {
                Text(yes, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(onClick = onNo, enabled = !busy) { Text(no) } },
    )
}
