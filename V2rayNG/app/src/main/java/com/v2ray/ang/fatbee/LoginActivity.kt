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
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import com.v2ray.ang.extension.toast
import com.v2ray.ang.fatbee.ui.LanguageDialog
import com.v2ray.ang.fatbee.ui.languageName
import com.v2ray.ang.ui.base.BaseComponentActivity
import com.v2ray.ang.ui.main.MainActivity
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * 登录页。从上到下的顺序和文字照 Mac 版（站长 2026-12-31：三个软件以 Mac 版为标准）。
 * 账号框里只显示会员自己输入的内容，点“登录”那一刻才偷偷补后缀。
 */
class LoginActivity : BaseComponentActivity() {

    companion object {
        const val EXTRA_MESSAGE = "fatbee_message"

        /** 正在进行的登录。不跟着页面走：途中转屏、换语言，新开的页面接着等它，登上了直接进主界面 */
        private var running: Deferred<Attempt>? = null
    }

    /** 一次登录的结果：[error] 不是 null 就是没登上 */
    private class Attempt(val error: String? = null, val result: FatbeeSync.Result? = null)

    @Composable
    override fun ScreenContent() {
        val notice = intent.getStringExtra(EXTRA_MESSAGE)
        LoginScreen(
            initialAccount = FatbeeSession.account,
            initialError = notice,
            onLogin = ::doLogin,
            // 已经有结果、但没人等到（页面关掉了）的旧登录不算
            onResume = running?.takeIf { it.isActive || FatbeeSession.isLoggedIn() }?.let { { finishLogin(it) } }
                ?: if (FatbeeSession.isLoggedIn()) ({ openMain(); null }) else null,
            onSite = { url -> Utils.openUri(this, url) },
            onForgot = { FatbeeWeb.openUrl(this, FatbeeConfig.webUrl("forgetpassword")) },
        )
    }

    /** 返回 null 表示成功（已跳转），否则返回要显示的错误 */
    private suspend fun doLogin(account: String, password: String): String? {
        if (account.isBlank() || password.isEmpty()) return getString(R.string.fatbee_error_empty)
        val offline = getString(R.string.fatbee_error_network)
        val login = FatbeeGate.scope.async {
            try {
                Attempt(result = FatbeeSync.login(account, password))
            } catch (e: XboardException) {
                Attempt(e.panelMessage ?: offline)
            } catch (e: IOException) {
                Attempt(offline)
            }
        }
        running = login
        return finishLogin(login)
    }

    private suspend fun finishLogin(login: Deferred<Attempt>): String? {
        val done = login.await()
        if (running === login) running = null
        when (val result = done.result) {
            null -> return done.error
            is FatbeeSync.Result.Ok -> if (result.nodeCount == 0 && result.info.blocked() == null) toast(R.string.fatbee_no_nodes, long = true)   // 到期、用完、被封的，首页会弹窗说清楚
            is FatbeeSync.Result.Failed -> toast(R.string.fatbee_error_network, long = true)
            FatbeeSync.Result.SessionExpired -> return getString(R.string.fatbee_session_expired)
        }
        openMain()
        return null
    }

    private fun openMain() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
        finish()
    }
}

/** “仅通官网备用节点”开关：登录不了、面板连不上时用。安装包里没配备用机器就不显示 */
@Composable
internal fun RelaySwitch(modifier: Modifier = Modifier) {
    if (!FatbeeRelay.available) return
    val on by FatbeeRelay.enabled.collectAsState()
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = if (on) androidx.compose.ui.graphics.Color(0xFFFFF7D6) else MaterialTheme.colorScheme.surfaceContainerLow,
        border = androidx.compose.foundation.BorderStroke(1.dp, if (on) androidx.compose.ui.graphics.Color(0xFFF5B800) else MaterialTheme.colorScheme.outlineVariant),
        onClick = { FatbeeRelay.setEnabled(!on) },
    ) {
        Row(Modifier.padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.fatbee_relay_title), fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(
                    stringResource(if (on) R.string.fatbee_relay_on_desc else R.string.fatbee_relay_off_desc),
                    fontSize = 12.sp, lineHeight = 17.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            androidx.compose.material3.Switch(
                checked = on, onCheckedChange = { FatbeeRelay.setEnabled(it) },
                colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = androidx.compose.ui.graphics.Color(0xFFF5B800), checkedThumbColor = androidx.compose.ui.graphics.Color(0xFF14130F)),
            )
        }
    }
}

/** “前往官网注册 / www.…”：两行是一个按钮，点哪一行都一样；读屏念成一句话 */
@Composable
private fun SiteLines(site: FatbeeSiteLink, onOpen: (String) -> Unit) {
    val text = site.text ?: stringResource(R.string.fatbee_site_signup)
    val spoken = stringResource(R.string.fatbee_site_signup_acc, text, site.label)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button) { onOpen(site.url) }
            .clearAndSetSemantics {
                contentDescription = spoken
                role = Role.Button
                onClick { onOpen(site.url); true }
            }
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(text, fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center)
        Text(
            site.label, fontSize = 13.sp, lineHeight = 19.sp, textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textDecoration = TextDecoration.Underline,
        )
    }
}

@Composable
private fun inkTextButtonColors() = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)

@Composable
private fun LoginScreen(
    initialAccount: String,
    initialError: String?,
    onLogin: suspend (String, String) -> String?,
    onResume: (suspend () -> String?)?,
    onSite: (String) -> Unit,
    onForgot: () -> Unit,
) {
    // 先照内置的显示；读到后台写的再换。“仅通官网备用节点”拨动后再读一次（原来可能就是因为连不上）
    var site by remember { mutableStateOf(FatbeeSiteLink.builtIn(FatbeeLang.current())) }
    val relayOn by FatbeeRelay.enabled.collectAsState()
    LaunchedEffect(relayOn) {
        // 读不到：保持现在显示的，不提示
        val data = withContext(Dispatchers.IO) { runCatching { XboardApi.siteConfig() }.getOrNull() } ?: return@LaunchedEffect
        site = FatbeeSiteLink.of(data, FatbeeLang.current())
    }
    var account by rememberSaveable { mutableStateOf(initialAccount) }
    var password by rememberSaveable { mutableStateOf("") }
    var showPassword by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf(initialError) }
    // 不跟着转屏保存：页面重开时，还在登录就接着等（见 LoginActivity.running）
    var busy by remember { mutableStateOf(onResume != null) }
    LaunchedEffect(Unit) {
        if (onResume != null) {
            error = onResume()
            busy = false
        }
    }
    var pickLanguage by rememberSaveable { mutableStateOf(false) }
    val features by FatbeeFeatures.config.collectAsState()
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current

    val submit: () -> Unit = {
        if (!busy) {
            focus.clearFocus()
            busy = true
            error = null
            scope.launch {
                error = onLogin(account, password)
                busy = false
            }
        }
    }

    if (pickLanguage) LanguageDialog { pickLanguage = false }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .imePadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            // 键盘弹出、小屏、横屏时地方不够：先收起上面的标志和标题，让登录按钮和下面几行留在屏幕里
            val tight = maxHeight < 560.dp
            // 小屏手机没弹键盘时：标志小一点、间距窄一点，“前往官网注册”和下面那句说明不用滚动就看得到
            val small = maxHeight < 680.dp
            Column(
                modifier = Modifier
                    .widthIn(max = 440.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 28.dp, vertical = if (tight) 12.dp else if (small) 16.dp else 48.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (!tight) {
                    Image(
                        painter = painterResource(R.drawable.ic_fatbee_logo),
                        contentDescription = null,
                        modifier = Modifier.size(if (small) 56.dp else 88.dp),
                    )
                    Spacer(Modifier.height(if (small) 8.dp else 16.dp))
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    // 一句介绍，后台能改、能关（login.line / login.show，登录过才读得到，以前读到的存在手机里）
                    if (features.show(Feature.LOGIN)) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = FatbeeFeatures.text(features, Feature.LOGIN, "line") ?: stringResource(R.string.fatbee_login_line),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                    Spacer(Modifier.height(if (small) 16.dp else 32.dp))
                }

                OutlinedTextField(
                    value = account,
                    onValueChange = { account = it },
                    label = { Text(stringResource(R.string.fatbee_account_hint)) },
                    singleLine = true,
                    enabled = !busy,
                    shape = RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Next,
                        autoCorrectEnabled = false,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        // 让手机的密码管理器把这里当“用户名”，存下来的是不带后缀的账号
                        .semantics { contentType = ContentType.Username },
                )
                Spacer(Modifier.height(if (tight) 4.dp else 12.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(stringResource(R.string.fatbee_password_hint)) },
                    singleLine = true,
                    enabled = !busy,
                    shape = RoundedCornerShape(14.dp),
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                        autoCorrectEnabled = false,
                    ),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    trailingIcon = {
                        TextButton(onClick = { showPassword = !showPassword }, colors = inkTextButtonColors()) {
                            Text(
                                stringResource(
                                    if (showPassword) R.string.fatbee_password_hide else R.string.fatbee_password_show
                                )
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentType = ContentType.Password },
                )

                if (!error.isNullOrBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = error.orEmpty(),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Spacer(Modifier.height(if (tight) 8.dp else 20.dp))
                Button(
                    onClick = submit,
                    enabled = !busy,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (tight) 46.dp else 52.dp),
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(Modifier.size(10.dp))
                        Text(stringResource(R.string.fatbee_logging_in), fontWeight = FontWeight.Bold)
                    } else {
                        Text(stringResource(R.string.fatbee_login_button), fontWeight = FontWeight.Bold)
                    }
                }

                Spacer(Modifier.height(if (tight) 2.dp else 8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onForgot, colors = inkTextButtonColors()) { Text(stringResource(R.string.fatbee_forgot)) }
                }
                site?.let {
                    SiteLines(it, onSite)
                    Text(
                        it.note ?: stringResource(R.string.fatbee_site_signup_note),
                        fontSize = 12.sp, lineHeight = 17.sp, textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
                RelaySwitch(Modifier.padding(top = 20.dp))
                TextButton(onClick = { pickLanguage = true }, enabled = !busy, colors = inkTextButtonColors(), modifier = Modifier.padding(top = 12.dp)) {
                    Text("🌐 " + languageName() + " ▾", fontSize = 13.sp)
                }
            }
        }
    }
}
