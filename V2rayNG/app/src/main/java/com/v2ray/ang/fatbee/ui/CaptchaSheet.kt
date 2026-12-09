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
package com.v2ray.ang.fatbee.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.view.ViewGroup
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.R
import com.v2ray.ang.fatbee.FatbeeConfig
import com.v2ray.ang.fatbee.FatbeeLang

/** 人机验证小窗交回来的结果 */
sealed interface CaptchaResult {
    data class Token(val token: String) : CaptchaResult
    /** 面板没开人机验证 */
    data object NotNeeded : CaptchaResult
}

/**
 * 人机验证小窗（从屏幕下方弹出半屏）。只打开面板上的 /fatbee/app-captcha 小页面，里面只有 Cloudflare 的验证方块；
 * 通过后页面跳到 fatbee-app://captcha?token=…，这里拦下来交给 onResult，不会真的打开那个地址。
 * 小窗里只允许打开面板自己的页面（Cloudflare 的方块在页面里面），别的网址一律不开。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CaptchaSheet(
    email: String,
    onResult: (CaptchaResult) -> Unit,
    onUseWeb: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
        ) {
            Text(stringResource(R.string.fatbee_captcha_title), fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.fatbee_captcha_subtitle, email),
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            // 失败时不显示网页本身（比如面板还没上线时的 404 页），只留提示和按钮
            if (!failed) {
                Box(Modifier.fillMaxWidth().height(150.dp)) {
                    // attempt 变了就整个重建网页（点“重试”）
                    androidx.compose.runtime.key(attempt) {
                        CaptchaWebView(
                            onToken = { onResult(CaptchaResult.Token(it)) },
                            onSkip = { onResult(CaptchaResult.NotNeeded) },
                            onError = { failed = true },
                        )
                    }
                }
            } else {
                Text(
                    stringResource(R.string.fatbee_captcha_failed),
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { failed = false; attempt++ }, shape = RoundedCornerShape(12.dp)) {
                        Text(stringResource(R.string.fatbee_retry))
                    }
                    TextButton(onClick = onUseWeb) { Text(stringResource(R.string.fatbee_register_on_web)) }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun CaptchaWebView(onToken: (String) -> Unit, onSkip: () -> Unit, onError: () -> Unit) {
    val pageUrl = remember { captchaPageUrl() }
    val panelHost = remember { Uri.parse(FatbeeConfig.PANEL_URL).host }
    var webView by remember { mutableStateOf<WebView?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            webView?.apply {
                stopLoading()
                destroy()
            }
        }
    }
    AndroidView(
        modifier = Modifier.fillMaxWidth().height(150.dp),
        factory = { ctx ->
            WebView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                settings.javaScriptEnabled = true      // Cloudflare 的验证方块要用
                settings.domStorageEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.userAgentString = settings.userAgentString + " FatBeeProxy/" + BuildConfig.VERSION_NAME
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        val uri = request.url
                        if (uri.scheme == "fatbee-app") {
                            when (val r = CaptchaUrl.parse(uri.toString())) {
                                is CaptchaUrl.Parsed.Token -> onToken(r.token)
                                CaptchaUrl.Parsed.Skip -> onSkip()
                                is CaptchaUrl.Parsed.Error, null -> onError()
                            }
                            return true
                        }
                        // 小窗里只开面板自己的页面；Cloudflare 方块里面的跳转不归这里管（不是主页面）
                        return request.isForMainFrame && !(uri.scheme == "https" && uri.host == panelHost)
                    }

                    // “仅通官网备用节点”打开时，面板自己的页面由 App 经备用机器代取（Cloudflare 的方块照常直连）
                    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                        com.v2ray.ang.fatbee.FatbeeRelay.webResponse(request.url.toString(), request.method, request.requestHeaders)

                    override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {}

                    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                        if (request.isForMainFrame) onError()
                    }

                    override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
                        // 面板还没有这个小页面（还没上线）或出错时也算失败，会员可以改用网页注册
                        if (request.isForMainFrame) onError()
                    }
                }
                loadUrl(pageUrl)
                webView = this
            }
        },
    )
}

private fun captchaPageUrl(): String =
    "${FatbeeConfig.PANEL_URL}/fatbee/app-captcha?lang=${FatbeeLang.current().captchaParam}"

/** 解析小页面交回来的 fatbee-app://captcha?… 地址（单独拿出来，方便单元测试） */
object CaptchaUrl {
    sealed interface Parsed {
        data class Token(val token: String) : Parsed
        data object Skip : Parsed
        data class Error(val code: String) : Parsed
    }

    fun parse(url: String): Parsed? {
        val prefix = "fatbee-app://captcha?"
        if (!url.startsWith(prefix)) return null
        val params = url.removePrefix(prefix).split('&').mapNotNull { part ->
            val i = part.indexOf('=')
            if (i <= 0) null else part.substring(0, i) to java.net.URLDecoder.decode(part.substring(i + 1), "UTF-8")
        }.toMap()
        params["token"]?.takeIf { it.isNotBlank() && it.length <= 4096 }?.let { return Parsed.Token(it) }
        if (params["skip"] == "1") return Parsed.Skip
        return Parsed.Error(params["error"].orEmpty())
    }
}
