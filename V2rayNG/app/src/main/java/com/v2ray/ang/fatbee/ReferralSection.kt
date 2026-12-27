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

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/** 返佣这一块的每一句话：后台 app-config 的 invite.[part] 写了就用后台的，没写用内置的 */
internal enum class ReferralText(val part: String, val builtIn: Int) {
    TITLE("title", R.string.fatbee_referral_title),
    SUBTITLE("subtitle", R.string.fatbee_referral_subtitle),
    SINGLE_HINT("single_hint", R.string.fatbee_referral_single_hint),
    CODE("code", R.string.fatbee_referral_code),
    LINK("link", R.string.fatbee_referral_link),
    COPY("copy", R.string.fatbee_referral_copy),
    COPIED("copied", R.string.fatbee_referral_copied),
    GENERATE("generate", R.string.fatbee_referral_generate),
    GENERATED("generated", R.string.fatbee_referral_generated),
    LIMIT("limit", R.string.fatbee_referral_limit),
    EMPTY("empty", R.string.fatbee_referral_empty),
    INVITED("invited", R.string.fatbee_referral_invited),
    PEOPLE("people", R.string.fatbee_referral_people),
    EARNED("earned", R.string.fatbee_referral_earned),
    PENDING("pending", R.string.fatbee_referral_pending),
    PENDING_HINT("pending_hint", R.string.fatbee_referral_pending_hint),
    AVAILABLE("available", R.string.fatbee_referral_available),
    RATE("rate", R.string.fatbee_referral_rate),
    LEVELS("levels", R.string.fatbee_referral_levels),
    RULES("rules", R.string.fatbee_referral_rules),
    MORE("more", R.string.fatbee_referral_more),
    FAILED("failed", R.string.fatbee_referral_failed),
}

internal fun referralText(context: Context, config: AppFeatureConfig, text: ReferralText, values: Map<String, String> = emptyMap()): String =
    FatbeeFeatures.fill(FatbeeFeatures.text(config, Feature.INVITE, text.part) ?: context.getString(text.builtIn), values)

private val Honey = Color(0xFFF5B800)
private val Ink = Color(0xFF14130F)

/** “我的背包/返佣”下半页：推荐码、邀请链接（都能复制）、生成推荐码、返佣概况。提现和转余额去会员中心 */
@Composable
internal fun ReferralSection(config: AppFeatureConfig) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf<Referral?>(null) }
    var busy by remember { mutableStateOf(true) }
    var showRules by remember { mutableStateOf(false) }

    fun say(text: ReferralText, vararg values: Pair<String, String>) = referralText(context, config, text, values.toMap())
    /** 读不到时留着上次的（刚生成完网络断了，旧的码还能用）；一次都没读到过，页面上写“没有读到” */
    suspend fun load(): Boolean {
        val fresh = withContext(Dispatchers.IO) {
            try {
                FatbeeReferral.load()
            } catch (_: IOException) {
                null
            }
        }
        if (fresh != null) info = fresh
        return fresh != null
    }
    LaunchedEffect(Unit) {
        load()
        busy = false
    }

    fun generate() {
        if (busy) return
        busy = true
        scope.launch {
            val failure = withContext(Dispatchers.IO) {
                try {
                    FatbeeReferral.generate()
                    null
                } catch (e: IOException) {
                    e
                }
            }
            val message = when {
                // 到了上限、后台改成每人一个链接：面板说的是会员看得懂的话，照着显示
                failure is XboardException && failure.httpCode == 400 -> failure.message?.takeIf { it.isNotBlank() } ?: say(ReferralText.LIMIT)
                failure != null -> say(ReferralText.FAILED)
                else -> null
            }
            val read = load()
            busy = false
            context.toast(message ?: say(if (read) ReferralText.GENERATED else ReferralText.FAILED), long = message != null)
        }
    }

    fun copy(text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(context.getString(R.string.app_name), text))
        context.toast(say(ReferralText.COPIED))
    }

    val grey = MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(16.dp)) {
            val now = info
            Text(say(ReferralText.TITLE), fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text(
                say(if (now?.single == true) ReferralText.SINGLE_HINT else ReferralText.SUBTITLE),
                fontSize = 13.sp, lineHeight = 19.sp, color = grey,
            )
            Spacer(Modifier.height(10.dp))
            when {
                // 每人一个链接时面板一定会给；没给就是没读好
                now == null && !busy || now != null && now.single && now.codes.isEmpty() -> {
                    Text(say(ReferralText.FAILED), fontSize = 14.sp, color = grey)
                    TextButton(enabled = !busy, onClick = {
                        busy = true
                        scope.launch {
                            load()
                            busy = false
                        }
                    }) { Text(giftText(context, config, GiftText.RETRY), fontWeight = FontWeight.Bold) }
                }
                now == null -> CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally), color = Honey)
                else -> {
                    now.codes.forEach { code ->
                        CopyRow(say(ReferralText.CODE), code, big = true, action = say(ReferralText.COPY)) { copy(code) }
                        val link = FatbeeReferral.link(code)
                        CopyRow(say(ReferralText.LINK), link, big = false, action = say(ReferralText.COPY)) { copy(link) }
                        HorizontalDivider(Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    if (now.codes.isEmpty()) Text(say(ReferralText.EMPTY), fontSize = 14.sp, color = grey)
                    if (!now.single) {
                        Button(
                            onClick = ::generate, enabled = !busy, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Honey, contentColor = Ink),
                        ) { Text(say(ReferralText.GENERATE), fontWeight = FontWeight.Bold) }
                    }
                    StatRow(say(ReferralText.INVITED), say(ReferralText.PEOPLE, "n" to now.invited.toString()))
                    StatRow(say(ReferralText.EARNED), Money.format(now.earned, "CNY"))
                    StatRow(say(ReferralText.PENDING), Money.format(now.pending, "CNY"), now.confirmDays?.let { say(ReferralText.PENDING_HINT, "days" to it.toString()) })
                    StatRow(say(ReferralText.AVAILABLE), Money.format(now.available, "CNY"))
                    StatRow(say(ReferralText.RATE), "${now.rate}%", if (now.levels.isEmpty()) null else say(ReferralText.LEVELS) + " · " + now.levels.joinToString(" / "))
                }
            }
            if (now != null && now.rules.pick(FatbeeLang.current()) != null) LinkRow(say(ReferralText.RULES), "›") { showRules = true }
            LinkRow(say(ReferralText.MORE), "↗") { FatbeeWeb.openMemberPage(context, scope, "invite") }
        }
    }

    if (showRules) AlertDialog(
        onDismissRequest = { showRules = false },
        title = { Text(say(ReferralText.RULES), fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(info?.rules?.pick(FatbeeLang.current()).orEmpty(), fontSize = 14.sp, lineHeight = 21.sp)
            }
        },
        confirmButton = { TextButton(onClick = { showRules = false }) { Text(context.getString(android.R.string.ok)) } },
    )
}

@Composable
private fun CopyRow(label: String, value: String, big: Boolean, action: String, onCopy: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, fontSize = if (big) 20.sp else 13.sp, fontWeight = if (big) FontWeight.ExtraBold else FontWeight.Normal)
        }
        TextButton(onClick = onCopy) { Text(action, fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun StatRow(label: String, value: String, hint: String? = null) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 14.sp)
            if (hint != null) Text(hint, fontSize = 12.sp, lineHeight = 17.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(value, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun LinkRow(title: String, trailing: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Text(trailing, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
