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
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import com.v2ray.ang.AppConfig
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.R
import com.v2ray.ang.handler.MmkvManager
import java.util.Locale

/** 附到工单里的诊断信息，一行一项。会员在发送前看到的就是这些，一个字不多发 */
data class Diagnostics(val lines: List<Pair<String, String>>) {
    fun text(): String = lines.joinToString("\n") { (k, v) -> "$k: $v" }
}

/**
 * 一键反馈问题：收集手机和连接的情况。
 * 不收：邮箱、密码、令牌、订阅链接、线路的地址和密钥、访问过的网站、装了哪些软件、日志。
 * 只有线路的名字会带上（会员自己在线路页看得到的那个）；所有文字最后再过一遍 [scrub]，防止名字里混进地址之类的。
 */
object FatbeeDiagnostics {
    private const val MAX_LINES = 40

    /** 阻塞 + 等测速，最多四十多秒。要在后台线程里用。测线路时不影响正在用的连接 */
    suspend fun collect(context: Context, running: Boolean): Diagnostics {
        fun yes(on: Boolean) = context.getString(if (on) R.string.fatbee_diag_yes else R.string.fatbee_diag_no)
        val info = FatbeeSession.lastInfo()
        val lines = FatbeeSession.subscriptionId?.let { MmkvManager.decodeServerList(it) }.orEmpty().take(MAX_LINES)
        val names = lines.associateWith { MmkvManager.decodeServerConfig(it)?.remarks.orEmpty() }
        val started = System.currentTimeMillis()
        val panel = runCatching { XboardApi.guestConfig() }.isSuccess
        val panelMs = System.currentTimeMillis() - started
        val delays = FatbeeProbeService.measure(context, lines)
        val nowSec = System.currentTimeMillis() / 1000

        val out = mutableListOf<Pair<String, String>>()
        fun add(label: Int, value: String) = out.add(context.getString(label) to scrub(value))
        add(R.string.fatbee_diag_app, "${BuildConfig.VERSION_NAME} (${BuildConfig.FATBEE_VERSION_CODE})")
        add(R.string.fatbee_diag_phone, "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}, ${Locale.getDefault().toLanguageTag()}")
        add(R.string.fatbee_diag_network, network(context))
        add(R.string.fatbee_diag_panel, if (panel) "OK, $panelMs ms" else context.getString(R.string.fatbee_diag_failed))
        add(R.string.fatbee_diag_connected, yes(running))
        add(R.string.fatbee_diag_line, MmkvManager.getSelectServer()?.let { MmkvManager.decodeServerConfig(it)?.remarks }.orEmpty().ifBlank { "-" })
        add(R.string.fatbee_diag_mode, context.getString(if (FatbeeMode.mode.value == FatbeeMode.Mode.SMART) R.string.fatbee_mode_smart else R.string.fatbee_mode_global))
        add(
            R.string.fatbee_diag_plan,
            when {
                info == null -> "-"
                !FatbeeAutoStart.usable(info, nowSec) -> context.getString(R.string.fatbee_diag_plan_ended)
                else -> context.getString(R.string.fatbee_diag_plan_ok)
            },
        )
        add(R.string.fatbee_diag_split, yes(MmkvManager.decodeSettingsBool(AppConfig.PREF_PER_APP_PROXY)))
        add(R.string.fatbee_diag_switches, listOf(Feature.AUTO_START, Feature.AUTO_CONNECT, Feature.FAILOVER, Feature.TRAY_SPEED)
            .filter(FatbeeFeatures::isOn).joinToString(", ") { it.code }.ifEmpty { "-" })
        add(R.string.fatbee_diag_lines, summary(delays.count { it.value > 0 }, lines.size))
        lines.forEach { guid -> out.add(scrub(names[guid].orEmpty()) to result(delays[guid])) }
        return Diagnostics(out)
    }

    /** 除了我们这条 VPN，手机现在用什么上网 */
    private fun network(context: Context): String {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return "-"
        @Suppress("DEPRECATION")
        val kinds = cm.allNetworks.mapNotNull { cm.getNetworkCapabilities(it) }
            .filter { it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && !it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) }
            .map {
                when {
                    it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                    it.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> context.getString(R.string.fatbee_diag_cellular)
                    else -> context.getString(R.string.fatbee_diag_other_network)
                }
            }.distinct()
        return kinds.joinToString(" + ").ifEmpty { context.getString(R.string.fatbee_diag_no) }
    }

    internal fun summary(ok: Int, total: Int): String = "$ok / $total"

    internal fun result(ms: Long?): String = if (ms != null && ms > 0) "$ms ms" else "×"

    private val EMAIL = Regex("""[\w.+-]+@[\w-]+(\.[\w-]+)+""")
    private val LINK = Regex("""\b[a-zA-Z][a-zA-Z0-9+.-]*://\S+""")
    private val IPV4 = Regex("""\b\d{1,3}(\.\d{1,3}){3}(:\d+)?\b""")
    private val IPV6 = Regex("""(?<![\w:])(?=[0-9a-fA-F:]*::|(?:[0-9a-fA-F]{1,4}:){3})[0-9a-fA-F:]{3,}(?![\w:])""")
    private val DOMAIN = Regex("""\b([a-zA-Z0-9-]+\.)+[a-zA-Z]{2,}(:\d+)?\b""")
    private val SECRET = Regex("""\b(?=[A-Za-z0-9_-]*\d)(?=[A-Za-z0-9_-]*[A-Za-z])[A-Za-z0-9_-]{20,}\b""")

    /** 最后一道：邮箱、网址、IP、域名、长串密钥，不管从哪混进来的都换成 *** */
    internal fun scrub(text: String): String =
        listOf(EMAIL, LINK, IPV4, IPV6, DOMAIN, SECRET).fold(text) { t, r -> r.replace(t, "***") }

    /** 工单正文：会员写的话在前；同意了才附诊断信息 */
    internal fun message(words: String, diagnostics: Diagnostics?, heading: String): String =
        if (diagnostics == null) words.trim() else "${words.trim()}\n\n—— $heading ——\n${diagnostics.text()}"

    /** 面板一次只让有一张没结束的工单：有就接着回复，没有才新建 */
    internal fun send(source: TicketSource, subject: String, message: String) {
        val open = source.list().firstOrNull { !it.closed }
        if (open != null) source.reply(open.id, message) else source.create(subject, message)
    }
}
