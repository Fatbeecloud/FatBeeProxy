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
import com.v2ray.ang.AngApplication
import com.v2ray.ang.AppConfig
import com.v2ray.ang.BuildConfig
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
        return enter(login.authData, typedAccount)
    }

    private fun enter(auth: String, typedAccount: String): Result {
        FatbeeSession.exclusive {
            // 上次是登录过期、没点退出的，手机里还留着那个账号的线路：换了账号就先清掉
            if (isOtherAccount(FatbeeSession.account, typedAccount)) {
                LauncherManager.stopService(AngApplication.application)   // 还连着上一个账号的线路就先断开
                forgetAccount(AngApplication.application)
                MmkvManager.scrubDeleted()
            }
            FatbeeSession.saveLogin(auth, typedAccount)
        }
        // 同一个账号过期重登、上次选的线路还在：接着用，不替他挑最快的
        FatbeePrefs.autoPickPending = MmkvManager.getSelectServer()?.let(FatbeeSelection::isOwn) != true
        return sync()
    }

    internal fun isOtherAccount(last: String, typed: String): Boolean =
        !AccountName.display(last).equals(AccountName.display(typed), ignoreCase = true)

    /** 用已保存的通行证同步：更新流量 / 到期信息，更新节点列表 */
    fun sync(): Result = sync(PanelHost)

    /**
     * 每一步都要等网络，会员可能就在这时候退出登录、换了账号：每次存东西之前都看一眼还是不是同一次登录
     * （见 [FatbeeSession.ifStill]），不是就到此为止，什么都不再写。
     */
    internal fun sync(host: SyncHost): Result {
        val auth = host.auth() ?: return Result.SessionExpired
        val info = try {
            host.subscribe(auth)
        } catch (e: XboardException) {
            // 旧通行证失效，不能把刚登录的新账号也踢下去
            return if (e.isUnauthorized && host.ifStill(auth) { host.expire() }) Result.SessionExpired else Result.Failed(e.message)
        } catch (e: IOException) {
            LogUtil.e(AppConfig.TAG, "FatBee: getSubscribe failed", e)
            return Result.Failed(e.message)
        }
        if (!host.ifStill(auth) { host.saveInfo(info) }) return Result.Failed(null)
        host.extras(auth, info)
        var subId = ""
        if (!host.ifStill(auth) { subId = host.prepare(info.subscribeUrl) }) return Result.Failed(null)
        val count = host.updateLines(subId)
        if (!host.ifStill(auth) { host.finish(subId) }) return Result.Failed(null)
        return Result.Ok(info, count)
    }

    private object PanelHost : SyncHost {
        override fun auth(): String? = FatbeeSession.authData
        override fun ifStill(auth: String, save: () -> Unit): Boolean = FatbeeSession.ifStill(auth, save = save)
        override fun subscribe(auth: String): SubscribeInfo = XboardApi.getSubscribe(auth)
        override fun expire() = FatbeeSession.expire()
        override fun saveInfo(info: SubscribeInfo) = FatbeeSession.saveInfo(info)

        override fun extras(auth: String, info: SubscribeInfo) {
            // 刚登录：存线路之前先读到专线名单，默认那条才能放专线（会员可能不等测速就点连接）。拿不到也不影响节点同步
            if (FatbeePrefs.autoPickPending) runCatching { FatbeeLineGroups.refresh() }

            // 公告和新版本：拿不到也不影响节点同步
            runCatching { XboardApi.fetchNotices(auth).let { ifStill(auth) { FatbeeNews.saveNotices(it) } } }
                .onFailure { LogUtil.e(AppConfig.TAG, "FatBee: notices failed", it) }
            info.token?.let { token ->
                runCatching { FatbeeNews.saveVersion(XboardApi.getAndroidVersion(token)) }
                    .onFailure { LogUtil.e(AppConfig.TAG, "FatBee: version check failed", it) }
            }
            // 今日促销/公告（面板“APP端公告”）：拿不到也不影响节点同步
            runCatching { FatbeeAppNotices.refresh() }
                .onFailure { LogUtil.e(AppConfig.TAG, "FatBee: app notices failed", it) }

            // 试用会员：再拿一份“套餐外的线路”（只有名字），线路页显示成灰色。拿不到就不显示
            val locked = if (info.trial) runCatching { XboardApi.lockedServers(auth) }.getOrDefault(emptyList()) else emptyList()
            ifStill(auth) { FatbeePrefs.lockedServers.value = locked }
        }

        override fun prepare(url: String): String = upsertSubscription(url)

        /** 套餐过期 / 流量用完时面板不给节点，这里会是 0 个，旧节点保留不动。订阅已经删掉的，存不进去（见 MmkvManager.saveServerProfiles） */
        override fun updateLines(subId: String): Int {
            val item = MmkvManager.decodeSubscription(subId) ?: return 0
            return AngConfigManager.updateConfigViaSub(SubscriptionCache(subId, item)).configCount
        }

        override fun finish(subId: String) {
            FatbeeNodeFilter.clean(subId)
            FatbeeSelection.repair()
            SubscriptionUpdater.syncOne(subId = subId)
        }
    }

    /** 退出登录：断开 VPN，删掉 App 管理的订阅和它的节点，清掉通行证 */
    fun logout(context: Context) {
        runCatching { LauncherManager.stopService(context) }
        FatbeeSession.exclusive {
            forgetAccount(context)
            FatbeeSession.clear()
            MmkvManager.scrubDeleted()
        }
        FatbeeFailover.dismiss(context)
    }

    /** 这个账号在手机里的东西：订阅和线路、推荐分组、工单、公告和礼物的记录 */
    private fun forgetAccount(context: Context) {
        FatbeeSession.subscriptionId?.let { subId ->
            runCatching { SubscriptionUpdater.cancelOne(context, subId) }
            MmkvManager.removeSubscription(subId)
        }
        FatbeeSession.subscriptionId = null
        FatbeePrefs.lockedServers.value = emptyList()
        FatbeeTickets.clear()
        FatbeeAppNotices.clear()
        FatbeeGifts.clear()
        FatbeeLineGroups.clear()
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
            // 只有调试版连电脑上的假面板时才收 http 的订阅；正式版永远不收
            if (BuildConfig.DEBUG && FatbeeAppNotices.debugPanel != null) allowInsecureUrl = true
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

    /** 回到前台要不要再同步一次。[syncedAt] 是上次同步成功的时间（开机以来的毫秒），0 = 还没成功过 */
    internal fun isStale(syncedAt: Long, now: Long): Boolean = syncedAt <= 0L || now - syncedAt >= RESYNC_AFTER_MS

    /**
     * 主界面回到最前面时要不要同步。[returned] = 离开过 App 又回来：同步，不过离上次成功不到 30 秒就不用了；
     * 首页正显示提示（[warned]，见 hasWarning）的每次都同步，他多半刚去官网付了款。
     */
    internal fun shouldSync(returned: Boolean, warned: Boolean, syncedAt: Long, now: Long): Boolean = when {
        syncedAt <= 0L -> true
        returned -> warned || now - syncedAt >= RETURN_SKIP_MS
        else -> isStale(syncedAt, now)
    }

    private const val RESYNC_AFTER_MS = 10 * 60_000L
    private const val RETURN_SKIP_MS = 30_000L
}

/** 同步一次要用到的外面的东西（面板、手机里的存储）。单独列出来，才能测“同步到一半会员退出了、换账号了” */
internal interface SyncHost {
    fun auth(): String?
    /** 还是同一次登录才做 [save]，做的时候不会被退出登录插进来。返回做了没有 */
    fun ifStill(auth: String, save: () -> Unit): Boolean
    /** 要等网络 */
    fun subscribe(auth: String): SubscribeInfo
    fun expire()
    fun saveInfo(info: SubscribeInfo)
    /** 公告、新版本、套餐外的线路。要等网络，自己看是不是同一次登录 */
    fun extras(auth: String, info: SubscribeInfo)
    /** 建好或更新 App 管理的那条订阅，返回编号 */
    fun prepare(url: String): String
    /** 下载并换上新线路，返回几条。要等网络 */
    fun updateLines(subId: String): Int
    fun finish(subId: String)
}
