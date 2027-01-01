package com.v2ray.ang.core

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.ContextCompat
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.extension.isComplexType
import com.v2ray.ang.extension.toast
import com.v2ray.ang.extension.toastError
import com.v2ray.ang.fatbee.Blocked
import com.v2ray.ang.fatbee.FatbeeAutoStart
import com.v2ray.ang.fatbee.FatbeeGate
import com.v2ray.ang.fatbee.FatbeeLineGroups
import com.v2ray.ang.fatbee.FatbeePrefs
import com.v2ray.ang.fatbee.FatbeeSelection
import com.v2ray.ang.fatbee.FatbeeSession
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.helper.MessageHelper
import com.v2ray.ang.root.RootManager
import com.v2ray.ang.service.CoreProxyOnlyService
import com.v2ray.ang.service.CoreRootService
import com.v2ray.ang.service.CoreVpnService
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

object LauncherManager {

    /** Quick Settings tile and home screen widget. */
    fun startServiceFromToggle(context: Context): Boolean {
        // fatbee: 快捷开关、小组件也按会员的流程走：没登录、没允许过 VPN 连接，都先请他打开软件
        if (!FatbeeSession.isLoggedIn()) {
            context.toast(R.string.fatbee_toggle_login_first)
            return false
        }
        if (!FatbeeAutoStart.hasPermission(context)) {
            context.toast(R.string.fatbee_toggle_open_first)
            return false
        }
        FatbeeSelection.repair()
        if (MmkvManager.getSelectServer().isNullOrEmpty()) {
            context.toast(R.string.fatbee_no_nodes_short)
            return false
        }
        try {
            startIfUsable(context, sayWhy = true)
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "LauncherManager: ${e.message}", e)
            context.toast(e.message ?: e.javaClass.simpleName)
            return false
        }
        return true
    }

    fun startService(context: Context, guid: String? = null) {
        LogUtil.i(AppConfig.TAG, "LauncherManager: startService from ${context::class.java.simpleName}")

        // fatbee: 指明了要连哪条（自动化软件以前存下的）：要登录着，还得是会员自己的线路，不然不连，选中的也不动
        if (guid != null) {
            if (!FatbeeSession.isLoggedIn()) {
                context.toast(R.string.fatbee_toggle_login_first)
                return
            }
            if (!FatbeeSelection.isOwn(guid) || !MmkvManager.setSelectServer(guid)) {
                LogUtil.w(AppConfig.TAG, "FatBee: the requested line is not the member's, not connecting")
                context.toast(R.string.toast_config_file_invalid)
                return
            }
            FatbeeLineGroups.unfollow()   // 跟会员自己挑了线路一样
        }

        try {
            startIfUsable(context, sayWhy = false)
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "LauncherManager: ${e.message}", e)
            context.toast(e.message ?: e.javaClass.simpleName)
        }
    }

    fun stopService(context: Context) {
        //context.toast(R.string.toast_services_stop)
        MessageHelper.sendMsg2Service(context, AppConfig.MSG_STATE_STOP, "")
    }

    /** fatbee: “正在连接…”时会员点了取消。服务可能还没起来、收不到停止消息，所以再记一笔，它起来时自己看（见 CoreServiceManager.startCoreLoop） */
    fun cancelStart(context: Context) {
        LogUtil.i(AppConfig.TAG, "FatBee: connecting cancelled by the member")
        FatbeePrefs.cancelConnecting()
        stopService(context)
    }

    /** Restarts the active daemon without starting a stopped service. */
    fun restartService(context: Context) {
        MessageHelper.sendMsg2Service(context, AppConfig.MSG_STATE_RESTART, "")
    }

    /** Restarts the active daemon, or delegates to the caller's permission-aware start flow. */
    fun restartServiceOrStart(context: Context, startIfStopped: () -> Unit) {
        MessageHelper.sendMsg2ServiceForResult(context, AppConfig.MSG_STATE_RESTART, "") { handled ->
            if (!handled) startIfStopped()
        }
    }

    /**
     * fatbee: 不管从哪里连（快捷开关、小组件、重连；开机和系统自己拉起来的更早就拦下了），手上的信息说不能用就先问面板，明确说到期、用完、被封才不连，
     * 问不到的放行；能用的直接连。会员在首页点的“连接”已经问过了（见 MainActivity.whenUsable），到这里直接过。
     */
    private fun startIfUsable(context: Context, sayWhy: Boolean) {
        if (!FatbeeGate.mustAsk()) return startContextService(context)
        FatbeePrefs.newConnecting()
        FatbeeGate.scope.launch(Dispatchers.Main) {
            val verdict = FatbeeGate.check()
            LogUtil.i(AppConfig.TAG, "FatBee: account looked unusable, asked the panel: $verdict")
            if (verdict == FatbeeGate.Verdict.GO) {
                if (FatbeePrefs.connectingCancelled()) return@launch
                try {
                    startContextService(context)
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "LauncherManager: ${e.message}", e)
                    if (sayWhy) context.toast(e.message ?: e.javaClass.simpleName)
                }
                return@launch
            }
            MessageHelper.sendMsg2UI(context, AppConfig.MSG_STATE_NOT_RUNNING, "")
            if (!sayWhy) return@launch
            context.toast(
                when (FatbeeGate.blocked()) {
                    Blocked.BANNED -> R.string.fatbee_banned_title
                    Blocked.EXPIRED -> R.string.fatbee_no_service_title
                    Blocked.EXHAUSTED -> R.string.fatbee_no_data_title_pack
                    null -> R.string.fatbee_toggle_login_first
                }
            )
        }
    }

    @Throws(Exception::class)
    private fun startContextService(context: Context) {
        // Note: isRunning check is removed here to avoid loading Native libraries in the UI process.
        // The check is performed in CoreServiceManager when the service starts in the daemon process.

        FatbeePrefs.newConnecting()   // fatbee: 重新连了，上次的取消不算
        // fatbee: 不管从哪里连（首页、磁贴、小组件、开机、重连），都只连会员自己的线路
        FatbeeSelection.repair()
        val guid = MmkvManager.getSelectServer()
            ?: run {
                LogUtil.e(AppConfig.TAG, "LauncherManager: No server selected")
                error(context.getString(R.string.fatbee_no_nodes_short))
            }

        val config = MmkvManager.decodeServerConfig(guid)
            ?: run {
                LogUtil.e(AppConfig.TAG, "LauncherManager: Failed to decode server config")
                error(context.getString(R.string.toast_config_file_invalid))
            }

        if (!config.configType.isComplexType()
            && !Utils.isValidUrl(config.server)
            && !Utils.isPureIpAddress(config.server.orEmpty())
        ) {
            LogUtil.e(AppConfig.TAG, "LauncherManager: Invalid server configuration")
            error(context.getString(R.string.toast_config_file_invalid))
        }

        SettingsManager.refreshRuntimeSocksPort()

        if (config.insecure == true && config.pinnedCA256.isNullOrEmpty()) {
            context.toastError(R.string.toast_allow_insecure_deprecated)
            Utils.setClipboard(context, context.getString(R.string.toast_allow_insecure_deprecated))
        }

        if (MmkvManager.decodeSettingsBool(AppConfig.PREF_PROXY_SHARING)) {
            context.toast(R.string.toast_warning_pref_proxysharing_short)
        } else {
            context.toast(R.string.toast_services_start)
        }

        val isRootMode = SettingsManager.isRootMode()
        if (isRootMode && !RootManager.isRootAvailable()) {
            LogUtil.e(AppConfig.TAG, "LauncherManager: root mode requires root but none available")
            error(context.getString(R.string.toast_root_required))
        }

        val intent = if (isRootMode) {
            LogUtil.i(AppConfig.TAG, "LauncherManager: Starting Root service")
            Intent(context.applicationContext, CoreRootService::class.java)
        } else if (SettingsManager.isVpnMode()) {
            LogUtil.i(AppConfig.TAG, "LauncherManager: Starting VPN service")
            Intent(context.applicationContext, CoreVpnService::class.java)
        } else {
            LogUtil.i(AppConfig.TAG, "LauncherManager: Starting Proxy service")
            Intent(context.applicationContext, CoreProxyOnlyService::class.java)
        }

        try {
            ContextCompat.startForegroundService(context, intent)
        } catch (e: SecurityException) {
            LogUtil.e(AppConfig.TAG, "LauncherManager: Missing permission to start foreground service", e)
            throw IllegalStateException(e.message ?: e.javaClass.simpleName, e)
        } catch (e: RuntimeException) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                e.javaClass.name == "android.app.ForegroundServiceStartNotAllowedException"
            ) {
                LogUtil.e(AppConfig.TAG, "LauncherManager: Foreground service start not allowed", e)
                throw IllegalStateException(e.message ?: e.javaClass.simpleName, e)
            }
            throw e
        }
    }
}
