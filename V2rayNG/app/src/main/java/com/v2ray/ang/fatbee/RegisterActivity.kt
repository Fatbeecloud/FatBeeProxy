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

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import com.v2ray.ang.extension.toast
import com.v2ray.ang.fatbee.ui.CaptchaResult
import com.v2ray.ang.fatbee.ui.CaptchaSheet
import com.v2ray.ang.ui.base.BaseComponentActivity
import com.v2ray.ang.ui.main.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * 原生注册页（1.1）：邮箱 + 密码 + 发送验证码 + 填验证码 → 注册并直接登录。
 * 点“发送验证码”先弹人机验证小窗（只有这一小块是网页），通过后自动发码。
 * 注册时面板只认真实邮箱，这里不补账号后缀。
 */
class RegisterActivity : BaseComponentActivity() {

    companion object {
        const val EXTRA_EMAIL = "fatbee_register_email"
    }

    @Composable
    override fun ScreenContent() {
        RegisterScreen(
            onBack = { finish() },
            onUseWeb = { FatbeeWeb.openUrl(this, FatbeeConfig.webUrl("register")) },
            onOpenUrl = { FatbeeWeb.openUrl(this, it) },
            onRegistered = ::goHome,
            onGoLogin = { email ->
                setResult(RESULT_OK, Intent().putExtra(EXTRA_EMAIL, email))
                finish()
            },
        )
    }

    private fun goHome(result: FatbeeSync.Result) {
        when (result) {
            is FatbeeSync.Result.Ok -> if (result.nodeCount == 0) toast(R.string.fatbee_no_nodes, long = true)
            is FatbeeSync.Result.Failed -> toast(R.string.fatbee_error_network, long = true)
            FatbeeSync.Result.SessionExpired -> Unit
        }
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        finish()
    }
}

/** 邮箱格式粗查：有 @、@ 后面有点、没有空格（细的规则面板会查） */
internal fun looksLikeEmail(s: String): Boolean = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$").matches(s.trim())

@Composable
private fun RegisterScreen(
    onBack: () -> Unit,
    onUseWeb: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onRegistered: (FatbeeSync.Result) -> Unit,
    onGoLogin: (String) -> Unit,
) {
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var showPassword by rememberSaveable { mutableStateOf(false) }
    var code by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var info by rememberSaveable { mutableStateOf<String?>(null) }
    var emailTaken by rememberSaveable { mutableStateOf(false) }
    // 这两个不跨页面重建保存：重建时请求已经被取消，存下来按钮会一直是灰的
    var sending by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var cooldown by rememberSaveable { mutableIntStateOf(0) }
    var codeMinutes by rememberSaveable { mutableIntStateOf(15) }
    var tosUrl by rememberSaveable { mutableStateOf<String?>(null) }
    // 人机验证小窗：为什么打开的（发验证码 / 注册时面板还要人机验证）
    var captchaFor by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current

    val msgEmail = stringResource(R.string.fatbee_register_error_email)
    val msgPassword = stringResource(R.string.fatbee_register_error_password)
    val msgCode = stringResource(R.string.fatbee_register_error_code)
    val msgNetwork = stringResource(R.string.fatbee_error_network)
    val msgUnsupported = stringResource(R.string.fatbee_captcha_unsupported)

    LaunchedEffect(Unit) {
        runCatching { withContext(Dispatchers.IO) { XboardApi.guestConfig() } }.onSuccess {
            codeMinutes = it.codeMinutes
            tosUrl = it.tosUrl
        }
    }
    LaunchedEffect(cooldown) {
        if (cooldown > 0) {
            delay(1000)
            cooldown -= 1
        }
    }

    fun handleError(e: Throwable) {
        error = when (e) {
            is XboardException -> e.message ?: msgNetwork
            else -> msgNetwork
        }
        emailTaken = e is XboardException && XboardApi.isEmailTaken(e.message)
    }

    fun sendCode(token: String?) {
        sending = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) { XboardApi.sendEmailVerify(email.trim(), password, token) }
                info = null
                cooldown = 60
                info = "sent"
            } catch (e: IOException) {
                handleError(e)
            } finally {
                sending = false
            }
        }
    }

    fun register(token: String?) {
        busy = true
        scope.launch {
            try {
                val result = try {
                    withContext(Dispatchers.IO) { FatbeeSync.register(email, password, code, token) }
                } catch (e: XboardException) {
                    // 面板还是要人机验证：先试不弹窗的自建无感验证，过了在这里接着注册（“注册中”一直亮着，不会被连点）；
                    // 面板用的不是这种（或算不出来）才弹小窗
                    if (token != null || !XboardApi.isCaptchaNeeded(e.message)) throw e
                    val silent = runCatching { withContext(Dispatchers.IO) { XboardApi.powToken() } }.getOrNull()
                    if (silent == null) {
                        captchaFor = "register"
                        return@launch
                    }
                    withContext(Dispatchers.IO) { FatbeeSync.register(email, password, code, silent) }
                }
                onRegistered(result)
            } catch (e: IOException) {
                handleError(e)
            } finally {
                busy = false
            }
        }
    }

    // 点“发送验证码”
    val requestCode: () -> Unit = {
        focus.clearFocus()
        error = null
        emailTaken = false
        when {
            !looksLikeEmail(email) -> error = msgEmail
            password.length < 8 -> error = msgPassword
            else -> scope.launch {
                sending = true
                val config = runCatching { withContext(Dispatchers.IO) { XboardApi.guestConfig() } }.getOrNull()
                // 自建无感验证：App 自己在后台算，不弹小窗（站长 12-11 定）。算不出来才退回小窗
                val silent = if (config?.captcha == true && config.captchaType == "pow") {
                    runCatching { withContext(Dispatchers.IO) { XboardApi.powToken() } }.getOrNull()
                } else null
                sending = false
                when {
                    config == null -> error = msgNetwork
                    !config.captcha -> sendCode(null)
                    silent != null -> sendCode(silent)
                    !config.captchaInApp -> error = msgUnsupported
                    else -> captchaFor = "code"
                }
            }
        }
    }

    val submit: () -> Unit = {
        focus.clearFocus()
        error = null
        emailTaken = false
        when {
            !looksLikeEmail(email) -> error = msgEmail
            password.length < 8 -> error = msgPassword
            !Regex("^\\d{6}$").matches(code.trim()) -> error = msgCode
            !busy -> register(null)
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize().systemBarsPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier
                    .widthIn(max = 440.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onBack, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)) {
                        Text("‹", fontSize = 26.sp)
                    }
                    Text(stringResource(R.string.fatbee_register_title), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(12.dp))

                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it.trim(); emailTaken = false },
                    label = { Text(stringResource(R.string.fatbee_register_email)) },
                    singleLine = true,
                    enabled = !busy,
                    shape = RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next, autoCorrectEnabled = false),
                    modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.EmailAddress },
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(stringResource(R.string.fatbee_register_password)) },
                    singleLine = true,
                    enabled = !busy,
                    shape = RoundedCornerShape(14.dp),
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next, autoCorrectEnabled = false),
                    trailingIcon = {
                        TextButton(onClick = { showPassword = !showPassword }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)) {
                            Text(stringResource(if (showPassword) R.string.fatbee_password_hide else R.string.fatbee_password_show))
                        }
                    },
                    modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.NewPassword },
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = code,
                    onValueChange = { v -> code = v.filter(Char::isDigit).take(6) },
                    label = { Text(stringResource(R.string.fatbee_register_code)) },
                    singleLine = true,
                    enabled = !busy,
                    shape = RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    trailingIcon = {
                        val label = when {
                            sending -> stringResource(R.string.fatbee_register_sending)
                            cooldown > 0 -> stringResource(R.string.fatbee_register_resend_in, cooldown)
                            else -> stringResource(R.string.fatbee_register_send_code)
                        }
                        TextButton(
                            onClick = requestCode,
                            enabled = !sending && cooldown == 0 && !busy,
                            colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFF7A5A00)),
                        ) { Text(label, fontWeight = FontWeight.Bold) }
                    },
                    modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.SmsOtpCode },
                )

                if (info == "sent") {
                    Spacer(Modifier.height(10.dp))
                    Surface(color = Color(0xFFFFF4CC), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(
                            stringResource(R.string.fatbee_register_code_sent, email.trim(), codeMinutes),
                            color = Color(0xFF3D2E00),
                            fontSize = 13.sp,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
                if (!error.isNullOrBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(error.orEmpty(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                    if (emailTaken) {
                        TextButton(onClick = { onGoLogin(email.trim()) }) { Text(stringResource(R.string.fatbee_register_go_login)) }
                    }
                }

                Spacer(Modifier.height(18.dp))
                Button(
                    onClick = submit,
                    enabled = !busy,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {
                    if (busy) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                        Spacer(Modifier.size(10.dp))
                        Text(stringResource(R.string.fatbee_register_busy), fontWeight = FontWeight.Bold)
                    } else {
                        Text(stringResource(R.string.fatbee_register_submit), fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(R.string.fatbee_register_help, codeMinutes),
                    fontSize = 12.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                tosUrl?.let { url ->
                    TextButton(onClick = { onOpenUrl(url) }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                        Text(stringResource(R.string.fatbee_register_tos), fontSize = 12.5.sp)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.fatbee_register_have_account), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { onGoLogin(email.trim()) }) { Text(stringResource(R.string.fatbee_register_to_login), fontWeight = FontWeight.Bold) }
                }
            }
        }
    }

    captchaFor?.let { purpose ->
        CaptchaSheet(
            email = email.trim(),
            onResult = { r ->
                captchaFor = null
                val token = (r as? CaptchaResult.Token)?.token
                if (purpose == "register") register(token) else sendCode(token)
            },
            onUseWeb = { captchaFor = null; onUseWeb() },
            onDismiss = { captchaFor = null },
        )
    }
}
