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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.R
import com.v2ray.ang.extension.toast
import com.v2ray.ang.ui.base.BaseComponentActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * “联系客服 → 一键反馈问题”：会员写一句话，看清楚要附上的诊断信息，自己勾了“同意”才一起发给客服。
 * 不勾就只发会员写的那句话。内容见 [FatbeeDiagnostics]。
 */
class DiagnosticsActivity : BaseComponentActivity() {

    companion object {
        private const val EXTRA_RUNNING = "running"
        private const val EXTRA_DEMO = "fatbee_demo"

        fun open(context: Context, running: Boolean) = context.startActivity(
            Intent(context, DiagnosticsActivity::class.java)
                .putExtra(EXTRA_RUNNING, running)
                .putExtra(EXTRA_DEMO, BuildConfig.DEBUG && TicketActivity.demoNext)
        )
    }

    @Composable
    override fun ScreenContent() {
        val demo = BuildConfig.DEBUG && intent.getBooleanExtra(EXTRA_DEMO, false)
        val running = intent.getBooleanExtra(EXTRA_RUNNING, false)
        val source = remember { if (demo) TicketActivity.demoTickets() else PanelTickets }
        val config by FatbeeFeatures.config.collectAsState()
        val scope = rememberCoroutineScope()
        var words by rememberSaveable { mutableStateOf("") }
        var agree by rememberSaveable { mutableStateOf(false) }
        var report by remember { mutableStateOf<Diagnostics?>(null) }
        var busy by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf<String?>(null) }
        // 页面被系统重建后，勾还记着、检查结果要重新收集：没收集好之前按“没勾”算，按钮上写的和真发出去的才一样
        val attach = agree && report != null
        val networkError = stringResource(R.string.fatbee_error_network)
        val subject = stringResource(R.string.fatbee_diag_subject)
        val heading = stringResource(R.string.fatbee_diag_heading)
        LaunchedEffect(Unit) {
            report = withContext(Dispatchers.IO) { FatbeeDiagnostics.collect(applicationContext, running) }
        }

        val missing = stringResource(R.string.fatbee_ticket_need_message)
        val field = remember { FocusRequester() }
        var needWords by remember { mutableStateOf(false) }

        fun send() {
            // 按钮不锁死：没写就说缺什么，光标跳过去，什么也不发
            if (words.isBlank()) {
                needWords = true
                field.requestFocus()
                return
            }
            busy = true
            error = null
            // 只有勾了同意才带上；发出去的就是页面上显示的那一份，不再重新收集
            val message = FatbeeDiagnostics.message(words, report.takeIf { attach }, heading)
            scope.launch {
                try {
                    withContext(Dispatchers.IO) { FatbeeDiagnostics.send(source, subject, message) }
                    toast(getString(R.string.fatbee_ticket_sent), long = true)
                    finish()
                } catch (e: IOException) {
                    error = (e as? XboardException)?.panelMessage ?: networkError
                } finally {
                    busy = false
                }
            }
        }

        FeaturePage(featureTitle(config, Feature.DIAGNOSTICS), onBack = { finish() }) {
            Text(
                featureDesc(config, Feature.DIAGNOSTICS), fontSize = 13.sp, lineHeight = 19.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
            OutlinedTextField(
                value = words, onValueChange = { words = it.take(2000); needWords = false },
                placeholder = { Text(stringResource(R.string.fatbee_diag_hint)) },
                // 写在输入框下面：键盘一弹出来，页面底部就被挡住了
                isError = needWords, supportingText = if (needWords) ({ Text(missing, fontSize = 13.sp) }) else null,
                shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).heightIn(min = 110.dp).focusRequester(field),
            )
            FeatureCard {
                Row(
                    Modifier.fillMaxWidth().clickable(enabled = report != null) { agree = !agree }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = attach, onCheckedChange = { agree = it }, enabled = report != null,
                        colors = CheckboxDefaults.colors(checkedColor = Color(0xFFF5B800), checkmarkColor = Color(0xFF14130F)),
                    )
                    Text(stringResource(R.string.fatbee_diag_agree), fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
                }
                Text(
                    stringResource(R.string.fatbee_diag_not_included), fontSize = 12.5.sp, lineHeight = 18.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 8.dp),
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                val shown = report
                if (shown == null) {
                    Row(Modifier.padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color(0xFFF5B800))
                        Spacer(Modifier.width(10.dp))
                        Text(stringResource(R.string.fatbee_diag_collecting), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    Text(shown.text(), fontSize = 12.5.sp, lineHeight = 19.sp, modifier = Modifier.padding(vertical = 10.dp))
                }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) }
            Button(
                onClick = ::send,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).height(50.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF5B800), contentColor = Color(0xFF14130F)),
            ) {
                Text(
                    stringResource(if (attach) R.string.fatbee_diag_send_all else R.string.fatbee_diag_send_words),
                    fontWeight = FontWeight.Bold, fontSize = 15.sp,
                )
            }
        }
    }
}
