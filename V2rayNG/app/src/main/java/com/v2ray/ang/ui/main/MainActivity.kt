package com.v2ray.ang.ui.main

import android.content.Intent
import android.os.SystemClock
import androidx.appcompat.app.AlertDialog
import com.v2ray.ang.fatbee.FatbeeAutoStart
import com.v2ray.ang.fatbee.FatbeeFeatures
import com.v2ray.ang.fatbee.FatbeeLineGroups
import com.v2ray.ang.fatbee.FatbeeSelection
import com.v2ray.ang.fatbee.FatbeeBuy
import com.v2ray.ang.fatbee.FatbeeForeground
import com.v2ray.ang.fatbee.FatbeeGate
import com.v2ray.ang.fatbee.blocked
import com.v2ray.ang.fatbee.hasWarning
import com.v2ray.ang.fatbee.FatbeeSession
import com.v2ray.ang.fatbee.Feature
import com.v2ray.ang.fatbee.FeatureActivity
import com.v2ray.ang.fatbee.FatbeeSync
import com.v2ray.ang.fatbee.LoginActivity
import com.v2ray.ang.fatbee.FatbeePrefs
import com.v2ray.ang.fatbee.ui.FatbeeMainScreen
import com.v2ray.ang.fatbee.ui.FbScreen
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.v2ray.ang.AngApplication
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.enums.PermissionType
import com.v2ray.ang.extension.toast
import com.v2ray.ang.extension.toastError
import com.v2ray.ang.extension.toastSuccess
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsChangeManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.handler.SubscriptionInfoParser
import com.v2ray.ang.helper.MessageHelper
import com.v2ray.ang.ui.AboutActivity
import com.v2ray.ang.ui.backup.BackupActivity
import com.v2ray.ang.ui.base.HelperBaseComponentActivity
import com.v2ray.ang.ui.logcat.LogcatActivity
import com.v2ray.ang.ui.perappproxy.PerAppProxyActivity
import com.v2ray.ang.ui.routing.RoutingSettingActivity
import com.v2ray.ang.ui.server.ProfileEditorResult
import com.v2ray.ang.ui.server.ServerCustomConfigActivity
import com.v2ray.ang.ui.server.ServerGroupActivity
import com.v2ray.ang.ui.server.ServerHttpActivity
import com.v2ray.ang.ui.server.ServerHysteria2Activity
import com.v2ray.ang.ui.server.ServerProxyChainActivity
import com.v2ray.ang.ui.server.ServerShadowsocksActivity
import com.v2ray.ang.ui.server.ServerSocksActivity
import com.v2ray.ang.ui.server.ServerTrojanActivity
import com.v2ray.ang.ui.server.ServerVlessActivity
import com.v2ray.ang.ui.server.ServerVmessActivity
import com.v2ray.ang.ui.server.ServerWireguardActivity
import com.v2ray.ang.ui.settings.SettingsActivity
import com.v2ray.ang.ui.subscription.SubSettingActivity
import com.v2ray.ang.ui.userasset.UserAssetActivity
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

class MainActivity : HelperBaseComponentActivity() {

    private val mainViewModel: MainViewModel by viewModels {
        MainViewModel.Factory(application, MainRepository(application as AngApplication))
    }

    private val requestVpnPermission =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (it.resultCode == RESULT_OK) startV2Ray()
        }

    private val profileEditorLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != RESULT_OK) return@registerForActivityResult
            val data = result.data ?: return@registerForActivityResult
            val action = data.getStringExtra(ProfileEditorResult.EXTRA_ACTION)
                ?: return@registerForActivityResult
            if (action != ProfileEditorResult.ACTION_SAVED &&
                action != ProfileEditorResult.ACTION_DELETED
            ) return@registerForActivityResult
            val restartService = data.getBooleanExtra(
                ProfileEditorResult.EXTRA_RESTART_SERVICE, false
            )
            val selectedProfileSaved = action == ProfileEditorResult.ACTION_SAVED &&
                    data.getStringExtra(ProfileEditorResult.EXTRA_GUID) == mainViewModel.uiState.value.selectedGuid
            mainViewModel.onAction(MainAction.RefreshGroups)
            if (restartService || selectedProfileSaved) LauncherManager.restartService(this)
        }

    private val settingsActivityLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            val restartService = SettingsChangeManager.consumeRestartService()
            val refreshGroups = SettingsChangeManager.consumeSetupGroupTab()
            mainViewModel.refreshUiSettings()
            if (refreshGroups) mainViewModel.onAction(MainAction.RefreshGroups)
            if (restartService) LauncherManager.restartService(this)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // fatbee: 没登录先去登录页
        if (!FatbeeSession.isLoggedIn()) {
            openLogin(null)
            return
        }
        FatbeeSelection.repair()   // 以前导进来的别人的线路，不再当成选中的显示出来
        mainViewModel.onAction(MainAction.Initialize)
        com.v2ray.ang.helper.NotificationHelper.renameServiceChannel(this)

        checkAndRequestPermission(PermissionType.POST_NOTIFICATIONS) {}
        syncFatbee()
        // 全新打开才自动连；转屏、换语言重建页面时不连（会员可能刚手动断开）
        if (savedInstanceState == null) autoConnect()
    }

    /** 会员开了“打开软件自动连接”：等连接状态问清楚、跟面板同步完（最多等 5 秒，网络不好也不干等），再连 */
    private fun autoConnect() {
        if (!FatbeeFeatures.isOn(Feature.AUTO_CONNECT)) return
        lifecycleScope.launch {
            delay(1_500)
            withTimeoutOrNull(5_000) { FatbeePrefs.syncDone.first { it } }
            // 刚登录、还在替会员挑最快的线路：先不连，挑完由会员自己点
            if (FatbeePrefs.autoPickPending || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@launch
            val verdict = FatbeeAutoStart.onOpen(this@MainActivity, mainViewModel.uiState.value.isRunning)
            LogUtil.i(AppConfig.TAG, "FatBee: auto connect $verdict")
            if (verdict == FatbeeAutoStart.Verdict.START) startV2Ray()
        }
    }

    // ---------- fatbee: 跟 Xboard 面板同步 ----------

    /** 上次同步成功的时间（开机以来的毫秒，手机睡着也算）；0 = 还没成功过 */
    private var syncedAt = 0L
    private var syncJob: Job? = null

    /** 离开过 App 再回来（比如在官网买完切回来）：套餐、流量、线路可能都变了，悄悄再同步一次 */
    override fun onResume() {
        super.onResume()
        // 等这一轮回到前台的事都办完再看
        window.decorView.post {
            val returned = FatbeeForeground.takeReturned()
            if (isFinishing) return@post
            mainViewModel.checkService()   // 连着的那个服务可能已经被系统杀掉了
            if (!FatbeeSession.isLoggedIn()) return@post signedOut()   // 在别处（快捷开关、工单）发现登录失效了
            if (syncJob?.isActive == true) return@post
            if (FatbeeSync.shouldSync(returned, FatbeeSession.lastInfo()?.hasWarning() == true, syncedAt, SystemClock.elapsedRealtime())) syncFatbee(quiet = true)
        }
    }

    /** 登录失效：断开，回登录页说一声 */
    private fun signedOut() {
        LauncherManager.stopService(this)
        openLogin(getString(R.string.fatbee_session_expired))
    }

    /** 断开，并盯着它真的停了（见 MainViewModel.stopRequested） */
    private fun stopVpn() {
        LauncherManager.stopService(this)
        mainViewModel.stopRequested()
    }

    private var gateJob: Job? = null

    /** 刚替他去连，随后的同步要是说账号不能用，也要弹窗（这时可能还没显示“已连接”） */
    private var connecting = false

    /**
     * 会员自己点的连接、换线：面板明确说到期、用完、被封就不连，弹窗说清楚（见 [FatbeeGate]）。
     * 手上的信息说能用就直接 [go]，不先问面板。
     */
    private fun whenUsable(go: () -> Unit) {
        if (FatbeeGate.blocked() == null) return go()
        if (gateJob?.isActive == true) return
        FatbeePrefs.newConnecting()
        gateJob = lifecycleScope.launch {
            when (FatbeeGate.check()) {
                FatbeeGate.Verdict.SIGNED_OUT -> signedOut()
                FatbeeGate.Verdict.BLOCKED -> {
                    stopVpn()
                    FatbeeSession.reloadInfo()
                    FatbeeGate.alert.value = true
                }
                FatbeeGate.Verdict.GO -> {
                    // 刚付完款：到期时登录的手里还没有线路，先拿到再连；有线路的先连，随后再更新
                    val noLines = MmkvManager.getSelectServer().isNullOrEmpty()
                    if (noLines) {
                        syncJob?.join()
                        syncFatbee(quiet = true)
                        syncJob?.join()
                        mainViewModel.refreshSelectedGuid()
                        // 问不到面板放行的，手里又一条线路都没有（到期时登录的）：没东西可连，说一声，别一直“正在连接”
                        if (MmkvManager.getSelectServer().isNullOrEmpty()) {
                            FatbeeGate.notStarted.value++
                            if (!FatbeeGate.alert.value) toast(R.string.fatbee_error_network, long = true)
                            return@launch
                        }
                    }
                    if (FatbeePrefs.connectingCancelled()) return@launch
                    go()
                    connecting = true
                    if (!noLines && syncJob?.isActive != true) syncFatbee(quiet = true)
                }
            }
        }
    }

    private fun openLogin(message: String?) {
        startActivity(
            Intent(this, LoginActivity::class.java)
                .putExtra(LoginActivity.EXTRA_MESSAGE, message)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        finish()
    }

    /**
     * 每次打开 App：后台拿最新的流量 / 到期信息和节点（站长换了、加了、删了节点都会同步过来）。
     * [quiet]：回到前台时顺手同步，什么提示都不弹
     */
    private fun syncFatbee(showResult: Boolean = false, quiet: Boolean = false) {
        if (!quiet) {   // 回到前台时，界面自己会读这两样（见 FatbeeMainScreen 的 ON_RESUME）
            // 后台的功能开关和文字：跟节点同步分开拉，慢了、读不到都不耽误节点
            lifecycleScope.launch(Dispatchers.IO) {
                if (runCatching { FatbeeFeatures.refresh() }.getOrDefault(false)) LauncherManager.restartService(this@MainActivity)   // 没在连接就什么也不会发生
            }
            // 线路页的推荐分组：读不到就不显示
            lifecycleScope.launch(Dispatchers.IO) { runCatching { FatbeeLineGroups.refresh() } }
        }
        // “前往官网购买”写什么、打开哪里：读不到就保持原来的
        lifecycleScope.launch(Dispatchers.IO) { runCatching { FatbeeBuy.refresh() } }
        syncJob = lifecycleScope.launch(Dispatchers.IO) {
            val result = FatbeeSync.sync()
            withContext(Dispatchers.Main) {
                FatbeePrefs.syncDone.value = true
                val connecting = connecting.also { this@MainActivity.connecting = false }
                when (result) {
                    FatbeeSync.Result.SessionExpired -> signedOut()
                    is FatbeeSync.Result.Ok -> {
                        // 一条线路都没拿到（到期、流量用完、订阅没下载成）不算成功：下次回来马上再试，会员在网页续了费也能很快恢复
                        if (result.nodeCount > 0) syncedAt = SystemClock.elapsedRealtime()
                        val blocked = result.info.blocked() != null
                        if (blocked) {
                            // 连着的时候到期、用完、被封了：断开，说清楚，不留着一个上不了网的“已连接”
                            val running = mainViewModel.uiState.value.isRunning
                            stopVpn()
                            if (running || connecting) FatbeeGate.alert.value = true
                        } else {
                            // 正连着的那条换了地址、端口、密钥：让 VPN 服务自己比一比，变了就重连（没在连接就什么也不会发生）
                            MessageHelper.sendMsg2Service(this@MainActivity, AppConfig.MSG_FATBEE_LINES_UPDATED, "")
                        }
                        val subId = FatbeeSession.subscriptionId
                        mainViewModel.setupGroupTab(forceRefresh = true).invokeOnCompletion {
                            if (subId != null) runOnUiThread { mainViewModel.onAction(MainAction.SelectGroup(subId)) }
                        }
                        if (result.nodeCount == 0 && !quiet && !blocked) toast(R.string.fatbee_no_nodes, long = true)
                        else if (showResult) toast(R.string.fatbee_refreshed)
                    }
                    is FatbeeSync.Result.Failed -> if (showResult) toast(R.string.fatbee_error_network) // 网络不好就先用上次的节点
                }
            }
        }
    }

    /** 新界面“我的”页打开原版的设置页；用 settingsActivityLauncher，返回时会按需重连、刷新 */
    private fun openFatbeeScreen(screen: FbScreen) {
        val intent = when (screen) {
            FbScreen.PerAppProxy -> Intent(this, PerAppProxyActivity::class.java)
            FbScreen.Settings -> Intent(this, SettingsActivity::class.java)
            FbScreen.Routing -> Intent(this, RoutingSettingActivity::class.java)
            FbScreen.Features -> Intent(this, FeatureActivity::class.java)
        }
        settingsActivityLauncher.launch(intent)
    }

    private fun confirmLogout() {
        AlertDialog.Builder(this)
            .setMessage(R.string.fatbee_logout_confirm)
            .setPositiveButton(R.string.fatbee_logout) { _, _ ->
                FatbeeSync.logout(this)
                openLogin(null)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    @Composable
    override fun ScreenContent() {
        BackHandler { moveTaskToBack(false) }
        // fatbee: 默认显示胖蜜蜂新界面；管理员可以切回原版界面
        val originalUi by FatbeePrefs.originalUi.collectAsState()
        if (!originalUi) {
            FatbeeMainScreen(
                viewModel = mainViewModel,
                onAction = ::handleMainAction,
                onRefresh = { syncFatbee(showResult = true) },
                onOpen = ::openFatbeeScreen,
                onLogout = ::confirmLogout,
            )
            return
        }
        MainScreen(
            mainViewModel = mainViewModel,
            onAction = ::handleMainAction,
            onNavigate = { route -> navigateTo(route) },
        )
    }

    private fun handleMainAction(action: MainAction) {
                when (action) {
                    MainAction.ToggleService -> handleFabAction()
                    MainAction.TestCurrentServer -> handleLayoutTestClick()
                    MainAction.ImportQRcode -> importQRcode()
                    MainAction.ImportClipboard -> importClipboard()
                    MainAction.ImportConfigLocal -> importConfigLocal()
                    is MainAction.ImportManually -> importManually(action.type)
                    MainAction.RestartService -> whenUsable { LauncherManager.restartServiceOrStart(this, ::requestServiceStart) }
                    MainAction.LocateSelectedServer -> mainViewModel.triggerLocateSelectedServer()
                    is MainAction.SelectServer -> setSelectServer(action.guid)
                    is MainAction.EditServer -> editServer(action.guid, action.profile)
                    is MainAction.ShareClipboard -> shareToClipboard(action.guid)
                    is MainAction.ShareFullContent -> shareFullContentAsync(action.guid)
                    is MainAction.OpenSubscriptionLink -> openSubscriptionLink(action.url)
                    else -> mainViewModel.onAction(action)
                }
    }

    private fun shareToClipboard(guid: String): Boolean =
        AngConfigManager.share2Clipboard(this, guid) == 0

    private fun shareFullContentAsync(guid: String) {
        lifecycleScope.launch(Dispatchers.IO) {
            val result = AngConfigManager.shareFullContent2Clipboard(this@MainActivity, guid)
            withContext(Dispatchers.Main) {
                if (result == 0) toastSuccess(R.string.toast_success)
                else toastError(R.string.toast_failure)
            }
        }
    }

    private fun openSubscriptionLink(url: String) {
        // Links come from a remote panel, so only http(s) and tg:// are ever handed to ACTION_VIEW.
        val safeUrl = SubscriptionInfoParser.sanitizeLink(url) ?: return
        Utils.openUri(this, safeUrl)
    }

    private fun navigateTo(destination: MainDestination) {
        val intent = when (destination) {
            MainDestination.Subscriptions -> Intent(this, SubSettingActivity::class.java)
            MainDestination.PerAppProxy -> Intent(this, PerAppProxyActivity::class.java)
            MainDestination.Routing -> Intent(this, RoutingSettingActivity::class.java)
            MainDestination.UserAssets -> Intent(this, UserAssetActivity::class.java)
            MainDestination.Settings -> Intent(this, SettingsActivity::class.java)
            MainDestination.Logcat -> Intent(this, LogcatActivity::class.java)
            MainDestination.BackupRestore -> Intent(this, BackupActivity::class.java)
            MainDestination.About -> Intent(this, AboutActivity::class.java)
            MainDestination.FatbeeNewUi -> {
                FatbeePrefs.setOriginalUi(false)
                return
            }
            MainDestination.Logout -> {
                confirmLogout()
                return
            }
            MainDestination.Promotion -> {
                Utils.openUri(
                    this,
                    "${Utils.decode(AppConfig.APP_PROMOTION_URL)}?t=${System.currentTimeMillis()}"
                )
                return
            }
        }
        settingsActivityLauncher.launch(intent)
    }

    private fun handleFabAction() {
        if (mainViewModel.uiState.value.isRunning) {
            stopVpn()
        } else {
            whenUsable(::requestServiceStart)
        }
    }

    private fun requestServiceStart() {
        if (!SettingsManager.isVpnMode()) {
            startV2Ray()
            return
        }
        val intent = VpnService.prepare(this)
        if (intent == null) startV2Ray() else requestVpnPermission.launch(intent)
    }

    private fun handleLayoutTestClick() {
        if (mainViewModel.uiState.value.isRunning) {
            mainViewModel.testCurrentServerRealPing()
        }
    }

    private fun startV2Ray() {
        if (mainViewModel.uiState.value.selectedGuid.isNullOrEmpty()) {
            toast(R.string.title_file_chooser)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN
        ) {
            checkAndRequestPermission(PermissionType.ACCESS_LOCAL_NETWORK) {}
        }
        LauncherManager.startService(this)
    }

    private fun importManually(createConfigType: Int) {
        val intent = when (createConfigType) {
            EConfigType.POLICYGROUP.value -> Intent(this, ServerGroupActivity::class.java)
            EConfigType.PROXYCHAIN.value -> Intent(this, ServerProxyChainActivity::class.java)
            EConfigType.VMESS.value -> Intent(this, ServerVmessActivity::class.java)
            EConfigType.VLESS.value -> Intent(this, ServerVlessActivity::class.java)
            EConfigType.SHADOWSOCKS.value -> Intent(this, ServerShadowsocksActivity::class.java)
            EConfigType.SOCKS.value -> Intent(this, ServerSocksActivity::class.java)
            EConfigType.HTTP.value -> Intent(this, ServerHttpActivity::class.java)
            EConfigType.TROJAN.value -> Intent(this, ServerTrojanActivity::class.java)
            EConfigType.WIREGUARD.value -> Intent(this, ServerWireguardActivity::class.java)
            EConfigType.HYSTERIA2.value -> Intent(this, ServerHysteria2Activity::class.java)
            else -> Intent(this, ServerHttpActivity::class.java).apply {
                putExtra("createConfigType", createConfigType)
            }
        }.apply {
            putExtra("subscriptionId", mainViewModel.uiState.value.selectedGroupId)
        }
        profileEditorLauncher.launch(intent)
    }

    private fun importQRcode() {
        launchQRCodeScanner { scanResult ->
            if (scanResult != null) {
                mainViewModel.onAction(MainAction.ImportBatchConfig(scanResult))
            }
        }
    }

    private fun importClipboard() {
        try {
            val text = Utils.getClipboard(this)
            mainViewModel.onAction(MainAction.ImportBatchConfig(text))
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to import config from clipboard", e)
        }
    }

    private fun importConfigLocal() {
        launchFileChooser { uri ->
            if (uri == null) return@launchFileChooser
            try {
                contentResolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
                    mainViewModel.onAction(MainAction.ImportBatchConfig(reader.readText()))
                }
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to read content from URI", e)
            }
        }
    }

    private fun editServer(guid: String, profile: ProfileItem) {
        val activityClass = when (profile.configType) {
            EConfigType.CUSTOM -> ServerCustomConfigActivity::class.java
            EConfigType.POLICYGROUP -> ServerGroupActivity::class.java
            EConfigType.PROXYCHAIN -> ServerProxyChainActivity::class.java
            EConfigType.VMESS -> ServerVmessActivity::class.java
            EConfigType.VLESS -> ServerVlessActivity::class.java
            EConfigType.SHADOWSOCKS -> ServerShadowsocksActivity::class.java
            EConfigType.SOCKS -> ServerSocksActivity::class.java
            EConfigType.HTTP -> ServerHttpActivity::class.java
            EConfigType.TROJAN -> ServerTrojanActivity::class.java
            EConfigType.WIREGUARD -> ServerWireguardActivity::class.java
            EConfigType.HYSTERIA2 -> ServerHysteria2Activity::class.java
            else -> ServerHttpActivity::class.java
        }
        val intent = Intent(this, activityClass).apply {
            putExtra("guid", guid)
            putExtra("isRunning", mainViewModel.uiState.value.isRunning)
            putExtra("createConfigType", profile.configType.value)
            putExtra("subscriptionId", mainViewModel.uiState.value.selectedGroupId)
        }
        profileEditorLauncher.launch(intent)
    }

    private fun setSelectServer(guid: String) {
        val selected = mainViewModel.uiState.value.selectedGuid
        if (guid == selected) return
        // fatbee: 点的这一下正好碰上线路更新、编号作废了：在新列表里找回同一条；已经下架了就只刷新列表，连接不动
        val before = MmkvManager.getSelectServer()
        val now = FatbeeSelection.select(guid, mainViewModel.shownProfile(guid))
        if (now != guid) mainViewModel.onAction(MainAction.RefreshGroups)
        if (now == null) return
        mainViewModel.refreshSelectedGuid()
        if (now == before) return
        // 没在连着：只是换了选中的，不用问面板
        if (mainViewModel.uiState.value.isRunning) whenUsable { LauncherManager.restartService(this) } else LauncherManager.restartService(this)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BUTTON_B) {
            moveTaskToBack(false)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}
