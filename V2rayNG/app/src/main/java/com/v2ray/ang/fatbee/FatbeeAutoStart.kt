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
import android.net.VpnService
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsManager

/**
 * “开机自动启动”和“打开软件自动连接”：什么情况下可以替会员连上。
 * 两个开关默认都关。只走会员自己点“连接”时的同一条路（LauncherManager.startService），不另起一套。
 */
object FatbeeAutoStart {

    /** 为什么没有替会员连（写进日志，排查用） */
    enum class Verdict { START, OFF, NOT_LOGGED_IN, NO_LINE, NO_PERMISSION, ALREADY_RUNNING, NO_SERVICE }

    /** 开机时：手机里存的套餐信息可能是旧的（在网站上续了费、已经重置了流量），不拿它拦 */
    fun onBoot(context: Context): Verdict = decide(
        on = FatbeeFeatures.isOn(Feature.AUTO_START),
        loggedIn = FatbeeSession.isLoggedIn(),
        hasLine = FatbeeSelection.repair().let { !MmkvManager.getSelectServer().isNullOrEmpty() },
        hasPermission = hasPermission(context),
        running = false,
        usable = true,
    )

    /** 打开 App 时：刚跟面板同步过，套餐到期或流量用完就不连（App 会弹窗提醒续费） */
    fun onOpen(context: Context, running: Boolean): Verdict = decide(
        on = FatbeeFeatures.isOn(Feature.AUTO_CONNECT),
        loggedIn = FatbeeSession.isLoggedIn(),
        hasLine = !MmkvManager.getSelectServer().isNullOrEmpty(),
        hasPermission = hasPermission(context),
        running = running,
        usable = usable(FatbeeSession.lastInfo(), System.currentTimeMillis() / 1000),
    )

    /** 会员以前允许过 VPN 连接没有。没允许过就不连，也不突然弹系统的询问框 */
    fun hasPermission(context: Context): Boolean =
        !SettingsManager.isVpnMode() || runCatching { VpnService.prepare(context) == null }.getOrDefault(false)

    internal fun decide(
        on: Boolean, loggedIn: Boolean, hasLine: Boolean, hasPermission: Boolean, running: Boolean, usable: Boolean,
    ): Verdict = when {
        !on -> Verdict.OFF
        !loggedIn -> Verdict.NOT_LOGGED_IN
        running -> Verdict.ALREADY_RUNNING
        !hasLine -> Verdict.NO_LINE
        !usable -> Verdict.NO_SERVICE
        !hasPermission -> Verdict.NO_PERMISSION
        else -> Verdict.START
    }

    /** 没到期、流量没用完。还不知道的（null）当作能用 */
    internal fun usable(info: SubscribeInfo?, nowSec: Long): Boolean {
        info ?: return true
        val expired = info.expiredAt?.let { it <= nowSec } == true
        return !expired && !(info.total > 0 && info.remaining <= 0)
    }
}
