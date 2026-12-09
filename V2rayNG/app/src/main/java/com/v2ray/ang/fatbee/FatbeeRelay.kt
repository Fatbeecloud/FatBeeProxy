/*
 * FatBeeProxy — Copyright (C) 2026 FatBeeCloud
 * https://github.com/Fatbeecloud/FatBeeProxy
 *
 * This file is part of FatBeeProxy, which is based on v2rayNG (https://github.com/2dust/v2rayNG).
 * Licensed under the GNU General Public License v3.0 with additional terms under Section 7
 * (see LICENSE and ADDITIONAL_TERMS.md).
 */
package com.v2ray.ang.fatbee

import android.webkit.WebResourceResponse
import com.tencent.mmkv.MMKV
import com.v2ray.ang.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Dns
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.InetAddress
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * “仅通官网备用节点”（站长 2026-12-09）：面板域名在会员那边打不开时的应急通道。
 * 打开后，App 找面板和官网时不查域名，直接连备用机器；备用机器只把这两个域名的 HTTPS 原样转给源站，
 * 别的网站一概不通。域名和证书校验都不变，备用机器看不到内容。
 * 备用机器的地址编译时给（-PfatbeeRelay1=...），不写在代码仓库里；没给就没有这个功能。
 */
object FatbeeRelay {
    private const val KEY_ON = "relay_on"
    private val kv by lazy { MMKV.mmkvWithID("fatbee_prefs", MMKV.MULTI_PROCESS_MODE) }

    /** 备用机器的 IPv4 地址；空 = 这个安装包没有备用节点 */
    val address: String get() = BuildConfig.FATBEE_RELAY_1.trim()

    val available: Boolean get() = parseIpv4(address) != null

    private val _enabled by lazy { MutableStateFlow(available && kv.decodeBool(KEY_ON, false)) }
    val enabled: StateFlow<Boolean> get() = _enabled.asStateFlow()

    fun setEnabled(on: Boolean) {
        val v = on && available
        kv.encode(KEY_ON, v)
        _enabled.value = v
    }

    private val hosts: Set<String> by lazy {
        listOf(FatbeeConfig.PANEL_URL, FatbeeConfig.WEBSITE_URL).mapNotNull { hostOf(it) }.toSet()
    }

    /** 打开时：面板和官网的域名先给备用机器的地址，再给正常查到的（备用机器坏了还能直连）。别的域名不动 */
    val dns: Dns = Dns { hostname ->
        val relay = if (_enabled.value) relayFor(hostname, hosts, address) else null
        if (relay == null) return@Dns Dns.SYSTEM.lookup(hostname)
        listOf(InetAddress.getByAddress(hostname, relay)) + runCatching { Dns.SYSTEM.lookup(hostname) }.getOrDefault(emptyList())
    }

    private val client by lazy {
        OkHttpClient.Builder().dns(dns)
            .connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(false).followSslRedirects(false)
            .build()
    }

    /** 订阅：打开备用节点、又是面板域名时，从备用节点拿。拿不到返回空字符串（调用方照旧再试原来的办法） */
    fun fetchSubscription(url: String, userAgent: String?, onHeaders: (Headers) -> Unit): String {
        if (!_enabled.value || hostOf(url) !in hosts || !url.startsWith("https://")) return ""
        return runCatching {
            val req = Request.Builder().url(url).get().apply { if (!userAgent.isNullOrBlank()) header("User-Agent", userAgent) }.build()
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@use ""
                onHeaders(res.headers)
                res.body?.string().orEmpty()
            }
        }.getOrDefault("")
    }

    /** 小窗（人机验证）里面板自己的页面：打开备用节点时由 App 代取。不归这里管或取不到时返回 null（小窗照常自己取） */
    fun webResponse(url: String, method: String, requestHeaders: Map<String, String>?): WebResourceResponse? {
        if (!_enabled.value || method != "GET" || hostOf(url) !in hosts || !url.startsWith("https://")) return null
        return runCatching {
            val b = Request.Builder().url(url).get()
            requestHeaders?.forEach { (k, v) -> if (!k.equals("Host", true)) runCatching { b.header(k, v) } }
            val res = client.newCall(b.build()).execute()
            if (res.code !in 200..299 && res.code !in 400..599) {
                res.close()
                return null
            }
            val type = res.header("Content-Type").orEmpty()
            val mime = type.substringBefore(';').trim().ifEmpty { "text/html" }
            val charset = Regex("charset=([\\w-]+)", RegexOption.IGNORE_CASE).find(type)?.groupValues?.get(1) ?: "utf-8"
            WebResourceResponse(
                mime, charset, res.code, res.message.ifBlank { "OK" },
                res.headers.toMultimap().mapValues { it.value.joinToString(", ") },
                res.body?.byteStream(),
            )
        }.getOrNull()
    }

    // —— 下面是不碰安卓的小函数，单元测试用 ——

    internal fun hostOf(url: String): String? =
        runCatching { URI(url.trim()).host?.lowercase() }.getOrNull()?.takeIf { it.isNotEmpty() }

    /** 只认 a.b.c.d 这种写法（不查域名，免得备用地址本身被污染） */
    internal fun parseIpv4(text: String): ByteArray? {
        val parts = text.trim().split('.')
        if (parts.size != 4) return null
        val out = ByteArray(4)
        for ((i, p) in parts.withIndex()) {
            if (p.isEmpty() || p.length > 3 || !p.all { it.isDigit() }) return null
            val n = p.toInt()
            if (n > 255) return null
            out[i] = n.toByte()
        }
        return out
    }

    /** 这个域名要不要走备用机器：要就返回它的地址，不要返回 null */
    internal fun relayFor(hostname: String, hosts: Set<String>, relayAddress: String): ByteArray? =
        if (hostname.lowercase() in hosts) parseIpv4(relayAddress) else null
}
