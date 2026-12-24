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

import android.app.Service
import android.net.VpnService
import android.os.Build
import com.tencent.mmkv.MMKV

/** 断网保护：手机系统里“始终开启的 VPN”“屏蔽未使用 VPN 的连接”现在开没开。只有连着的时候、安卓 10 以上问得到 */
object FatbeeKillSwitch {
    enum class State { UNKNOWN, OFF, ALWAYS_ON, LOCKDOWN }

    private const val KEY = "kill_switch_state"
    private val kv by lazy { MMKV.mmkvWithID("fatbee_prefs", MMKV.MULTI_PROCESS_MODE) }

    /** VPN 服务每次连上时记一下 */
    fun remember(service: Service) {
        val state = if (service !is VpnService || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) State.UNKNOWN
        else runCatching { of(service.isAlwaysOn, service.isLockdownEnabled) }.getOrDefault(State.UNKNOWN)
        kv.encode(KEY, state.name)
    }

    fun last(): State = runCatching { State.valueOf(kv.decodeString(KEY).orEmpty()) }.getOrDefault(State.UNKNOWN)

    internal fun of(alwaysOn: Boolean, lockdown: Boolean): State = when {
        lockdown -> State.LOCKDOWN
        alwaysOn -> State.ALWAYS_ON
        else -> State.OFF
    }
}
