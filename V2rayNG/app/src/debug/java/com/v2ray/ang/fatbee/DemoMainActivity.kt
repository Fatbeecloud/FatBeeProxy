package com.v2ray.ang.fatbee

import android.util.Log
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.v2ray.ang.AngApplication
import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.dto.entities.SubscriptionCache
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.extension.toast
import com.v2ray.ang.fatbee.ui.FatbeeMainContent
import com.v2ray.ang.ui.base.BaseComponentActivity
import com.v2ray.ang.ui.main.MainAction
import com.v2ray.ang.ui.main.MainRepository
import com.v2ray.ang.ui.main.MainUiState
import com.v2ray.ang.ui.main.MainViewModel
import com.v2ray.ang.ui.main.ServerRowUiModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 只在调试版里：用假数据把主界面画出来，截图给站长验收（主界面要登录才能进，规定不能自动登录）。
 * 不连面板、不连任何线路。打开方式（adb）：
 *   am start -n com.fatbeecloud.app.debug/com.v2ray.ang.fatbee.DemoMainActivity --es scene <场景>
 * 场景：normal 正常 / low 流量不到一成 / testing 测速中 / tested 测完 / expired 到期 / nodata 流量用完 / trial 试用 / pack 流量包会员 / addon 包月又有流量包 / autopick 首次自动选线路
 * / stars 收藏和最近用过 / renamed 接着 stars 打开：线路都改了名
 * / live 点“连接”、选线路都是真的（走正式的连接流程），线路用 --es seed 摆的假线路；接着上次的状态打开就不带 seed，加 --ez idle true 只摆线路不连
 * 加 --ez running true：摆成已连接；加 --es carrier telecom：当作会员点过“线路推荐”里的电信
 * 加 --es mock http://10.0.2.2:8765：“今日促销/公告”和一键升级改连电脑上的假面板 / 假官网
 * （fatbee-release/mock-server.py），用来真点一遍公告页、升级弹窗、下载和核对。
 */
class DemoMainActivity : BaseComponentActivity() {

    private val gib = 1073741824L

    private fun row(i: Int, name: String, delay: Long = 0L): ServerRowUiModel {
        val p = ProfileItem(configType = EConfigType.VLESS, remarks = name, server = "demo-$i.invalid", serverPort = "443").apply { security = "reality" }
        return ServerRowUiModel("demo-$i", p, name, "", "VLESS", delay, "")
    }

    private val names = listOf("🇭🇰 香港 01 · 演示", "🇭🇰 香港 02 · 演示", "🇯🇵 东京 01 · 演示", "🇸🇬 新加坡 01 · 演示", "🇺🇸 洛杉矶 01 · 演示", "🇺🇸 圣何塞 02 · 演示")
    private val newNames = listOf("🇭🇰👑 香港 01 · 演示 🟢", "🇭🇰 香港 B · 演示", "🇯🇵 日本 A · 演示", "🇸🇬 新加坡 01 · 演示 🔴", "🇺🇸 美西 A · 演示", "🇺🇸 圣何塞 02 · 演示")
    private val delays = listOf(86L, 132L, 61L, 148L, 203L, -1L)

    private fun info(scene: String): SubscribeInfo {
        val now = System.currentTimeMillis() / 1000
        val total = (if (scene == "trial") 10 else 100) * gib
        val used = when (scene) {
            "low" -> (total * 0.93).toLong()
            "nodata" -> total
            "trial" -> 2 * gib
            else -> (total * 0.38).toLong()
        }
        return SubscribeInfo(
            subscribeUrl = "", email = "demo@example.com",
            planName = if (scene == "trial") "试用套餐（演示）" else "标准 100G（演示）",
            upload = used / 10, download = used - used / 10, total = total,
            // pack：流量包会员，没有到期日、不重置；其余场景手里也有一份流量包
            expiredAt = if (scene == "pack") null else if (scene == "expired") now - 86400 else now + 19 * 86400L,
            resetDay = if (scene == "pack") null else 12, trial = scene == "trial", planId = 1,
            addons = when (scene) {
                "pack" -> listOf(AddonRecord(total - used, dataPack = true))
                "addon" -> listOf(AddonRecord(20 * gib, dataPack = true))
                else -> null
            },
        )
    }

    /** --es tasker 编号（或 default）：替自动化软件发一次“连接”，带的东西跟它存下的一样（adb 发不了这种参数） */
    private fun tasker(guid: String) {
        val setting = android.os.Bundle().apply {
            putBoolean(AppConfig.TASKER_EXTRA_BUNDLE_SWITCH, true)
            putString(AppConfig.TASKER_EXTRA_BUNDLE_GUID, if (guid == "default") AppConfig.TASKER_DEFAULT_GUID else guid)
        }
        sendBroadcast(android.content.Intent(this, com.v2ray.ang.receiver.TaskerReceiver::class.java).putExtra(AppConfig.TASKER_EXTRA_BUNDLE, setting))
    }

    /**
     * --es seed 18081,18082：只在模拟器里用。摆几条指向电脑本机（10.0.2.2）SOCKS 的假线路并连上第一条，
     * 用来实测“自动换线”“通知栏网速”“开机启动”这些要真连接的功能。不碰真账号，也不连我们的线路和面板。
     */
    private fun seed(ports: String) {
        if (FatbeeAppNotices.debugPanel == null) FatbeeAppNotices.debugPanel = "http://10.0.2.2:1"
        val subId = "demo-sub"
        FatbeeSession.saveLogin("Bearer demo", "demo")
        MmkvManager.encodeSubscription(subId, SubscriptionItem(remarks = "demo", enabled = false))
        FatbeeSession.subscriptionId = subId
        val guids = ports.split(",").map { port ->
            MmkvManager.encodeServerConfig(
                "demo-$port", ProfileItem(configType = EConfigType.SOCKS, remarks = "测试线 $port", server = "10.0.2.2", serverPort = port, subscriptionId = subId),
            )
        }
        MmkvManager.encodeServerList(guids.toMutableList(), subId)
        FatbeeFeatures.choose(Feature.FAILOVER, true)
        FatbeeFeatures.choose(Feature.TRAY_SPEED, true)
        if (intent.getBooleanExtra("idle", false)) MmkvManager.setSelectServer(guids.first()) else LauncherManager.startService(this, guids.first())
    }

    private val model: MainViewModel by viewModels { MainViewModel.Factory(application, MainRepository(application as AngApplication)) }

    /** scene live：界面、连接状态、换线都走正式的那一套，只是不登录、不碰面板，线路是假的 */
    @Composable
    private fun LiveContent() {
        remember {
            intent.getStringExtra("mock")?.let {
                FatbeeAppNotices.debugPanel = it
                FatbeeUpdate.debugSite = it
            }
            intent.getStringExtra("seed")?.let(::seed)
            intent.getStringExtra("tasker")?.let(::tasker)
            FatbeePrefs.autoPickPending = false
            model.onAction(MainAction.Initialize)
            FatbeeSession.subscriptionId?.let { id -> model.setupGroupTab(forceRefresh = true).invokeOnCompletion { runOnUiThread { model.onAction(MainAction.SelectGroup(id)) } } }
            true
        }
        val ui by model.uiState.collectAsState()
        val group by remember(ui.selectedGroupId) { model.serverGroupState(ui.selectedGroupId) }.collectAsState()
        FatbeeMainContent(
            uiState = ui, rows = group.rows, statusText = model.formatStatus(ui.status), info = info("normal"), locked = emptyList(),
            startTab = intent.getIntExtra("tab", 1),
            onAction = { a ->
                when (a) {
                    is MainAction.SelectServer -> if (a.guid != ui.selectedGuid) {
                        model.updateSelectedGuid(a.guid)
                        LauncherManager.restartService(this)
                    }
                    MainAction.ToggleService -> if (ui.isRunning) LauncherManager.stopService(this) else LauncherManager.startService(this)
                    else -> model.onAction(a)
                }
            },
            onRefresh = {}, onOpen = {}, onLogout = {},
        )
    }

    /**
     * --es sub http://10.0.2.2:8790/sub：从电脑本机的假订阅真的更新两次线路，走跟会员一样的更新流程。
     * 第一次之后照旧版的样子只按名字收藏第 2、3 条；第二次假订阅把线路改了名、换了端口和密钥。收藏应当还在。
     */
    private fun subscribeTwice(url: String): List<ServerRowUiModel> {
        val cache = SubscriptionCache("demo-sub", SubscriptionItem(remarks = "demo", url = url, enabled = true, allowInsecureUrl = true))
        MmkvManager.encodeSubscription(cache.guid, cache.subscription)
        FatbeeSession.subscriptionId = cache.guid
        fun lines() = MmkvManager.decodeServerList(cache.guid).mapNotNull { id -> MmkvManager.decodeServerConfig(id)?.let { id to it } }
        AngConfigManager.updateConfigViaSub(cache)
        val before = lines().map { it.second.remarks }
        FatbeeLines.demo(before.drop(1).take(2), before.takeLast(1))
        AngConfigManager.updateConfigViaSub(cache)
        Log.i("FatBeeDemo", "before=$before after=${lines().map { it.second.remarks }} saved=${FatbeeLines.favorites.value.map { it.name }}")
        return lines().map { (id, p) -> ServerRowUiModel(id, p, p.remarks, "", "VLESS", 0L, "") }
    }

    /** 每组第一条跟今天推荐的是同一条，面板也是这么给的 */
    private fun demoGroups(): List<LineGroup> = listOf(
        LineGroup("telecom", listOf(names[0], names[2], names[5])),
        LineGroup("mobile", listOf(names[1], names[0])),
        LineGroup("unicom", listOf(names[3], names[1])),
        LineGroup("general", listOf(names[4], "对不上的线路")),
    )

    private fun demoDaily() = DailyLines(
        PanelText("线路推荐", "線路推薦", "Recommended lines"),
        listOf(
            DailyLine("telecom", PanelText("电信", "電信", "China Telecom"), names[0]),
            DailyLine("mobile", PanelText("移动", "移動", "China Mobile"), names[1]),
            DailyLine("unicom", PanelText(), names[3]),   // 名字留空：用 App 内置的
        ),
    )

    @Composable
    override fun ScreenContent() {
        val scene = intent.getStringExtra("scene") ?: "normal"
        remember {
            // 以前摆过假线路的，会留着假的登录；没带假面板地址就把它去掉，免得拿它去问真面板。真登录的不动
            if (intent.getStringExtra("mock") == null && intent.getStringExtra("seed") == null && FatbeeSession.authData == "Bearer demo") FatbeeSession.clear()
            true
        }
        if (scene == "live") return LiveContent()
        val scope = rememberCoroutineScope()
        // renamed：站长改了线路名（服务器没变），上次收藏的应当还在，跟着变成新名字
        val shown = if (scene == "trial") names.take(2) else if (scene == "renamed") newNames else names
        var rows by remember { mutableStateOf(shown.mapIndexed { i, n -> row(i, n, if (scene == "tested") delays[i] else 0L) }) }
        var ui by remember { mutableStateOf(MainUiState(selectedGuid = if (scene == "autopick") null else "demo-0", isTesting = scene == "testing", isRunning = intent.getBooleanExtra("running", false))) }
        remember {
            BuyActivity.demoNext = true
            TicketActivity.demoNext = true
            // --ez unread true：摆出“客服回复了工单”的红点
            FatbeeTickets.demoUnread(if (intent.getBooleanExtra("unread", false)) setOf(101L) else emptySet())
            intent.getStringExtra("mock")?.let {
                FatbeeAppNotices.debugPanel = it
                FatbeeUpdate.debugSite = it
                // 功能开关和文字也从假面板读一遍，走的是跟真面板一样的读取和解析
                scope.launch(Dispatchers.IO) { FatbeeFeatures.refresh() }
            }
            intent.getStringExtra("sub")?.let { url -> scope.launch(Dispatchers.IO) { rows = subscribeTwice(url) } }
            // 线路推荐：除了 --es scene nogroups 都摆出来。专线是香港 01 和新加坡 01：autopick 应当选香港 01，不选更快的东京 01
            if (scene == "nogroups") FatbeeLineGroups.demo(emptyList(), null, null)
            else FatbeeLineGroups.demo(demoGroups(), demoDaily(), listOf(names[0], names[3]))
            intent.getStringExtra("carrier")?.let(FatbeeLineGroups::pick)
            intent.getStringExtra("seed")?.let(::seed)
            if (scene != "keep") FatbeeFailover.demo(if (scene == "switched") LineSwitch(names[0], names[2], System.currentTimeMillis()) else null)
            // stars：照旧版的样子只存名字，页面打开后自动转成认线路；renamed、keep 用上次留下的
            when (scene) {
                "stars" -> FatbeeLines.demo(listOf(names[2], names[4]), listOf(names[0], names[3], names[1]))
                "renamed", "keep", "sub" -> Unit
                else -> FatbeeLines.demo(emptyList(), emptyList())
            }
            FatbeePrefs.autoPickPending = scene == "autopick"
            FatbeePrefs.syncDone.value = scene == "autopick"
            true
        }
        val locked = if (scene == "trial") listOf(
            LockedServer("🇯🇵 东京 01 · 演示", "vless"), LockedServer("🇸🇬 新加坡 01 · 演示", "vless"),
            LockedServer("🇺🇸 洛杉矶 01 · 演示", "vless"), LockedServer("🇺🇸 圣何塞 02 · 演示", "hysteria2"),
        ) else emptyList()

        FatbeeMainContent(
            uiState = ui, rows = rows, statusText = "未连接（演示）", info = info(scene), locked = locked,
            startTab = intent.getIntExtra("tab", 1),
            onAction = { a ->
                when (a) {
                    is MainAction.SelectServer -> ui = ui.copy(selectedGuid = a.guid)
                    MainAction.TestRealAllServers -> scope.launch {
                        ui = ui.copy(isTesting = true)
                        delay(2500)
                        rows = rows.mapIndexed { i, r -> r.copy(testDelayMillis = delays[i]) }
                        ui = ui.copy(isTesting = false)
                    }
                    MainAction.RefreshGroups -> Unit
                    MainAction.ToggleService -> if (ui.isRunning) ui = ui.copy(isRunning = false)   // 没连的：停在“正在连接…”，用来看取消
                    else -> toast("演示页：这个按钮不起作用")
                }
            },
            onRefresh = {}, onOpen = {}, onLogout = {},
        )
    }
}
