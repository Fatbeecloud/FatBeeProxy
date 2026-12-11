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
import com.tencent.mmkv.MMKV
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.dto.entities.RulesetItem
import com.v2ray.ang.handler.MmkvManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * “不走 VPN 的网站”（站长 2026-12-11 定，和 iPhone 版一样）：会员自己添加要直接连的网站或 IP，
 * 智能、全局两种模式都有效。名单只存在手机本地，不上传面板。
 *
 * 做法：在分流规则的最前面（屏蔽 QUIC 那条之后、其它规则之前）放两条直连规则，
 * 域名写成 "domain:xxx"（连同它下面的子域名），IP 放进 ip 列表。
 */
object DirectSites {
    const val LIMIT = 100
    internal const val ID_DOMAIN = "fatbee-direct-domain"
    internal const val ID_IP = "fatbee-direct-ip"

    private const val KEY = "direct_sites"
    private val kv by lazy { MMKV.mmkvWithID("fatbee_prefs", MMKV.MULTI_PROCESS_MODE) }
    private val _sites by lazy { MutableStateFlow(decode(kv.decodeString(KEY))) }
    val sites: StateFlow<List<String>> get() = _sites.asStateFlow()

    enum class AddResult { OK, BAD, DUPLICATE, FULL }

    /** 后台线程调用。加成功后规则马上重写；正在连接的话自动重连 */
    fun add(context: Context, input: String): AddResult {
        val site = normalize(input) ?: return AddResult.BAD
        val now = _sites.value
        if (site in now) return AddResult.DUPLICATE
        if (now.size >= LIMIT) return AddResult.FULL
        save(context, now + site)
        return AddResult.OK
    }

    fun remove(context: Context, site: String) {
        val now = _sites.value
        if (site in now) save(context, now - site)
    }

    private fun save(context: Context, list: List<String>) {
        kv.encode(KEY, list.joinToString("\n"))
        _sites.value = list
        syncRulesets()
        // 只重连正在跑的连接，没连着的不会被拉起来
        LauncherManager.restartService(context)
    }

    /** 把名单写进分流规则。切换连接模式会重置规则，所以切换之后也要调一次 */
    fun syncRulesets() {
        val current = MmkvManager.decodeRoutingRulesets() ?: return
        MmkvManager.encodeRoutingRulesets(place(current, rulesets(_sites.value)).toMutableList())
    }

    internal fun decode(text: String?): List<String> =
        text.orEmpty().split('\n').mapNotNull { normalize(it) }.distinct().take(LIMIT)

    /** 名单 → 两条直连规则（没有域名或没有 IP 时那一条就不出） */
    internal fun rulesets(sites: List<String>): List<RulesetItem> {
        val ips = sites.filter { isIp(it) }
        val domains = sites.filter { !isIp(it) }.map { "domain:$it" }
        return buildList {
            if (domains.isNotEmpty()) add(RulesetItem(id = ID_DOMAIN, remarks = "不走 VPN 的网站", domain = domains, outboundTag = "direct", locked = false))
            if (ips.isNotEmpty()) add(RulesetItem(id = ID_IP, remarks = "不走 VPN 的 IP", ip = ips, outboundTag = "direct", locked = false))
        }
    }

    /** 去掉旧的直连规则，把新的放到最前面：只排在开头那条“屏蔽 QUIC”（udp 443 → block）后面 */
    internal fun place(existing: List<RulesetItem>, direct: List<RulesetItem>): List<RulesetItem> {
        val rest = existing.filter { it.id != ID_DOMAIN && it.id != ID_IP }
        val head = rest.takeWhile { it.outboundTag == "block" && it.port == "443" && it.network == "udp" }
        return head + direct + rest.drop(head.size)
    }

    /**
     * 整理会员填的内容（规则和 iPhone 版 DirectSites.normalize 一样）：
     * "https://www.Example.com/a?b" → "www.example.com"；"fb.cc:443" → "fb.cc"；"1.2.3.4:80" → "1.2.3.4"；
     * "[2001:db8::1]:443" → "2001:db8::1"；"1.2.3.4"、"10.0.0.0/8"、IPv6 原样；看不懂 → null。
     *
     * 这里放过去的每一条都会原样写进 Xray 的分流规则；Xray 只要有一条看不懂就拒绝整份配置（VPN 连不上），
     * 所以 IP 一定要按 Xray 的口径严格校验，带端口的要先把端口去掉。
     */
    fun normalize(input: String): String? {
        // 中文输入法下打出来的全角句号、冒号、斜杠，当成半角的
        var s = input.trim().lowercase()
            .replace('。', '.').replace('．', '.').replace('：', ':').replace('／', '/')
        s.indexOf("://").takeIf { it >= 0 }?.let { s = s.substring(it + 3) }
        if (isIp(s)) return s
        // 路径、问号、井号后面的都不要。但 "1.2.3.4/033" 这种是网段写错了，不能悄悄当成 1.2.3.4 收下
        val rest = s.dropWhile { it != '/' && it != '?' && it != '#' }
        val badPrefix = rest.length > 1 && rest[0] == '/' && rest.drop(1).all { it in '0'..'9' }
        s = s.takeWhile { it != '/' && it != '?' && it != '#' }
        s.lastIndexOf('@').takeIf { it >= 0 }?.let { s = s.substring(it + 1) }
        if (s.startsWith("[")) {
            // [IPv6]:端口 → 取方括号里面的
            val end = s.indexOf(']')
            if (end < 0) return null
            s = s.substring(1, end)
            return if (isIpv6(s) && !badPrefix) s else null
        }
        when (s.count { it == ':' }) {
            0 -> Unit
            1 -> {
                // 域名:端口、IPv4:端口 → 去掉端口；冒号后面不是端口号的不收
                val port = s.substringAfter(':')
                if (port.isEmpty() || port.length > 5 || port.any { it !in '0'..'9' }) return null
                s = s.substringBefore(':')
            }
            // 不带方括号的多个冒号只能是 IPv6 本身；不是就不收（不去猜哪个冒号后面是端口）
            else -> return if (isIpv6(s) && !badPrefix) s else null
        }
        while (s.startsWith("*.") || s.startsWith(".")) s = s.substring(if (s.startsWith("*.")) 2 else 1)
        while (s.endsWith(".")) s = s.dropLast(1)
        if (isIp(s)) return if (badPrefix) null else s
        val labels = s.split('.')
        fun letter(c: Char) = c in 'a'..'z'
        val ok = labels.size >= 2 && s.length <= 253 &&
            labels.all { l ->
                l.isNotEmpty() && l.length <= 63 && !l.startsWith("-") && !l.endsWith("-") &&
                    l.all { letter(it) || it in '0'..'9' || it == '-' }
            } &&
            labels.last().any { letter(it) }   // 最后一段要有字母：999.1.1.1 不算域名
        return if (ok) s else null
    }

    /** 是不是 Xray 认得的 IP 或网段（IPv4 / IPv6，可以带 /前缀长度） */
    fun isIp(s: String): Boolean {
        val parts = s.split('/', limit = 2)
        val host = parts[0]
        val v6 = isIpv6(host)
        if (!v6 && !isIpv4(host)) return false
        if (parts.size == 2) {
            val p = parts[1]
            // 前缀长度：纯数字、不带前导 0，IPv4 最多 32、IPv6 最多 128
            if (p.isEmpty() || p.length > 3 || p.any { it !in '0'..'9' } || (p.length > 1 && p[0] == '0')) return false
            if (p.toInt() > (if (v6) 128 else 32)) return false
        }
        return true
    }

    /** 严格的 IPv4：4 段，每段纯数字、不带前导 0、不超过 255（01.2.3.4 这种 Xray 不认） */
    internal fun isIpv4(s: String): Boolean {
        val parts = s.split('.')
        return parts.size == 4 && parts.all { p ->
            p.length in 1..3 && p.all { it in '0'..'9' } && (p.length == 1 || p[0] != '0') && p.toInt() <= 255
        }
    }

    /**
     * 严格的 IPv6：每组 1–4 个十六进制字符；最多出现一次 "::"（至少顶替一组）；
     * 最后可以是一个 IPv4（算两组）；没有 "::" 时正好 8 组。不收 %网卡名。
     */
    internal fun isIpv6(s: String): Boolean {
        if (':' !in s || s.any { !(it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.') }) return false
        val gap = s.indexOf("::")
        if (gap >= 0 && s.indexOf("::", gap + 1) >= 0) return false
        fun groups(part: String, mayEndWithV4: Boolean): Int? {
            if (part.isEmpty()) return 0
            val gs = part.split(':')
            var n = 0
            gs.forEachIndexed { i, g ->
                if ('.' in g) {
                    if (!mayEndWithV4 || i != gs.lastIndex || !isIpv4(g)) return null
                    n += 2
                } else {
                    if (g.length !in 1..4) return null
                    n += 1
                }
            }
            return n
        }
        return if (gap >= 0) {
            val head = groups(s.substring(0, gap), false) ?: return false
            val tail = groups(s.substring(gap + 2), true) ?: return false
            head + tail <= 7
        } else {
            groups(s, true) == 8
        }
    }
}
