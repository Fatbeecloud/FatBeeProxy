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

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withTimeoutOrNull

/** 账号为什么不能用 */
enum class Blocked { BANNED, EXPIRED, EXHAUSTED }

/**
 * 到期、流量用完、被封：返回是哪一种；能用返回 null。先看面板给的结论（subscription_status），没有这一项才自己算。
 * 面板说能用、后来才过了到期日的，也算到期。手机的钟走快了、读的时候就已经“过期”的，听面板的。
 */
internal fun SubscribeInfo.blocked(nowSec: Long = System.currentTimeMillis() / 1000): Blocked? {
    val expired = expiredAt != null && expiredAt <= nowSec
    return when (status) {
        "banned" -> Blocked.BANNED
        "expired" -> Blocked.EXPIRED
        "exhausted" -> Blocked.EXHAUSTED
        "active" -> if (expired && (expiredAt ?: 0L) > fetchedAt) Blocked.EXPIRED else null
        else -> when {
            banned -> Blocked.BANNED
            expired -> Blocked.EXPIRED
            total > 0 && upload + download >= total -> Blocked.EXHAUSTED
            else -> null
        }
    }
}

/** 离到期还有几天，没有到期日返回 null */
internal fun SubscribeInfo.daysLeft(nowSec: Long): Int? = expiredAt?.let { ((it - nowSec) / 86400).toInt() }

/** 7 天内到期 */
internal fun SubscribeInfo.expiringSoon(nowSec: Long): Boolean = daysLeft(nowSec).let { it != null && it <= 7 }

/** 流量剩不到 10% */
internal fun SubscribeInfo.lowTraffic(): Boolean = total > 0 && remaining < total / 10

/** 首页正显示任何一条提示：到期、用完、被封、还有几天到期、流量只剩多少 */
internal fun SubscribeInfo.hasWarning(nowSec: Long = System.currentTimeMillis() / 1000): Boolean =
    blocked(nowSec) != null || expiringSoon(nowSec) || lowTraffic()

/**
 * 连接之前看一眼账号能不能用，免得显示“已连接”却上不了网。手上的信息说能用：直接连，不耽误；
 * 说不能用：先再问一次面板（最多 5 秒）。面板这次明确说到期、用完、被封才不连；
 * 问不到（超时、断网、面板挂了）就放行：宁可让不能用的人连一次，也不拦住刚续费的客人。
 */
object FatbeeGate {
    enum class Verdict { GO, BLOCKED, SIGNED_OUT }

    private const val ASK_MS = 5_000L

    /** 问面板、替会员连接用的；跟哪个页面开着没关系 */
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 首页要不要弹“套餐已到期 / 流量已用完 / 账号已停用” */
    val alert = MutableStateFlow(false)

    /** 放行了、但没有线路可连：加一，首页把“正在连接”收起来 */
    val notStarted = MutableStateFlow(0)

    /** 手上的信息怎么说（界面和 VPN 服务两个进程都从存储里读） */
    fun blocked(): Blocked? = FatbeeSession.lastInfo()?.blocked()

    /** 连之前要不要先问面板：手上的信息说不能用，而且不是刚因为问不到放行的 */
    fun mustAsk(): Boolean = blocked() != null && !FatbeePrefs.letThrough()

    suspend fun check(): Verdict = check(ASK_MS, ::blocked, ::ask, FatbeePrefs::markLetThrough)

    /**
     * [ask] 会卡住（等网络），放到别处跑，到点就不等它了。
     * 问不到而放行的要记一笔（[letThrough]）：真正去连的时候还有一两道同样的关口，别又拦下来、又去问
     */
    internal suspend fun check(waitMs: Long, blocked: () -> Blocked?, ask: () -> Boolean?, letThrough: () -> Unit): Verdict {
        if (blocked() == null) return Verdict.GO
        val asking = scope.async { ask() }
        return when (withTimeoutOrNull(waitMs) { asking.await() }) {
            false -> Verdict.SIGNED_OUT
            true -> if (blocked() == null) Verdict.GO else Verdict.BLOCKED
            null -> {
                letThrough()
                Verdict.GO
            }
        }
    }

    /** 读一次套餐信息存下来。true = 面板回答了；false = 登录失效了；null = 问不到 */
    private fun ask(): Boolean? {
        val auth = FatbeeSession.authData ?: return false
        try {
            val info = XboardApi.getSubscribe(auth, quick = true)
            FatbeeSession.ifStill(auth) { FatbeeSession.saveInfo(info) }
            return true
        } catch (e: XboardException) {
            if (e.isUnauthorized && FatbeeSession.ifStill(auth) { FatbeeSession.expire() }) return false
        } catch (_: Exception) {
            // 没网、回来的看不懂
        }
        return null
    }
}
