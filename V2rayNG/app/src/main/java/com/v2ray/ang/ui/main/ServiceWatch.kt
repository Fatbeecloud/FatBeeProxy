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
package com.v2ray.ang.ui.main

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal const val ANSWER_MS = 1_000L
internal const val STOP_MS = 2_000L

/** 等 VPN 服务的回音，等不到就 [gone] */
internal class ServiceWatch(private val scope: CoroutineScope, private val gone: () -> Unit) {
    private var waiting: Job? = null
    private var stopping = false

    fun expect(ms: Long, stop: Boolean = false) {
        // 点了断开还没等到回音：回前台那一次问不能把它顶掉
        if (waiting?.isActive == true && stopping && !stop) return
        waiting?.cancel()
        stopping = stop
        waiting = scope.launch {
            delay(ms)
            gone()
        }
    }

    /** 点了断开以后，只有“停了”“又连上了”才算回音；“还连着”不算 */
    fun heard(event: MainServiceEvent) {
        val answer = when (event) {
            MainServiceEvent.StateStopSuccess, MainServiceEvent.StateNotRunning, MainServiceEvent.StateStartSuccess, is MainServiceEvent.StateStartFailure -> true
            MainServiceEvent.StateRunning -> !stopping
            else -> false
        }
        if (answer) {
            waiting?.cancel()
            waiting = null
            stopping = false
        }
    }
}
