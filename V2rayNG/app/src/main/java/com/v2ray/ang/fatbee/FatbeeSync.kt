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
import com.v2ray.ang.AppConfig
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.dto.entities.SubscriptionCache
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SubscriptionUpdater
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import java.io.IOException

/**
 * 把 Xboard 和 v2rayNG 接起来：登录 → 拿订阅链接 → 交给 v2rayNG 原有的订阅更新。
 * 都是阻塞调用，必须在后台线程里用。
 */
object FatbeeSync {

    sealed interface Result {
        data class Ok(val info: SubscribeInfo, val nodeCount: Int) : Result
        /** 通行证失效（被踢下线 / 改了密码 / 过期），要重新登录 */
        data object SessionExpired : Result
        data class Failed(val message: String?) : Result
    }

    /** 登录并马上同步一次节点。登录失败直接抛 XboardException（带面板给的提示）。 */
    @Throws(IOException::class)
    fun login(typedAccount: String, password: String): Result {
        val login = XboardApi.login(AccountName.toLogin(typedAccount), password)
        FatbeeSession.saveLogin(login.authData, typedAccount)
        FatbeePrefs.autoPickPending = true
        return sync()
    }

    /** 注册成功就直接登录，并马上同步一次节点（新会员面板会自动送试用）。失败抛 XboardException */
    @Throws(IOException::class)
    fun register(email: String, password: String, emailCode: String, captchaToken: String? = null): Result {
        val login = XboardApi.register(email.trim(), password, emailCode.trim(), captchaToken)
        FatbeeSession.saveLogin(login.authData, email.trim())
        FatbeePrefs.autoPickPending = true
        return sync()
    }

    /** 用已保存的通行证同步：更新流量 / 到期信息，更新节点列表 */
    fun sync(): Result {
        val auth = FatbeeSession.authData ?: return Result.SessionExpired
        val info = try {
            XboardApi.getSubscribe(auth)
        } catch (e: XboardException) {
            if (e.isUnauthorized) {
                FatbeeSession.clear()
                return Result.SessionExpired
            }
            return Result.Failed(e.message)
        } catch (e: IOException) {
            LogUtil.e(AppConfig.TAG, "FatBee: getSubscribe failed", e)
            return Result.Failed(e.message)
        }
        FatbeeSession.saveInfo(info)
        // 公告和新版本：拿不到也不影响节点同步
        runCatching { FatbeeNews.saveNotices(XboardApi.fetchNotices(auth)) }
            .onFailure { LogUtil.e(AppConfig.TAG, "FatBee: notices failed", it) }
        info.token?.let { token ->
            runCatching { FatbeeNews.saveVersion(XboardApi.getAndroidVersion(token)) }
                .onFailure { LogUtil.e(AppConfig.TAG, "FatBee: version check failed", it) }
        }
        // 今日促销/公告（面板“APP端公告”）：拿不到也不影响节点同步
        runCatching { FatbeeAppNotices.refresh() }
            .onFailure { LogUtil.e(AppConfig.TAG, "FatBee: app notices failed", it) }

        // 试用会员：再拿一份“套餐外的线路”（只有名字），线路页显示成灰色。拿不到就不显示
        FatbeePrefs.lockedServers.value =
            if (info.trial) runCatching { XboardApi.lockedServers(auth) }.getOrDefault(emptyList()) else emptyList()

        val subId = upsertSubscription(info.subscribeUrl)
        val item = MmkvManager.decodeSubscription(subId) ?: return Result.Failed(null)
        // 套餐过期 / 流量用完时面板不给节点，这里会是 0 个，旧节点保留不动
        val result = AngConfigManager.updateConfigViaSub(SubscriptionCache(subId, item))
        FatbeeNodeFilter.clean(subId)
        ensureSelection(subId)
        SubscriptionUpdater.syncOne(subId = subId)
        return Result.Ok(info, result.configCount)
    }

    /** 退出登录：断开 VPN，删掉 App 管理的订阅和它的节点，清掉通行证 */
    fun logout(context: Context) {
        runCatching { LauncherManager.stopService(context) }
        FatbeeSession.subscriptionId?.let { subId ->
            runCatching { SubscriptionUpdater.cancelOne(context, subId) }
            MmkvManager.removeSubscription(subId)
        }
        FatbeeSession.clear()
        FatbeePrefs.lockedServers.value = emptyList()
        FatbeeTickets.clear()
        FatbeeAppNotices.clear()
        FatbeeLineGroups.clear()
        FatbeeFailover.dismiss(context)
    }

    /** App 自己管理的那一条订阅：没有就新建，有就更新链接（面板重置订阅后链接会变） */
    private fun upsertSubscription(subscribeUrl: String): String {
        val existingId = FatbeeSession.subscriptionId
        val existing = existingId?.let { MmkvManager.decodeSubscription(it) }
        val subId = if (existingId != null && existing != null) existingId else Utils.getUuid()
        val item = (existing ?: SubscriptionItem()).apply {
            remarks = FatbeeConfig.SUBSCRIPTION_REMARKS
            url = subscribeUrl
            enabled = true
            userAgent = FatbeeConfig.SUBSCRIPTION_USER_AGENT
            autoUpdate = true
            updateInterval = FatbeeConfig.SUBSCRIPTION_UPDATE_MINUTES
        }
        MmkvManager.encodeSubscription(subId, item)
        FatbeeSession.subscriptionId = subId
        // 排到分组的最左边，并且打开 App 直接显示这个分组（原版默认停在空的 Default 分组）
        val order = MmkvManager.decodeSubsList()
        if (order.firstOrNull() != subId) {
            order.remove(subId)
            order.add(0, subId)
            MmkvManager.encodeSubsList(order)
        }
        MmkvManager.encodeSettings(AppConfig.CACHE_SUBSCRIPTION_ID, subId)
        return subId
    }

    /**
     * 选中的线路不在会员自己的订阅里（站长删了 / 换了，或者是以前从别处导进来的），就换成第一条。
     * 会员选过运营商的，换成那一组的默认线路。
     */
    private fun ensureSelection(subId: String) {
        val servers = MmkvManager.decodeServerList(subId)
        if (servers.isEmpty() || isOwnLine(MmkvManager.getSelectServer(), servers) { MmkvManager.decodeServerConfig(it) != null }) return
        MmkvManager.setSelectServer(servers.first())
        FatbeeLineGroups.useDefaultLine()
    }

    internal fun isOwnLine(selected: String?, servers: List<String>, exists: (String) -> Boolean): Boolean =
        selected != null && selected in servers && exists(selected)

    /** 回到前台要不要再同步一次。[syncedAt] 是上次同步成功的时间（开机以来的毫秒），0 = 还没成功过 */
    internal fun isStale(syncedAt: Long, now: Long): Boolean = syncedAt <= 0L || now - syncedAt >= RESYNC_AFTER_MS

    private const val RESYNC_AFTER_MS = 10 * 60_000L
}
