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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import com.v2ray.ang.ui.base.BaseComponentActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** “我的 → 充值”：一张卡片，写着去官网充值，按钮用浏览器打开官网。字和网址见 [FatbeeTopUp] */
class TopUpActivity : BaseComponentActivity() {

    companion object {
        fun open(context: Context) = context.startActivity(Intent(context, TopUpActivity::class.java))
    }

    override fun onResume() {
        super.onResume()
        if (!FatbeeSession.isLoggedIn()) finish()   // 登录失效了：回主界面，它会去登录页
    }

    @Composable
    override fun ScreenContent() {
        val config by FatbeeBuy.config.collectAsState()
        LaunchedEffect(Unit) { withContext(Dispatchers.IO) { runCatching { FatbeeBuy.refresh() } } }
        TopUpScreen(FatbeeTopUp.words(config, FatbeeLang.current()), onBack = { finish() }, onOpen = { FatbeeTopUp.open(this) })
    }
}

/** “充值”两个字：“我的”那一行和页面标题用同一份 */
@Composable
internal fun topUpTitle(): String {
    val config by FatbeeBuy.config.collectAsState()
    return FatbeeTopUp.words(config, FatbeeLang.current()).title ?: stringResource(R.string.fatbee_topup)
}

@Composable
private fun TopUpScreen(words: FatbeeTopUp.Words, onBack: () -> Unit, onOpen: () -> Unit) {
    val honey = Color(0xFFF5B800)
    val ink = Color(0xFF14130F)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)) {
                    Text("‹", fontSize = 26.sp)
                }
                Text(
                    words.title ?: stringResource(R.string.fatbee_topup), fontSize = 19.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 16.dp),
                )
            }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                // 小屏、大字、后台写得很长时能滚动
                Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.Center) {
                    Surface(
                        modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Column(Modifier.padding(horizontal = 24.dp, vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.size(72.dp).clip(CircleShape).background(honey), contentAlignment = Alignment.Center) {
                                Icon(painterResource(R.drawable.ic_fb_wallet), contentDescription = null, tint = ink, modifier = Modifier.size(38.dp))
                            }
                            Spacer(Modifier.height(20.dp))
                            Text(
                                words.text ?: stringResource(R.string.fatbee_topup_text), fontSize = 22.sp, lineHeight = 30.sp,
                                fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(24.dp))
                            Button(
                                onClick = onOpen, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = honey, contentColor = ink),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                            ) {
                                Text(words.button ?: stringResource(R.string.fatbee_topup_button), fontSize = 16.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
            }
        }
    }
}
