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

import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import com.tencent.mmkv.MMKV
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.core.CoreServiceManager
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.helper.MessageHelper
import com.v2ray.ang.helper.NotificationHelper
import com.v2ray.ang.ui.main.MainActivity
import com.v2ray.ang.util.JsonUtil
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 一次自动换线。from、to 是给会员看的名字；fromId、fromPlace 是原来那条线路的记号（见 [LineMark]），改了名也换得回去 */
data class LineSwitch(val from: String, val to: String, val at: Long, val fromId: String? = null, val fromPlace: String? = null)

/**
 * “当前线路断了自动换”的手机这一头：规矩在 [FailoverRunner]，这里负责查、换、记、告诉会员。
 * 查和换都在 VPN 服务的进程（:daemon）里，跟着连接一起开始、一起停；界面进程只读记录、点“换回去”。
 */
object FatbeeFailover {
    private const val KEY_LAST = "failover_last"
    private const val KEY_HISTORY = "failover_history"
    private const val KEY_BACK_AT = "failover_back_at"
    private const val CHANNEL_ID = "fatbee_line_changed_channel"
    private const val NOTIFICATION_ID = 21
    private const val REQUEST_OPEN = 2101
    private const val REQUEST_BACK = 2102

    private val kv by lazy { MMKV.mmkvWithID("fatbee_prefs", MMKV.MULTI_PROCESS_MODE) }

    private val _last by lazy { MutableStateFlow(stored()) }
    /** 最近一次自动换线，会员还没处理（没点“换回去”“知道了”，也没自己选别的线路）。界面用 */
    val last: StateFlow<LineSwitch?> get() = _last.asStateFlow()

    private fun stored(): LineSwitch? = kv.decodeString(KEY_LAST)?.let { JsonUtil.fromJsonSafe(it, LineSwitch::class.java) }

    /** 界面回到前台、收到服务的通知时重新读一次（服务在另一个进程里写的） */
    fun reload() {
        _last.value = stored()
    }

    /** 调试版演示页用：摆出“已自动换线”的提示 */
    internal fun demo(change: LineSwitch?) {
        if (change == null) kv.removeValueForKey(KEY_LAST) else kv.encode(KEY_LAST, JsonUtil.toJson(change))
        _last.value = change
    }

    /** 会员看到了，或者自己选了别的线路：首页的提示和通知都收起来 */
    fun dismiss(context: Context) {
        kv.removeValueForKey(KEY_LAST)
        _last.value = null
        runCatching { notifications(context).cancel(NOTIFICATION_ID) }
    }

    /** “换回去”：返回原来那条线路的编号；线路已经不在了返回 null。30 分钟内不再自动换 */
    fun takeBack(context: Context): String? {
        val change = stored() ?: return null
        dismiss(context)
        val guids = memberLines()
        val was = LineMark(change.from, change.fromId.orEmpty(), change.fromPlace.orEmpty())
        val guid = guids.getOrNull(FatbeeLines.find(was, guids.map(::markOf))) ?: return null
        kv.encode(KEY_BACK_AT, System.currentTimeMillis())
        return guid
    }

    /** 会员重新选了运营商：以前点过的“换回去”就不算了，新的第一条连不上还是要换到下一条 */
    fun forgetSwitchBack() {
        kv.removeValueForKey(KEY_BACK_AT)
    }

    private fun pastSwitches(): List<Long> =
        kv.decodeString(KEY_HISTORY).orEmpty().split(',').mapNotNull { it.toLongOrNull() }

    /**
     * 会员选了运营商（[pickedAt]）之后，默认线路刚断过、已经自动换到别的线路：这时断开重连，先接着用换到的这条，
     * 免得又连上那条断的、再等一轮自动换。会员点了“换回去”或者重新选了运营商，就不算。
     */
    fun switchedAway(pickedAt: Long): Boolean =
        FailoverRunner.staysAway(pastSwitches().lastOrNull() ?: 0L, maxOf(pickedAt, kv.decodeLong(KEY_BACK_AT, 0L)), System.currentTimeMillis())

    /** 会员套餐里的线路（面板只把会员能用的线路放进订阅） */
    private fun memberLines(): List<String> =
        FatbeeSession.subscriptionId?.let { MmkvManager.decodeServerList(it) }.orEmpty()

    private fun markOf(guid: String): LineMark = MmkvManager.decodeServerConfig(guid)?.let(FatbeeLines::mark) ?: LineMark("")

    private fun nameOf(guid: String?): String = guid?.let { MmkvManager.decodeServerConfig(it)?.remarks }.orEmpty()

    // ============================== 下面只在 VPN 服务的进程里用 ==============================

    private var job: Job? = null
    private var runner: FailoverRunner? = null

    /** 连上之后开始看着。开关关着也会跑，只是每分钟看一眼开关，会员随时开随时生效 */
    @Synchronized
    fun start(service: Service) {
        job?.cancel()
        val fresh = FailoverRunner(DaemonHost(service))
        runner = fresh
        job = CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                fresh.run()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "FatBee: failover stopped", e)
            }
        }
    }

    @Synchronized
    fun stop(service: Service) {
        job?.cancel()
        job = null
        runner?.abandon()
        runner = null
        runCatching { notifications(service).cancel(NOTIFICATION_ID) }
    }

    /** 通知上的“换回去” */
    fun switchBackFromNotification(service: Service) {
        // 账号已经不能用了：走重连那条路，会先问面板，不能用就断开
        if (FatbeeGate.blocked() != null) return LauncherManager.restartService(service)
        val guid = takeBack(service) ?: return
        MmkvManager.setSelectServer(guid)
        // 原地重连没成：整个重新连一次，不留一个连着却没网的状态
        if (!CoreServiceManager.reloadForFailover()) LauncherManager.restartService(service)
        MessageHelper.sendMsg2UI(service, AppConfig.MSG_FATBEE_LINE_CHANGED, "")
    }

    /** 怎么都连不上：断开，留一条通知 */
    internal fun giveUp(service: Service) {
        LogUtil.w(AppConfig.TAG, "FatBee: line lost and cannot reconnect, stopping")
        CoreServiceManager.stopForFailover()
        show(
            service,
            FatbeeFeatures.words(Feature.FAILOVER, "failed_title", FatbeeLang.of(service)) ?: service.getString(R.string.fatbee_failover_gave_up_title),
            FatbeeFeatures.words(Feature.FAILOVER, "failed", FatbeeLang.of(service)) ?: service.getString(R.string.fatbee_failover_gave_up_text),
            back = false,
        )
    }

    private fun notifications(context: Context) =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private class DaemonHost(private val service: Service) : FailoverHost {
        override fun now(): Long = SystemClock.elapsedRealtime()
        override fun wallClock(): Long = System.currentTimeMillis()
        override suspend fun sleep(ms: Long) = delay(ms)
        override fun isOn(): Boolean = FatbeeFeatures.isOn(Feature.FAILOVER)

        override fun canCheck(): Boolean {
            if (!CoreServiceManager.isRunning()) return false
            val power = service.getSystemService(Context.POWER_SERVICE) as? PowerManager
            return power?.isInteractive != false && phoneOnline() &&
                FatbeeAutoStart.usable(FatbeeSession.lastInfo(), System.currentTimeMillis() / 1000)
        }

        /** 手机自己有没有网：除了我们这条 VPN，还有没有别的能上网的连接 */
        private fun phoneOnline(): Boolean {
            val cm = service.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
            @Suppress("DEPRECATION")
            return cm.allNetworks.any { network ->
                val caps = cm.getNetworkCapabilities(network) ?: return@any false
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            }
        }

        override suspend fun probe(): Probe {
            val result = CoreServiceManager.probeForFailover()
            currentCoroutineContext().ensureActive()
            return result
        }

        override suspend fun reconnect(): Boolean {
            currentCoroutineContext().ensureActive()
            val ok = CoreServiceManager.reloadForFailover()
            currentCoroutineContext().ensureActive()
            return ok
        }

        /** 后台写的通知文字；没写是 null */
        private fun words(part: String, values: Map<String, String> = emptyMap()): String? =
            FatbeeFeatures.words(Feature.FAILOVER, part, FatbeeLang.of(service), values)

        override fun giveUp() = giveUp(service)

        override fun selected(): String? = MmkvManager.getSelectServer()
        /** 测的这十几秒里线路更新过、编号作废了的，选不上，原来选中的不变 */
        override fun select(guid: String) {
            MmkvManager.setSelectServer(guid)
        }
        override fun lines(): List<String> = memberLines()
        override fun preferred(): List<String> = FatbeeLineGroups.preferredLines()
        override fun byGroup(): Boolean = FatbeeLineGroups.chosenByGroup(selected())
        override suspend fun measure(guids: List<String>): Map<String, Long> = FatbeeProbeService.measure(service, guids)

        override fun history(): List<Long> = pastSwitches()
        override fun backAt(): Long = kv.decodeLong(KEY_BACK_AT, 0L)

        override fun switched(from: String, to: String) {
            val was = markOf(from)
            val change = LineSwitch(was.name, nameOf(to), System.currentTimeMillis(), was.id, was.place)
            LogUtil.i(AppConfig.TAG, "FatBee: line switched automatically")
            kv.encode(KEY_HISTORY, (history() + change.at).takeLast(FailoverRunner.MAX_IN_WINDOW).joinToString(","))
            kv.encode(KEY_LAST, JsonUtil.toJson(change))
            show(
                service,
                words("notice_title", mapOf("to" to change.to)) ?: service.getString(R.string.fatbee_failover_title, change.to),
                words("notice", mapOf("from" to change.from, "to" to change.to)) ?: service.getString(R.string.fatbee_failover_text, change.from, change.to),
                back = true,
            )
            MessageHelper.sendMsg2UI(service, AppConfig.MSG_FATBEE_LINE_CHANGED, "")
        }
    }

    /** 不响铃的通知（会员没允许通知就不出，App 首页还有一条提示） */
    private fun show(service: Service, title: String, text: String, back: Boolean) {
        runCatching {
            NotificationHelper.ensureNotificationChannel(
                context = service, channelId = CHANNEL_ID, channelNameRes = R.string.fatbee_failover_channel,
                importance = NotificationManager.IMPORTANCE_DEFAULT,
            ) { setSound(null, null) }
            val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            val open = PendingIntent.getActivity(service, REQUEST_OPEN, Intent(service, MainActivity::class.java), flags)
            val builder = NotificationCompat.Builder(service, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_name)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setSilent(true)
                .setContentIntent(open)
            if (back) {
                val intent = Intent(AppConfig.BROADCAST_ACTION_SERVICE)
                    .setPackage(AppConfig.ANG_PACKAGE)
                    .putExtra("key", AppConfig.MSG_FATBEE_SWITCH_BACK)
                builder.addAction(
                    R.drawable.ic_restore_24dp, service.getString(R.string.fatbee_failover_back),
                    PendingIntent.getBroadcast(service, REQUEST_BACK, intent, flags),
                )
            }
            notifications(service).notify(NOTIFICATION_ID, builder.build())
        }.onFailure { LogUtil.w(AppConfig.TAG, "FatBee: failover notification not shown", it) }
    }
}
