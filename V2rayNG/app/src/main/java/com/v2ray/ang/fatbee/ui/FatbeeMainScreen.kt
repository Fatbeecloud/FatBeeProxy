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
package com.v2ray.ang.fatbee.ui

import androidx.activity.compose.BackHandler
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.webkit.WebView
import com.v2ray.ang.fatbee.BuyActivity
import com.v2ray.ang.fatbee.XboardApi
import com.v2ray.ang.fatbee.XboardException
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Button
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.viewinterop.AndroidView
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.enums.Language
import com.v2ray.ang.fatbee.FatbeeConfig
import com.v2ray.ang.fatbee.FatbeeFailover
import com.v2ray.ang.fatbee.FatbeeFeatures
import com.v2ray.ang.fatbee.FatbeeGifts
import com.v2ray.ang.fatbee.GiftText
import com.v2ray.ang.fatbee.GiftsActivity
import com.v2ray.ang.fatbee.giftText
import com.v2ray.ang.fatbee.giftsTitle
import com.v2ray.ang.fatbee.FatbeeLang
import com.v2ray.ang.fatbee.FatbeeLineGroups
import com.v2ray.ang.fatbee.FatbeeLines
import com.v2ray.ang.fatbee.Feature
import com.v2ray.ang.fatbee.featureDesc
import com.v2ray.ang.fatbee.featureTitle
import com.v2ray.ang.fatbee.featureWords
import com.v2ray.ang.fatbee.DailyLine
import com.v2ray.ang.fatbee.PanelText
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.fatbee.FatbeeMode
import com.v2ray.ang.fatbee.FatbeeNews
import com.v2ray.ang.fatbee.FatbeeText
import com.v2ray.ang.fatbee.Notice
import com.v2ray.ang.fatbee.AppVersion
import com.v2ray.ang.handler.AppLocaleManager
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.extension.toast
import com.v2ray.ang.fatbee.AccountName
import com.v2ray.ang.fatbee.FatbeePrefs
import com.v2ray.ang.fatbee.LockedServer
import com.v2ray.ang.fatbee.FatbeeSession
import com.v2ray.ang.fatbee.FatbeeWeb
import com.v2ray.ang.fatbee.SubscribeInfo
import com.v2ray.ang.ui.main.MainAction
import com.v2ray.ang.ui.main.MainUiState
import com.v2ray.ang.ui.main.MainViewModel
import com.v2ray.ang.ui.main.ServerRowUiModel
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

// 胖蜜蜂配色（深浅模式通用的固定色；其余颜色跟 MaterialTheme 走）
private val Honey = Color(0xFFF5B800)
private val HoneyPale = Color(0xFFFFF4CC)
private val Ink = Color(0xFF14130F)
private val Good = Color(0xFF16A34A)
private val Warn = Color(0xFFD97706)
private val Bad = Color(0xFFDC2626)

/** 点了连接之后这么短时间内又点一下，当作手快连点，不当取消 */
private const val DOUBLE_TAP_MS = 600L

private enum class FbTab { Home, Nodes, Me }

/**
 * FatBeeCloud 新界面（首页 / 节点 / 我的）。连接、测速、选节点都用原版 MainViewModel，
 * 这里只负责“长什么样”。界面草图：docs/design/界面草图-v1.png
 */
@Composable
internal fun FatbeeMainScreen(
    viewModel: MainViewModel,
    onAction: (MainAction) -> Unit,
    onRefresh: () -> Unit,
    onOpen: (FbScreen) -> Unit,
    onLogout: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsState()
    val groupFlow = remember(uiState.selectedGroupId) { viewModel.serverGroupState(uiState.selectedGroupId) }
    val groupState by groupFlow.collectAsState()
    val info by FatbeeSession.info.collectAsState()
    val locked by FatbeePrefs.lockedServers.collectAsState()
    // 客服有没有回复工单：打开时、回到前台时查一次，开着的时候每 2 分钟查一次（不靠邮件）
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.v2ray.ang.fatbee.FatbeeTickets.check() }
                delay(120_000)
            }
        }
    }
    FatbeeMainContent(
        uiState = uiState, rows = groupState.rows, statusText = viewModel.formatStatus(uiState.status),
        info = info, locked = locked, onAction = onAction, onRefresh = onRefresh, onOpen = onOpen, onLogout = onLogout,
    )
}

/** 界面本体：数据都从参数进来（调试版的演示页也用它，喂的是假数据）。startTab：0 首页、1 线路、2 我的 */
@Composable
internal fun FatbeeMainContent(
    uiState: MainUiState,
    rows: List<ServerRowUiModel>,
    statusText: String,
    info: SubscribeInfo?,
    locked: List<LockedServer>,
    onAction: (MainAction) -> Unit,
    onRefresh: () -> Unit,
    onOpen: (FbScreen) -> Unit,
    onLogout: () -> Unit,
    startTab: Int = 0,
) {
    var tab by rememberSaveable { mutableStateOf(FbTab.entries.getOrElse(startTab) { FbTab.Home }) }
    val notices by FatbeeNews.notices.collectAsState()
    val seenId by FatbeeNews.seenId.collectAsState()
    val update by FatbeeNews.update.collectAsState()
    val unreadTickets by com.v2ray.ang.fatbee.FatbeeTickets.unread.collectAsState()
    val noticesUnseen by com.v2ray.ang.fatbee.FatbeeAppNotices.unseen.collectAsState()
    // 我的背包/返佣（流量重置卡、推荐码）：入口显示不显示、几张没看过
    val giftState by FatbeeGifts.state.collectAsState()
    val giftUnseen by FatbeeGifts.unseen.collectAsState()
    val featureConfig by FatbeeFeatures.config.collectAsState()
    val giftsShown = FatbeeGifts.entryShown(featureConfig, giftState)
    val giftsNew = if (FatbeeGifts.cardsShown(featureConfig, giftState)) giftUnseen else 0
    val updater by com.v2ray.ang.fatbee.FatbeeUpdater.state.collectAsState()
    var noticeDialog by remember { mutableStateOf<Notice?>(null) }
    var noticeList by remember { mutableStateOf(false) }
    var updateDialog by remember { mutableStateOf<AppVersion?>(null) }

    // 带“弹窗”标签、还没弹过的公告：打开 App 弹一次
    LaunchedEffect(notices) {
        FatbeeNews.nextPopup()?.let { n ->
            FatbeeNews.markPopped(n.id)
            noticeDialog = n
        }
    }
    // 有新版本：自动提示，同一个版本一天最多弹一次（点了“稍后”今天就不再弹；“我的”页一直看得到）
    LaunchedEffect(update) {
        update?.let { v ->
            if (FatbeeNews.shouldPromptUpdate(v)) {
                FatbeeNews.markUpdatePrompted(v)
                updateDialog = v
            }
        }
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 打开 App、回到 App 时去官网读一次版本文件（几小时内只读一次）。读不到就算了，不提示也不影响连接。
    // “今日促销/公告”也在这时拉一次（1 分钟内只拉一次）
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        scope.launch(Dispatchers.IO) { runCatching { com.v2ray.ang.fatbee.FatbeeUpdate.autoCheck() } }
        scope.launch(Dispatchers.IO) { runCatching { com.v2ray.ang.fatbee.FatbeeAppNotices.autoRefresh() } }
        scope.launch(Dispatchers.IO) { runCatching { FatbeeGifts.autoRefresh() } }
        scope.launch(Dispatchers.IO) { runCatching { FatbeeLineGroups.autoRefresh() } }
        // 后台定时更新过线路的，把手机里存的重新读出来（只读本机，不联网）
        onAction(MainAction.RefreshGroups)
        // App 不在的时候自动换过线路：回来时首页要说一声
        FatbeeFailover.reload()
        // 后台的功能开关和文字也一样；后台关掉了“分应用”而会员正在用，就重连一次让它停下来
        scope.launch(Dispatchers.IO) {
            if (runCatching { FatbeeFeatures.autoRefresh() }.getOrDefault(false)) LauncherManager.restartService(context)
        }
    }
    // 上次一键升级下载的安装包：已经装上新版了就删掉（约 70 MB）
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { runCatching { com.v2ray.ang.fatbee.FatbeeUpdater.cleanUp(context) } }
    }

    // 套餐到期或流量用完：进哪一页都弹窗，点“好的”打开 App 里的购买页（购买页是另一个页面，那里不会弹）
    val planExpired = info?.expiredAt?.let { it <= System.currentTimeMillis() / 1000 } == true
    val dataUsedUp = info?.let { it.total > 0 && it.remaining <= 0 } == true
    val expired = planExpired || dataUsedUp
    var noService by remember { mutableStateOf(false) }
    var wentToShop by remember { mutableStateOf(false) }
    LaunchedEffect(tab, expired) {
        noService = false
        if (expired) {
            delay(700)
            noService = true
        }
    }
    // 从购买页回来：马上跟面板同步一次（付了款就恢复）；还没续费的话，这次回来不重复弹，换页再弹
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        // 购买页有好几个入口（首页按钮、到期提醒、“我的”…），都算
        val visited = BuyActivity.takeVisited()
        // 用掉过流量重置卡：流量回来了，线路也要重新下载
        val usedGift = FatbeeGifts.takeUsed()
        if (wentToShop || visited || usedGift) {
            wentToShop = false
            onRefresh()
        }
    }

    // 没在连的时候，“当前线路”就是点“连接”会连上的那条：会员选过运营商的，是那一组最新的第一条（站长改了优先级会跟着变）
    val savedGroups by FatbeeLineGroups.saved.collectAsState()
    val following by FatbeeLineGroups.following.collectAsState()
    val pickedGroup by FatbeeLineGroups.picked.collectAsState()
    val defaultLine = remember(rows, savedGroups, following, pickedGroup, uiState.isRunning, uiState.selectedGuid) {
        if (uiState.isRunning || !following) null else FatbeeLineGroups.defaultLine(savedGroups, rows.map { it.guid to it.profile.remarks })
    }
    val currentGuid = defaultLine ?: uiState.selectedGuid

    // “正在连接…”：点了连接、服务还没起来的这段时间。首页和线路页都有连接按钮，共用这一个
    var pending by remember { mutableStateOf(false) }
    LaunchedEffect(uiState.isRunning) {
        pending = false
        if (uiState.isRunning && FatbeePrefs.connectedAt == 0L) FatbeePrefs.connectedAt = System.currentTimeMillis()
        if (!uiState.isRunning) FatbeePrefs.connectedAt = 0L
    }
    LaunchedEffect(pending) {
        if (pending) {
            delay(20_000)
            pending = false
        }
    }
    // 已连接时点一下断开；正在连接时再点一下取消（手快连点了两下的不算）
    var pendingSince by remember { mutableLongStateOf(0L) }
    val onToggle = {
        val now = SystemClock.elapsedRealtime()
        if (uiState.isRunning || !pending) {
            if (!uiState.isRunning) {
                pending = true
                pendingSince = now
            }
            onAction(MainAction.ToggleService)
        } else if (now - pendingSince >= DOUBLE_TAP_MS) {
            pending = false
            LauncherManager.cancelStart(context)
        }
    }

    // 第一次登录：自动测一遍，有专线就选延迟最低的专线，没有才在全部里选（只做一次；老会员升级上来不动他选好的线路）
    val syncDone by FatbeePrefs.syncDone.collectAsState()
    val testingNow by rememberUpdatedState(uiState.isTesting)
    val rowsNow by rememberUpdatedState(rows)
    val runningNow by rememberUpdatedState(uiState.isRunning)
    val defaultNow by rememberUpdatedState(defaultLine)
    LaunchedEffect(syncDone, rows.isNotEmpty()) {
        if (!syncDone || rows.isEmpty() || !FatbeePrefs.autoPickPending || uiState.isRunning || expired) return@LaunchedEffect
        onAction(MainAction.TestRealAllServers)
        withTimeoutOrNull(5_000) { snapshotFlow { testingNow }.first { it } } ?: return@LaunchedEffect
        withTimeoutOrNull(90_000) { snapshotFlow { testingNow }.first { !it } }
        delay(300)
        // 会员在这部手机上选过运营商：用那一组的默认线路，不替他挑。测速这段时间里他自己选了线路或运营商，也听他的
        if (defaultNow != null) FatbeePrefs.autoPickPending = false
        if (!FatbeePrefs.autoPickPending) return@LaunchedEffect
        // 一条都没测通（多半是网络问题）：先不算数，下次打开 App 再试
        val premium = FatbeeLineGroups.premiumAmong(rowsNow) { it.profile.remarks }.map { it.guid }.toSet()
        val best = pickAuto(rowsNow.map { it.guid to it.testDelayMillis }, premium) ?: return@LaunchedEffect
        FatbeePrefs.autoPickPending = false
        // 测速这段时间里会员自己点了连接：不替他换线路（换线路会让连接断一下）
        if (!runningNow) {
            onAction(MainAction.SelectServer(best))
            rowsNow.firstOrNull { it.guid == best }?.let { context.toast(context.getString(R.string.fatbee_auto_picked, it.remarks)) }
        }
    }

    BackHandler(enabled = tab != FbTab.Home) { tab = FbTab.Home }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                listOf(
                    Triple(FbTab.Home, R.drawable.ic_fb_home, R.string.fatbee_tab_home),
                    Triple(FbTab.Nodes, R.drawable.ic_fb_nodes, R.string.fatbee_tab_nodes),
                    Triple(FbTab.Me, R.drawable.ic_fb_me, R.string.fatbee_tab_me),
                ).forEach { (t, icon, label) ->
                    // “节点”和“我的”中间多一个“购买/续费”（站长 12-11 定）：点了直接打开购买页，不换当前页
                    if (t == FbTab.Me) {
                        NavigationBarItem(
                            selected = false,
                            onClick = {
                                wentToShop = true
                                BuyActivity.open(context)
                            },
                            icon = { Icon(painterResource(R.drawable.ic_fb_shop), contentDescription = null) },
                            label = { Text(stringResource(R.string.fatbee_tab_buy)) },
                        )
                    }
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { tab = t },
                        icon = {
                            // 客服回复了工单、有没看过的流量重置卡：“我的”上面出红色数字
                            if (t == FbTab.Me && unreadTickets.size + giftsNew > 0) {
                                androidx.compose.material3.BadgedBox(badge = {
                                    androidx.compose.material3.Badge(containerColor = Bad, contentColor = Color.White) { Text((unreadTickets.size + giftsNew).toString()) }
                                }) { Icon(painterResource(icon), contentDescription = null) }
                            } else if (t == FbTab.Me && noticesUnseen) {
                                // “今日促销/公告”有没看过的：“我的”上一个小红点
                                androidx.compose.material3.BadgedBox(badge = {
                                    androidx.compose.material3.Badge(containerColor = Bad)
                                }) { Icon(painterResource(icon), contentDescription = null) }
                            } else {
                                Icon(painterResource(icon), contentDescription = null)
                            }
                        },
                        label = { Text(stringResource(label)) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Ink,
                            selectedTextColor = MaterialTheme.colorScheme.onSurface,
                            indicatorColor = Honey,
                        ),
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (tab) {
                FbTab.Home -> HomeTab(
                    isRunning = uiState.isRunning,
                    pending = pending,
                    statusText = statusText,
                    current = rows.firstOrNull { it.guid == currentGuid },
                    info = info,
                    onToggle = onToggle,
                    onTestCurrent = { onAction(MainAction.TestCurrentServer) },
                    onOpenNodes = { tab = FbTab.Nodes },
                    onSelect = { guid -> onAction(MainAction.SelectServer(guid)) },
                    latestNotice = notices.firstOrNull(),
                    hasUnread = (notices.maxOfOrNull { it.id } ?: 0L) > seenId,
                    onOpenNotices = {
                        FatbeeNews.markAllSeen()
                        noticeList = true
                    },
                    onOpenNotice = { noticeDialog = it },
                )

                FbTab.Nodes -> NodesTab(
                    locked = locked,
                    info = info,
                    rows = rows,
                    selectedGuid = currentGuid,
                    isRunning = uiState.isRunning,
                    pending = pending,
                    isTesting = uiState.isTesting,
                    onSelect = { guid ->
                        FatbeeFailover.dismiss(context)   // 会员自己选了线路，“已自动换线”的提示就不用留了
                        if (guid != currentGuid) FatbeeLineGroups.unfollow()   // 自己点了别的线路：以后一直用它
                        FatbeePrefs.autoPickPending = false
                        onAction(MainAction.SelectServer(guid))
                    },
                    onPickGroup = { code, first ->
                        val same = first == uiState.selectedGuid
                        // 已经在用这一家推荐的这条：再点一下什么都不用做
                        if (!(uiState.isRunning && same && following && pickedGroup == code)) {
                            FatbeeFailover.dismiss(context)
                            FatbeeLineGroups.pick(code)
                            FatbeePrefs.autoPickPending = false
                            // 推荐的正好就是正在用的：不算换线路，也重连一次，好让它查一遍通不通，不通就用下一条
                            if (uiState.isRunning && same) LauncherManager.restartService(context)
                            else onAction(MainAction.SelectServer(first))   // 正在连着：跟点一条线路一样，重连到这条
                        }
                    },
                    onConnect = onToggle,
                    onTest = { onAction(MainAction.TestRealAllServers) },
                    onRefresh = onRefresh,
                )

                FbTab.Me -> MeTab(
                    info = info, isRunning = uiState.isRunning, update = update, unreadTickets = unreadTickets.isNotEmpty(),
                    noticesUnseen = noticesUnseen, giftsShown = giftsShown, giftsNew = giftsNew,
                    onUpdate = { updateDialog = it }, onOpen = onOpen, onLogout = onLogout,
                )
            }
        }
    }

    if (noService && expired) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(if (planExpired) R.string.fatbee_no_service_title else R.string.fatbee_no_data_title), fontWeight = FontWeight.Bold) },
            text = { Text(stringResource(R.string.fatbee_no_service_text)) },
            confirmButton = {
                Button(
                    onClick = {
                        noService = false
                        wentToShop = true
                        BuyActivity.open(context)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Honey, contentColor = Ink),
                ) { Text(stringResource(R.string.fatbee_no_service_ok), fontWeight = FontWeight.Bold) }
            },
            // 手里有现在就能用的流量重置卡：这个弹窗每换一页都会弹，得留一条路过去用
            dismissButton = if (FatbeeGifts.cardsShown(featureConfig, giftState) && (giftState as? FatbeeGifts.State.On)?.card?.usable == true) {
                {
                    TextButton(onClick = {
                        noService = false
                        GiftsActivity.open(context)
                    }) { Text(giftsTitle(context, featureConfig)) }
                }
            } else null,
        )
    }
    noticeDialog?.let { n -> NoticeDialog(n, onDismiss = { noticeDialog = null }) }
    if (noticeList) {
        NoticeListDialog(
            notices = notices,
            onOpen = { noticeList = false; noticeDialog = it },
            onDismiss = { noticeList = false },
        )
    }
    // 升级弹窗：会员点了（或者自动弹出）就显示；下载中、下好了、失败了也一直显示，直到会员关掉
    val upgrading = when (val st = updater) {
        is com.v2ray.ang.fatbee.FatbeeUpdater.State.Downloading -> st.version
        is com.v2ray.ang.fatbee.FatbeeUpdater.State.Verifying -> st.version
        is com.v2ray.ang.fatbee.FatbeeUpdater.State.Ready -> st.version
        is com.v2ray.ang.fatbee.FatbeeUpdater.State.Failed -> st.version
        com.v2ray.ang.fatbee.FatbeeUpdater.State.Idle -> null
    }
    (upgrading ?: updateDialog)?.let { v ->
        UpdateDialog(v, updater, onDismiss = {
            com.v2ray.ang.fatbee.FatbeeUpdater.dismiss()
            updateDialog = null
        })
    }
}

// ============================== 首页 ==============================

@Composable
private fun HomeTab(
    isRunning: Boolean,
    pending: Boolean,
    statusText: String,
    current: ServerRowUiModel?,
    info: SubscribeInfo?,
    onToggle: () -> Unit,
    onTestCurrent: () -> Unit,
    onOpenNodes: () -> Unit,
    onSelect: (String) -> Unit,
    latestNotice: Notice?,
    hasUnread: Boolean,
    onOpenNotices: () -> Unit,
    onOpenNotice: (Notice) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showInvite by remember { mutableStateOf(false) }
    if (showInvite) InviteDialog(onDismiss = { showInvite = false })

    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(isRunning) {
        while (isRunning) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 16.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(painterResource(R.drawable.ic_fatbee_logo), contentDescription = null, modifier = Modifier.size(36.dp))
            Spacer(Modifier.width(10.dp))
            Text(stringResource(R.string.app_name), fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
            Box {
                IconButton(onClick = onOpenNotices) {
                    Icon(painterResource(R.drawable.ic_fb_bell), contentDescription = stringResource(R.string.fatbee_notices))
                }
                if (hasUnread) {
                    Box(Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 10.dp).size(9.dp).clip(CircleShape).background(Bad))
                }
            }
        }

        // 大连接按钮
        Column(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            ConnectButton(
                isRunning = isRunning,
                pending = pending && !isRunning,
                onClick = onToggle,
            )
            Spacer(Modifier.height(14.dp))
            val connectedAt = FatbeePrefs.connectedAt
            val sub = when {
                isRunning && connectedAt > 0 -> stringResource(R.string.fatbee_connected_for, formatDuration(now - connectedAt))
                isRunning -> stringResource(R.string.fatbee_connected)
                pending -> stringResource(R.string.fatbee_tap_to_cancel)
                else -> stringResource(R.string.fatbee_disconnected)
            }
            Text(sub, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
        }

        val switched by FatbeeFailover.last.collectAsState()
        switched?.let { change ->
            LineSwitchedCard(
                from = change.from, to = change.to,
                onBack = {
                    val guid = FatbeeFailover.takeBack(context)
                    if (guid != null) onSelect(guid) else context.toast(R.string.fatbee_failover_back_gone, long = true)
                },
                onOk = { FatbeeFailover.dismiss(context) },
            )
        }

        AccountWarning(info) { BuyActivity.open(context) }

        // 线路选择：点一下去“节点”页自己挑（站长 2026-12-09）
        Card(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).clickable(onClick = onOpenNodes)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.fatbee_pick_line), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                Text(stringResource(R.string.fatbee_pick_line_go), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFF8A6500))
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        current?.remarks ?: stringResource(R.string.fatbee_no_nodes_short),
                        fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        current?.let { protocolLabel(it) }.orEmpty(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp,
                    )
                }
                if (current != null) {
                    DelayText(
                        delay = current.testDelayMillis,
                        modifier = Modifier.clickable(enabled = isRunning, onClick = onTestCurrent).padding(8.dp),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.fatbee_pick_line_note), fontSize = 12.5.sp, lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (isRunning && statusText.isNotBlank()) {
            Text(
                statusText,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp).clickable(onClick = onTestCurrent),
            )
        }

        // 剩余流量 + 到期时间
        Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Card(Modifier.weight(1f)) {
                Label(stringResource(R.string.fatbee_remaining))
                Text(info?.let { gb(it.remaining) } ?: "—", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                val used = info?.let { if (it.total > 0) ((it.upload + it.download).toFloat() / it.total).coerceIn(0f, 1f) else 0f } ?: 0f
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { 1f - used },
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(5.dp)),
                    color = Honey,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    drawStopIndicator = {},
                )
                Spacer(Modifier.height(6.dp))
                if (info != null) {
                    Label(
                        if (info.resetDay != null) stringResource(R.string.fatbee_total_reset, gb(info.total), info.resetDay)
                        else stringResource(R.string.fatbee_total, gb(info.total))
                    )
                    if (info.packRemaining > 0) Label(stringResource(R.string.fatbee_pack_included, gb(info.packRemaining)))
                }
            }
            Card(Modifier.weight(1f)) {
                Label(stringResource(R.string.fatbee_expiry))
                val exp = info?.expiredAt
                if (info != null && exp == null) {
                    Text(stringResource(R.string.fatbee_long_term), fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                } else if (exp != null) {
                    val date = Instant.ofEpochSecond(exp).atZone(ZoneId.systemDefault()).toLocalDate()
                    val days = ChronoUnit.DAYS.between(LocalDate.now(), date)
                    Text(date.format(DateTimeFormatter.ofPattern("MM-dd")), fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                    Spacer(Modifier.height(8.dp))
                    Label(
                        if (days < 0) stringResource(R.string.fatbee_expired)
                        else stringResource(R.string.fatbee_days_left, date.year.toString(), days.toInt())
                    )
                } else {
                    Text("—", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                }
                info?.planName?.let {
                    Spacer(Modifier.height(4.dp))
                    Label(it)
                }
            }
        }

        // 快捷按钮
        Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            QuickButton(stringResource(R.string.fatbee_buy), "🛒", highlight = true, modifier = Modifier.weight(1f)) {
                BuyActivity.open(context)
            }
            QuickButton(stringResource(R.string.fatbee_invite), "🎟️", modifier = Modifier.weight(1f)) {
                showInvite = true
            }
        }

        // 最新公告（没有公告就不显示）
        latestNotice?.let { n ->
            Card(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).clickable { onOpenNotice(n) }) {
                Text("📢 " + stringResource(R.string.fatbee_notices), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Spacer(Modifier.height(4.dp))
                if (n.title.isNotBlank()) Text(n.title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(
                    FatbeeText.plain(n.content), fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** 生成邀请码：跟网站“我的邀请”用同一个接口，每人每天 1 个、同时 1 个未使用的限制由面板统一检查 */
@Composable
private fun InviteDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(true) }
    var code by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val networkError = stringResource(R.string.fatbee_error_network)

    fun run(generate: Boolean) {
        val auth = FatbeeSession.authData ?: return
        loading = true
        error = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    if (generate) XboardApi.generateInviteCode(auth)
                    XboardApi.fetchInviteCodes(auth).firstOrNull()
                }
            }
            result.onSuccess { code = it }.onFailure { e ->
                error = (e as? XboardException)?.message ?: networkError
            }
            loading = false
        }
    }
    LaunchedEffect(Unit) { run(generate = false) }

    fun copy(text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(context.getString(R.string.app_name), text))
        context.toast(R.string.fatbee_copied)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.fatbee_invite_title), fontWeight = FontWeight.Bold) },
        text = {
            Column {
                val c = code
                when {
                    loading -> Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Honey)
                    }
                    c != null -> {
                        Text(
                            c, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 2.sp,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(HoneyPale)
                                .padding(vertical = 12.dp),
                            textAlign = TextAlign.Center, color = Ink,
                        )
                        Spacer(Modifier.height(8.dp))
                        Label(stringResource(R.string.fatbee_invite_link_label))
                        Text(XboardApi.inviteLink(c), fontSize = 12.sp)
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SmallAction(stringResource(R.string.fatbee_invite_copy_code), Modifier.weight(1f)) { copy(c) }
                            SmallAction(stringResource(R.string.fatbee_invite_copy_link), Modifier.weight(1f)) { copy(XboardApi.inviteLink(c)) }
                        }
                        Spacer(Modifier.height(6.dp))
                        SmallAction(stringResource(R.string.fatbee_invite_share), Modifier.fillMaxWidth(), highlight = true) {
                            val text = context.getString(R.string.fatbee_invite_share_text, c, XboardApi.inviteLink(c))
                            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                            context.startActivity(Intent.createChooser(send, null))
                        }
                    }
                    else -> {
                        Text(stringResource(R.string.fatbee_invite_none), fontSize = 14.sp)
                        Spacer(Modifier.height(10.dp))
                        SmallAction(stringResource(R.string.fatbee_invite_generate), Modifier.fillMaxWidth(), highlight = true) { run(generate = true) }
                    }
                }
                error?.let {
                    Spacer(Modifier.height(10.dp))
                    Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                }
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.fatbee_invite_rules), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.fatbee_close), color = MaterialTheme.colorScheme.onSurface) }
        },
    )
}

@Composable
private fun SmallAction(text: String, modifier: Modifier = Modifier, highlight: Boolean = false, onClick: () -> Unit) {
    Surface(
        modifier = modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = if (highlight) Honey else MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Text(
            text, fontSize = 13.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
            color = if (highlight) Ink else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
        )
    }
}

/** 原来的线路断了，已经自动换到别的线路：说清楚换到哪条，给“换回去” */
@Composable
private fun LineSwitchedCard(from: String, to: String, onBack: () -> Unit, onOk: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        shape = RoundedCornerShape(16.dp), color = HoneyPale,
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
            // 跟通知用的是同一份字，后台能改（failover.notice_title、failover.notice）
            val features by FatbeeFeatures.config.collectAsState()
            val names = mapOf("from" to from, "to" to to)
            Text(featureWords(features, Feature.FAILOVER, "notice_title", stringResource(R.string.fatbee_failover_title, to), names - "from"), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color(0xFF3D2E00))
            Text(featureWords(features, Feature.FAILOVER, "notice", stringResource(R.string.fatbee_failover_text, from, to), names), fontSize = 12.5.sp, lineHeight = 18.sp, color = Color(0xFF3D2E00))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onBack) { Text(stringResource(R.string.fatbee_failover_back), color = Ink, fontWeight = FontWeight.Bold) }
                TextButton(onClick = onOk) { Text(stringResource(R.string.fatbee_failover_ok), color = Ink, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

/** 套餐到期 / 流量用完 / 快到期 / 流量快用完：首页显示一条醒目提示，带“去续费” */
@Composable
private fun AccountWarning(info: SubscribeInfo?, onRenew: () -> Unit) {
    info ?: return
    val nowSec = System.currentTimeMillis() / 1000
    val exp = info.expiredAt
    val daysLeft = exp?.let { ((it - nowSec) / 86400).toInt() }
    val expired = exp != null && exp <= nowSec
    val noData = info.total > 0 && info.remaining <= 0
    val (text, strong) = when {
        expired -> stringResource(R.string.fatbee_warn_expired) to true
        // 不会重置的（流量包会员）：别叫人“等下次重置”
        noData -> stringResource(if (info.resetDay == null) R.string.fatbee_warn_no_traffic_pack else R.string.fatbee_warn_no_traffic) to true
        daysLeft != null && daysLeft <= 3 -> stringResource(R.string.fatbee_warn_expiring, daysLeft.coerceAtLeast(0)) to false
        info.total > 0 && info.remaining < info.total / 10 -> stringResource(R.string.fatbee_warn_low_traffic, gb(info.remaining)) to false
        else -> return
    }
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        shape = RoundedCornerShape(16.dp),
        color = if (strong) Color(0xFFFDECEC) else HoneyPale,
    ) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f),
                color = if (strong) Color(0xFF9B1C1C) else Color(0xFF3D2E00),
            )
            TextButton(onClick = onRenew) {
                Text(stringResource(R.string.fatbee_renew_now), color = Ink, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun NoticeDialog(n: Notice, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(n.title.ifBlank { stringResource(R.string.fatbee_notices) }, fontWeight = FontWeight.Bold, fontSize = 18.sp, lineHeight = 24.sp) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (n.createdAt > 0) {
                    Text(
                        Instant.ofEpochSecond(n.createdAt).atZone(ZoneId.systemDefault()).toLocalDate().toString(),
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                Text(FatbeeText.plain(n.content), fontSize = 14.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.fatbee_close), color = MaterialTheme.colorScheme.onSurface) }
        },
    )
}

@Composable
private fun NoticeListDialog(notices: List<Notice>, onOpen: (Notice) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.fatbee_notices), fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (notices.isEmpty()) {
                    Text(stringResource(R.string.fatbee_no_notices), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                notices.forEachIndexed { i, n ->
                    if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Column(Modifier.fillMaxWidth().clickable { onOpen(n) }.padding(vertical = 10.dp)) {
                        Text(n.title.ifBlank { FatbeeText.plain(n.content).take(30) }, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        if (n.createdAt > 0) {
                            Text(
                                Instant.ofEpochSecond(n.createdAt).atZone(ZoneId.systemDefault()).toLocalDate().toString(),
                                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.fatbee_close), color = MaterialTheme.colorScheme.onSurface) }
        },
    )
}

@Composable
private fun UpdateDialog(v: AppVersion, state: com.v2ray.ang.fatbee.FatbeeUpdater.State, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val updater = com.v2ray.ang.fatbee.FatbeeUpdater
    // 下好了：自动调起一次系统安装界面；失败了：自动用浏览器打开一次官网下载页
    LaunchedEffect(state) {
        when (state) {
            is com.v2ray.ang.fatbee.FatbeeUpdater.State.Ready -> if (!state.launched) {
                updater.markLaunched()
                if (!updater.install(context, state.file)) updater.installFailed()
            }
            is com.v2ray.ang.fatbee.FatbeeUpdater.State.Failed -> if (!state.browserOpened) {
                updater.markBrowserOpened()
                com.v2ray.ang.fatbee.FatbeeUpdate.openDownload(context, state.version)
            }
            else -> Unit
        }
    }
    val plain = MaterialTheme.colorScheme.onSurface
    when (state) {
        com.v2ray.ang.fatbee.FatbeeUpdater.State.Idle -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.fatbee_update_found, v.version), fontWeight = FontWeight.Bold) },
            text = {
                // 更新说明是官网版本文件里写的（跟着 App 的语言挑中文或英文）；面板来的版本没有说明
                val notes = com.v2ray.ang.fatbee.FatbeeUpdate.notesFor(v)
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    if (notes != null) {
                        Text(notes, fontSize = 14.sp, lineHeight = 21.sp)
                        Spacer(Modifier.height(10.dp))
                    }
                    // 怎么点：一两句话。已经允许过“安装未知应用”的就不说第二句
                    val how = stringResource(R.string.fatbee_update_how) +
                        if (com.v2ray.ang.fatbee.FatbeeUpdater.canInstall(context)) "" else stringResource(R.string.fatbee_update_how_unknown)
                    Text(how, fontSize = 13.sp, lineHeight = 19.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(R.string.fatbee_update_current, BuildConfig.VERSION_NAME),
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { updater.start(context, v) },
                    colors = ButtonDefaults.buttonColors(containerColor = Honey, contentColor = Ink),
                ) { Text(stringResource(R.string.fatbee_update_now), fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.fatbee_update_later), color = plain) }
            },
        )

        is com.v2ray.ang.fatbee.FatbeeUpdater.State.Downloading -> AlertDialog(
            onDismissRequest = {},   // 下载中点外面不关，要点“取消”
            title = { Text(stringResource(R.string.fatbee_update_downloading, state.version.version), fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    val total = state.total
                    if (total != null && total > 0) {
                        LinearProgressIndicator(
                            progress = { (state.done.toFloat() / total).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(), color = Honey,
                        )
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth(), color = Honey)
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        if (total != null && total > 0) "${mb(state.done)} / ${mb(total)}" else mb(state.done),
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { updater.cancel() }) { Text(stringResource(R.string.fatbee_update_cancel), color = plain) }
            },
        )

        is com.v2ray.ang.fatbee.FatbeeUpdater.State.Verifying -> AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.fatbee_update_verifying), fontWeight = FontWeight.Bold) },
            text = { LinearProgressIndicator(Modifier.fillMaxWidth(), color = Honey) },
            confirmButton = {},
        )

        is com.v2ray.ang.fatbee.FatbeeUpdater.State.Ready -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.fatbee_update_ready_title, state.version.version), fontWeight = FontWeight.Bold) },
            text = { Text(stringResource(R.string.fatbee_update_ready_text), fontSize = 14.sp, lineHeight = 21.sp) },
            confirmButton = {
                Button(
                    onClick = { if (!updater.install(context, state.file)) updater.installFailed() },
                    colors = ButtonDefaults.buttonColors(containerColor = Honey, contentColor = Ink),
                ) { Text(stringResource(R.string.fatbee_update_install), fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.fatbee_close), color = plain) }
            },
        )

        is com.v2ray.ang.fatbee.FatbeeUpdater.State.Failed -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.fatbee_update_failed_title), fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    stringResource(updateFailureText(state.failure)) + "\n" + stringResource(R.string.fatbee_update_failed_site),
                    fontSize = 14.sp, lineHeight = 21.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = { com.v2ray.ang.fatbee.FatbeeUpdate.openDownload(context, state.version) }) {
                    Text(stringResource(R.string.fatbee_update_open_site), color = Ink, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.fatbee_close), color = plain) }
            },
        )
    }
}

private fun updateFailureText(f: com.v2ray.ang.fatbee.FatbeeUpdater.Failure): Int = when (f) {
    com.v2ray.ang.fatbee.FatbeeUpdater.Failure.BAD_ADDRESS -> R.string.fatbee_update_fail_address
    com.v2ray.ang.fatbee.FatbeeUpdater.Failure.DOWNLOAD -> R.string.fatbee_update_fail_download
    com.v2ray.ang.fatbee.FatbeeUpdater.Failure.CHECKSUM -> R.string.fatbee_update_fail_checksum
    com.v2ray.ang.fatbee.FatbeeUpdater.Failure.BAD_APK -> R.string.fatbee_update_fail_apk
    com.v2ray.ang.fatbee.FatbeeUpdater.Failure.NOT_NEWER -> R.string.fatbee_update_fail_not_newer
    com.v2ray.ang.fatbee.FatbeeUpdater.Failure.SIGNATURE -> R.string.fatbee_update_fail_signature
    com.v2ray.ang.fatbee.FatbeeUpdater.Failure.INSTALL -> R.string.fatbee_update_fail_install
}

private fun mb(bytes: Long): String = String.format(Locale.ROOT, "%.1f MB", bytes / 1048576.0)

@Composable
private fun ConnectButton(isRunning: Boolean, pending: Boolean, onClick: () -> Unit) {
    val dark = MaterialTheme.colorScheme.background.luminanceLow()
    val ring = if (isRunning) HoneyPale.copy(alpha = if (dark) 0.25f else 1f) else MaterialTheme.colorScheme.surfaceVariant
    val fill = if (isRunning) Honey else MaterialTheme.colorScheme.surfaceContainerLow
    val content = if (isRunning) Ink else MaterialTheme.colorScheme.onSurface
    Box(
        modifier = Modifier
            .size(184.dp)
            .shadow(if (isRunning) 18.dp else 6.dp, CircleShape, ambientColor = Honey, spotColor = if (isRunning) Honey else Color.Black)
            .clip(CircleShape)
            .background(ring)
            .padding(10.dp)
            .clip(CircleShape)
            .background(fill)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (pending) {
                CircularProgressIndicator(color = Honey, strokeWidth = 3.dp, modifier = Modifier.size(34.dp))
            } else {
                PowerIcon(color = content, modifier = Modifier.size(34.dp))
            }
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(
                    when {
                        isRunning -> R.string.fatbee_connected
                        pending -> R.string.fatbee_connecting
                        else -> R.string.fatbee_tap_to_connect
                    }
                ),
                color = content, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold,
            )
        }
    }
}

/** 电源图标（画出来的，不依赖字体） */
@Composable
private fun PowerIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val stroke = size.minDimension * 0.11f
        val inset = stroke / 2 + size.minDimension * 0.06f
        drawArc(
            color = color,
            startAngle = -60f,
            sweepAngle = 300f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = androidx.compose.ui.geometry.Size(size.width - inset * 2, size.height - inset * 2),
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
        drawLine(
            color = color,
            start = Offset(size.width / 2, size.height * 0.04f),
            end = Offset(size.width / 2, size.height * 0.46f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
private fun QuickButton(text: String, emoji: String, highlight: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val dark = MaterialTheme.colorScheme.background.luminanceLow()
    // 浅色模式用墨黑高亮；深色模式下墨黑会和背景混在一起，改用蜂蜜黄
    val hiBg = if (dark) Honey else Ink
    val hiFg = if (dark) Ink else Color.White
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = if (highlight) hiBg else MaterialTheme.colorScheme.surfaceContainerLow,
        border = if (highlight) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(vertical = 12.dp, horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(emoji, fontSize = 20.sp)
            Spacer(Modifier.height(4.dp))
            Text(
                text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                color = if (highlight) hiFg else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

// ============================== 节点页 ==============================

@Composable
private fun NodesTab(
    locked: List<LockedServer>,
    info: SubscribeInfo?,
    rows: List<ServerRowUiModel>,
    selectedGuid: String?,
    isRunning: Boolean,
    pending: Boolean,
    isTesting: Boolean,
    onSelect: (String) -> Unit,
    /** 在“线路推荐”里点了一家：运营商代码、给这一家推荐的线路 */
    onPickGroup: (String, String) -> Unit,
    onConnect: () -> Unit,
    onTest: () -> Unit,
    onRefresh: () -> Unit,
) {
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current

    val categories = remember(rows) { rows.map { protocolCategory(it) }.distinct() }
    val shown = remember(rows, query, filter) {
        rows
            .filter { filter.isEmpty() || protocolCategory(it) == filter }
            .filter { query.isBlank() || it.remarks.contains(query.trim(), ignoreCase = true) }
            .let { bySpeed(it, tested = rows.any { row -> row.testDelayMillis != 0L }) }
    }
    // 线路推荐：电信、移动、联通各一条，站长每天在后台选。一条都没有就整块不显示。每次打开这一页都问一次最新的
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { runCatching { FatbeeLineGroups.autoRefresh(FatbeeLineGroups.OPEN_INTERVAL_MS) } }
    }
    val daily by FatbeeLineGroups.daily.collectAsState()
    val groups by FatbeeLineGroups.groups.collectAsState()
    val picked by FatbeeLineGroups.picked.collectAsState()
    val following by FatbeeLineGroups.following.collectAsState()
    val recommended = remember(daily, groups, rows) { FatbeeLineGroups.shownDaily(daily, groups, rows) { it.profile.remarks } }
    // 收藏和最近用过的线路。后台关掉这个功能就没有星星、没有这一块
    val features by FatbeeFeatures.config.collectAsState()
    val starsOn = features.show(Feature.FAVORITES)
    val favorites by FatbeeLines.favorites.collectAsState()
    val recent by FatbeeLines.recent.collectAsState()
    // 先读最新的（可能是别的进程写的），再跟现在的线路对一遍：改了名的跟着改
    LaunchedEffect(rows.map { it.guid }) {
        withContext(Dispatchers.IO) {
            FatbeeLines.reload()
            FatbeeLines.follow(rows.map { it.profile })
        }
    }
    val (liked, used) = remember(starsOn, favorites, recent, rows, selectedGuid) {
        if (!starsOn) emptyList<ServerRowUiModel>() to emptyList<ServerRowUiModel>()
        else FatbeeLines.shown(favorites, recent, rows, rows.firstOrNull { it.guid == selectedGuid }) { FatbeeLines.mark(it.profile) }
    }
    val starred = remember(liked) { liked.map { it.guid }.toSet() }
    val star: (ServerRowUiModel) -> Boolean? = { if (starsOn) it.guid in starred else null }
    val onStar: (ServerRowUiModel) -> Unit = { row -> FatbeeLines.toggleFavorite(row.profile, rows.map { it.profile }) }
    val browsing = query.isBlank() && filter.isEmpty()   // 搜索、按类型筛选时先收起上面两块，直接看结果

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp),
    ) {
        item {
            Row(
                modifier = Modifier.padding(start = 20.dp, end = 8.dp, top = 10.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.fatbee_nodes_title), fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
                IconButton(onClick = onRefresh) {
                    Icon(painterResource(R.drawable.ic_refresh_24dp), contentDescription = stringResource(R.string.fatbee_refresh))
                }
                // 一键测速：按一下测出所有线路的延迟（真实连一次，比 Ping 更准），测完按快慢排
                Button(
                    onClick = onTest,
                    enabled = !isTesting,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Honey, contentColor = Ink),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    modifier = Modifier.padding(end = 8.dp),
                ) {
                    Text(stringResource(if (isTesting) R.string.fatbee_testing else R.string.fatbee_test_all), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        }
        item { UsageStrip(info) }
        if (recommended.isNotEmpty() && browsing) {
            item {
                DailyCard(
                    title = daily?.title ?: PanelText(), shown = recommended, picked = picked.takeIf { following },
                    current = rows.firstOrNull { it.guid == selectedGuid }, isRunning = isRunning, pending = pending,
                    onPickGroup = onPickGroup, onConnect = onConnect,
                )
            }
        }
        if (browsing && (liked.isNotEmpty() || used.isNotEmpty())) {
            item {
                Card(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), padding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)) {
                    // 两个小标题后台都能改（favorites.title、favorites.recent），空着用内置的
                    listOf(featureTitle(features, Feature.FAVORITES) to liked, featureWords(features, Feature.FAVORITES, "recent", stringResource(R.string.fatbee_recent_lines)) to used).filter { it.second.isNotEmpty() }.forEach { (title, lines) ->
                        Text(title, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        lines.forEach { row ->
                            NodeLine(
                                selected = row.guid == selectedGuid, title = row.remarks, subtitle = protocolLabel(row), delay = row.testDelayMillis,
                                star = star(row), onStar = { onStar(row) }, onClick = { onSelect(row.guid) },
                            )
                        }
                    }
                }
            }
        }
        if (browsing && (recommended.isNotEmpty() || liked.isNotEmpty() || used.isNotEmpty())) {
            item {
                Text(
                    stringResource(R.string.fatbee_all_lines), fontSize = 14.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 20.dp, top = 10.dp, bottom = 2.dp),
                )
            }
        }
        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(stringResource(R.string.fatbee_search_hint)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_search_24dp), contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, autoCorrectEnabled = false),
                // 输入管理员暗号后按回车：切换管理员模式，并清空搜索框（暗号不留在屏幕上）
                keyboardActions = KeyboardActions(onSearch = {
                    val admin = FatbeePrefs.tryAdminCode(query)
                    if (admin != null) {
                        query = ""
                        context.toast(if (admin) R.string.fatbee_admin_on else R.string.fatbee_admin_off)
                    }
                    focus.clearFocus()
                }),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        if (categories.size > 1) {
            item {
                Row(
                    modifier = Modifier
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(3.dp),
                ) {
                    (listOf("") + categories).forEach { c ->
                        val on = filter == c
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (on) MaterialTheme.colorScheme.surfaceContainerLow else Color.Transparent)
                                .clickable { filter = c }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(if (c.isEmpty()) stringResource(R.string.fatbee_filter_all) else c, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
        item {
            Card(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), padding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
                shown.forEachIndexed { i, row ->
                    if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    NodeLine(
                        selected = row.guid == selectedGuid,
                        title = row.remarks,
                        subtitle = protocolLabel(row),
                        delay = row.testDelayMillis,
                        star = star(row),
                        onStar = { onStar(row) },
                        onClick = { onSelect(row.guid) },
                    )
                }
                if (rows.isEmpty()) {
                    Text(
                        stringResource(R.string.fatbee_no_nodes_short),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 16.dp),
                    )
                }
            }
        }
        // 试用会员：不再一条条列出锁住的线路（站长 12-11 定），只放一张卡片说升级后线路和流量更多，点了去购买页
        if (lockedToShow(locked, rows.map { it.remarks }, "").isNotEmpty() && filter.isEmpty()) {
            item {
                Surface(
                    color = Color(0xFFFFF4CC), shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(16.dp)).clickable { BuyActivity.open(context) },
                ) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("👑", fontSize = 20.sp)
                        Spacer(Modifier.width(12.dp))
                        Text(
                            stringResource(R.string.fatbee_locked_upsell), fontSize = 14.sp, fontWeight = FontWeight.Bold,
                            color = Color(0xFF3D2E00), modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.fatbee_locked_upgrade) + " ›", color = Color(0xFF8A6500), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }
            }
        }
        item {
            Text(
                stringResource(R.string.fatbee_nodes_footer),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(16.dp),
            )
        }
    }
}

/** 测过速就按快慢排（连不上的放最后），没测过保持站长后台的顺序 */
private fun bySpeed(rows: List<ServerRowUiModel>, tested: Boolean): List<ServerRowUiModel> =
    if (!tested) rows else rows.sortedBy { if (it.testDelayMillis > 0) it.testDelayMillis else Long.MAX_VALUE }

/**
 * 线路推荐：电信、移动、联通一家一行，写着今天推荐的线路。点一行就用那条，以后跟着那一家走（[picked]；自己挑了线路就是 null）。
 * 点过之后标题右边有“点击连接”，不用回首页。
 */
@Composable
private fun DailyCard(
    title: PanelText,
    shown: List<Pair<DailyLine, ServerRowUiModel>>,
    picked: String?,
    current: ServerRowUiModel?,
    isRunning: Boolean,
    pending: Boolean,
    onPickGroup: (String, String) -> Unit,
    onConnect: () -> Unit,
) {
    val lang = FatbeeLang.current()
    val inUse = FatbeeLineGroups.inUse(shown, current, picked)
    Card(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), padding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 6.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 38.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title.pick(lang) ?: stringResource(R.string.fatbee_recommended), fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (isRunning && inUse.isNotEmpty()) {
                Text(stringResource(R.string.fatbee_connected), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Good)
            } else if (!isRunning && picked in inUse) {
                Text(
                    stringResource(if (pending) R.string.fatbee_connecting else R.string.fatbee_tap_to_connect),
                    fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Ink,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(Honey).clickable(onClick = onConnect)
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                )
            }
        }
        shown.forEach { (item, row) ->
            val on = item.code in inUse
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                    .clickable { onPickGroup(item.code, row.guid) }
                    .heightIn(min = 42.dp).padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(18.dp).clip(CircleShape)
                        .border(if (on) 5.5.dp else 2.dp, if (on) Honey else MaterialTheme.colorScheme.outlineVariant, CircleShape),
                )
                Spacer(Modifier.width(10.dp))
                val name = item.title.pick(lang) ?: FatbeeLineGroups.builtInTitle(item.code)?.let { stringResource(it) } ?: item.code
                Text(
                    name + if (lang == FatbeeLang.Lang.EN) ":" else "：",
                    fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                )
                Spacer(Modifier.width(if (lang == FatbeeLang.Lang.EN) 6.dp else 0.dp))
                Text(
                    row.remarks, fontSize = 14.5.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                DelayText(row.testDelayMillis, Modifier.padding(start = 8.dp))
            }
        }
    }
}

/** 线路页顶上的流量条：套餐名、几天后重置、到期日、剩余百分比、剩余 / 总量 */
@Composable
private fun UsageStrip(info: SubscribeInfo?) {
    info ?: return
    Card(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                info.planName ?: stringResource(R.string.app_name),
                fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Column(horizontalAlignment = Alignment.End) {
                if (info.total > 0 && info.resetDay != null) Label(stringResource(R.string.fatbee_usage_reset_in, info.resetDay))
                val exp = info.expiredAt
                Label(
                    if (exp == null) stringResource(R.string.fatbee_long_term)
                    else stringResource(R.string.fatbee_usage_expires, Instant.ofEpochSecond(exp).atZone(ZoneId.systemDefault()).toLocalDate().toString())
                )
            }
        }
        if (info.total > 0) {
            val left = usageLeftFraction(info.upload + info.download, info.total)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    stringResource(R.string.fatbee_usage_left, String.format(Locale.ROOT, "%.1f", left * 100)),
                    fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, modifier = Modifier.weight(1f),
                )
                Text(
                    stringResource(R.string.fatbee_usage_amounts, gb(info.remaining), gb(info.total)),
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (info.packRemaining > 0) Label(stringResource(R.string.fatbee_pack_included, gb(info.packRemaining)))
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { left },
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(5.dp)),
                color = if (left < 0.1f) Bad else Honey,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                drawStopIndicator = {},
            )
        }
    }
}

/** 要显示的灰色线路：去掉和已有线路同名的（免得一条线路出现两次），再按搜索框过滤 */
internal fun lockedToShow(locked: List<LockedServer>, ownNames: List<String>, query: String): List<LockedServer> {
    val own = ownNames.map { it.trim() }.toSet()
    val q = query.trim()
    return locked.filter { it.name !in own }.distinctBy { it.name }
        .filter { q.isEmpty() || it.name.contains(q, ignoreCase = true) }
}

/** 还剩几成流量（0 到 1） */
internal fun usageLeftFraction(used: Long, total: Long): Float =
    if (total <= 0) 0f else (1f - used.toFloat() / total).coerceIn(0f, 1f)

/** 测速结果里延迟最低的那条（只算测通的，延迟 > 0）；一条都没通返回 null */
internal fun pickFastest(delays: List<Pair<String, Long>>): String? =
    delays.filter { it.second > 0 }.minByOrNull { it.second }?.first

/** 第一次自动选哪条：先在专线里挑最快的；没有专线、专线都测不通，才在全部线路里挑 */
internal fun pickAuto(delays: List<Pair<String, Long>>, premium: Set<String>): String? =
    pickFastest(delays.filter { it.first in premium }) ?: pickFastest(delays)

@Composable
private fun NodeLine(
    selected: Boolean,
    title: String,
    subtitle: String,
    delay: Long?,
    badge: String? = null,
    /** 收藏没有；null = 不显示星星 */
    star: Boolean? = null,
    onStar: () -> Unit = {},
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .border(if (selected) 6.dp else 2.dp, if (selected) Honey else MaterialTheme.colorScheme.outlineVariant, CircleShape),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (badge != null) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        badge, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color(0xFF8A6500),
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(HoneyPale).padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            Text(subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        if (delay != null) DelayText(delay, Modifier.padding(start = 8.dp))
        if (star != null) {
            Box(
                Modifier.padding(start = 4.dp).size(36.dp).clip(CircleShape)
                    .clickable(onClickLabel = stringResource(if (star) R.string.fatbee_favorite_remove else R.string.fatbee_favorite_add), onClick = onStar),
                contentAlignment = Alignment.Center,
            ) {
                Text(if (star) "★" else "☆", fontSize = 19.sp, color = if (star) Honey else MaterialTheme.colorScheme.outline)
            }
        }
    }
}

// ============================== 我的 ==============================

/** “我的”页要打开的原版页面，由 MainActivity 负责打开（返回时它会处理需要重连的设置） */
internal enum class FbScreen { PerAppProxy, Settings, Routing, Features }

@Composable
private fun MeTab(
    info: SubscribeInfo?,
    isRunning: Boolean,
    update: AppVersion?,
    unreadTickets: Boolean,
    noticesUnseen: Boolean,
    giftsShown: Boolean,
    giftsNew: Int,
    onUpdate: (AppVersion) -> Unit,
    onOpen: (FbScreen) -> Unit,
    onLogout: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var support by remember { mutableStateOf(false) }
    var checkingUpdate by remember { mutableStateOf(false) }
    val admin by FatbeePrefs.adminUnlocked.collectAsState()
    val mode by FatbeeMode.mode.collectAsState()
    val directSites by com.v2ray.ang.fatbee.DirectSites.sites.collectAsState()
    val features by FatbeeFeatures.config.collectAsState()
    val account = AccountName.display(info?.email?.takeIf { it.isNotBlank() } ?: FatbeeSession.account)
    var dialog by remember { mutableStateOf<String?>(null) }

    val modeName = stringResource(if (mode == FatbeeMode.Mode.SMART) R.string.fatbee_mode_smart else R.string.fatbee_mode_global)
    val currentLang = AppCompatDelegate.getApplicationLocales().toLanguageTags()
    val langName = when {
        currentLang.isBlank() -> stringResource(R.string.fatbee_lang_auto)
        currentLang.startsWith("zh-TW") || currentLang.startsWith("zh-Hant") -> "繁體中文"
        currentLang.startsWith("zh") -> "简体中文"
        currentLang.startsWith("en") -> "English"
        else -> Locale.forLanguageTag(currentLang).getDisplayName(Locale.forLanguageTag(currentLang))
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
        Text(
            stringResource(R.string.fatbee_tab_me), fontSize = 20.sp, fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
        )
        Card(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).clip(CircleShape).background(HoneyPale), contentAlignment = Alignment.Center) {
                    Text("🐝", fontSize = 22.sp)
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(account, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    val plan = info?.planName
                    val exp = info?.expiredAt?.let {
                        Instant.ofEpochSecond(it).atZone(ZoneId.systemDefault()).toLocalDate().toString()
                    }
                    val until = exp?.let { stringResource(R.string.fatbee_me_expires, it) }
                        ?: if (info?.packHolder == true) stringResource(R.string.fatbee_long_term) else null
                    val line = listOfNotNull(plan, until).joinToString(" · ")
                    if (line.isNotEmpty()) Text(line, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Card(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), padding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
            // 今日促销/公告（站长 12-14 要的）：站长在后台“APP端公告”里发给安卓的消息；有没看过或改过的就出红点
            MeLine(
                "🎁 " + stringResource(R.string.fatbee_app_notices), "›",
                subtitle = if (noticesUnseen) stringResource(R.string.fatbee_app_notices_new_sub) else null,
                dot = noticesUnseen,
            ) { com.v2ray.ang.fatbee.AppNoticesActivity.open(context) }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            // 我的背包/返佣（站长 12-27 要的，名字跟会员中心菜单一样）：流量重置卡和推荐码；没看过的出红色数字
            if (giftsShown) {
                MeLine(
                    "🎒 " + giftsTitle(context, features), "›",
                    subtitle = if (giftsNew > 0) giftText(context, features, GiftText.UNSEEN, mapOf("n" to giftsNew.toString())) else null,
                    dot = giftsNew > 0, count = giftsNew,
                ) { GiftsActivity.open(context) }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            MeLine(stringResource(R.string.fatbee_buy), "›") { BuyActivity.open(context) }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            MeLine(stringResource(R.string.fatbee_my_orders), "↗") { FatbeeWeb.openMemberPage(context, scope, "order") }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            MeLine(stringResource(R.string.fatbee_recovery_code), "↗") { FatbeeWeb.openPanelPath(context, "/fatbee/recovery") }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            // 联系客服只放在“我的”（站长 12-10 定）；客服回复了工单就出红点和红字
            MeLine(
                stringResource(R.string.fatbee_support_title), "›",
                subtitle = if (unreadTickets) stringResource(R.string.fatbee_ticket_unread) else null,
                dot = unreadTickets,
            ) { support = true }
        }
        Card(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), padding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
            MeLine(stringResource(R.string.fatbee_connection_mode), "$modeName ›") { dialog = "mode" }
            if (com.v2ray.ang.fatbee.FatbeeRelay.available) {
                val relayOn by com.v2ray.ang.fatbee.FatbeeRelay.enabled.collectAsState()
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                MeLine(
                    stringResource(R.string.fatbee_relay_title),
                    stringResource(if (relayOn) R.string.fatbee_relay_state_on else R.string.fatbee_relay_state_off),
                    subtitle = stringResource(R.string.fatbee_relay_me_desc),
                ) { com.v2ray.ang.fatbee.FatbeeRelay.setEnabled(!relayOn) }
            }
            if (features.show(Feature.SPLIT_APPS)) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                MeLine(featureTitle(features, Feature.SPLIT_APPS), "›", subtitle = featureDesc(features, Feature.SPLIT_APPS)) { onOpen(FbScreen.PerAppProxy) }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            // 开机启动、自动连接这些开关都在这一页；后台把里面的功能全关掉就不显示这一行
            if (com.v2ray.ang.fatbee.FeatureActivity.LISTED.any(features::show)) {
                MeLine(stringResource(R.string.fatbee_features), "›", subtitle = stringResource(R.string.fatbee_features_desc)) { onOpen(FbScreen.Features) }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            MeLine(stringResource(R.string.fatbee_language), "$langName ›") { dialog = "lang" }
        }
        if (update != null) {
            Card(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), padding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
                MeLine("🆕 " + stringResource(R.string.fatbee_update_title, update.version), "›") { onUpdate(update) }
            }
        }
        Card(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), padding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
            MeLine(stringResource(R.string.fatbee_advanced), "›", subtitle = stringResource(R.string.fatbee_advanced_desc)) { onOpen(FbScreen.Settings) }
            if (admin) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                MeLine(stringResource(R.string.fatbee_routing_rules), "›") { onOpen(FbScreen.Routing) }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                MeLine(stringResource(R.string.fatbee_original_ui), "›") { FatbeePrefs.setOriginalUi(true) }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            // 手动检查更新：读官网的版本文件，有新版本就弹提醒，没有或者读不到都说一声
            MeLine(
                stringResource(R.string.fatbee_update_check),
                if (checkingUpdate) stringResource(R.string.fatbee_update_checking) else "›",
            ) {
                if (!checkingUpdate) {
                    checkingUpdate = true
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching { com.v2ray.ang.fatbee.FatbeeUpdate.check() }
                                .getOrDefault(com.v2ray.ang.fatbee.FatbeeUpdate.Result.FAILED)
                        }
                        checkingUpdate = false
                        val found = FatbeeNews.update.value
                        when {
                            found != null -> onUpdate(found)
                            result == com.v2ray.ang.fatbee.FatbeeUpdate.Result.UP_TO_DATE ->
                                context.toast(context.getString(R.string.fatbee_update_latest, BuildConfig.VERSION_NAME))
                            else -> context.toast(R.string.fatbee_update_failed)
                        }
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            MeLine(stringResource(R.string.fatbee_about), stringResource(R.string.fatbee_version, BuildConfig.VERSION_NAME) + " ›") { dialog = "about" }
        }
        if (support) {
            SupportSheet(
                unread = unreadTickets,
                // 一键反馈：后台关掉这个功能就不显示
                report = if (features.show(Feature.DIAGNOSTICS)) featureTitle(features, Feature.DIAGNOSTICS) to featureDesc(features, Feature.DIAGNOSTICS) else null,
                onReport = {
                    support = false
                    com.v2ray.ang.fatbee.DiagnosticsActivity.open(context, isRunning)
                },
                onAsk = {
                    support = false
                    com.v2ray.ang.fatbee.TicketActivity.open(context)
                },
                onEmail = {
                    support = false
                    emailSupport(context, account)
                },
                onDismiss = { support = false },
            )
        }
        Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).clickable(onClick = onLogout),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Text(
                stringResource(R.string.fatbee_logout), color = Bad, fontWeight = FontWeight.Bold,
                modifier = Modifier.fillMaxWidth().padding(14.dp), textAlign = TextAlign.Center,
            )
        }
    }

    when (dialog) {
        "mode" -> ChoiceDialog(
            title = stringResource(R.string.fatbee_connection_mode),
            options = listOf(
                Triple(FatbeeMode.Mode.SMART, stringResource(R.string.fatbee_mode_smart), stringResource(R.string.fatbee_mode_smart_desc)),
                Triple(FatbeeMode.Mode.GLOBAL, stringResource(R.string.fatbee_mode_global), stringResource(R.string.fatbee_mode_global_desc)),
            ),
            selected = mode,
            footer = {
                // 不走 VPN 的网站：会员自己加的直连名单，两种模式都有效
                HorizontalDivider(Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .clickable { dialog = null; com.v2ray.ang.fatbee.DirectSitesActivity.open(context) }.padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.fatbee_direct_title), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text(stringResource(R.string.fatbee_direct_row_desc), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(
                        (if (directSites.isEmpty()) "" else directSites.size.toString() + " ") + "›",
                        color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 15.sp,
                    )
                }
            },
            onDismiss = { dialog = null },
            onPick = { picked ->
                dialog = null
                if (picked != mode) {
                    val name = context.getString(if (picked == FatbeeMode.Mode.SMART) R.string.fatbee_mode_smart else R.string.fatbee_mode_global)
                    scope.launch {
                        withContext(Dispatchers.IO) { FatbeeMode.apply(context.applicationContext, picked, isRunning) }
                        context.toast(context.getString(R.string.fatbee_mode_changed, name))
                    }
                }
            },
        )

        "lang" -> ChoiceDialog(
            title = stringResource(R.string.fatbee_language),
            options = listOf(
                Triple(Language.AUTO, stringResource(R.string.fatbee_lang_auto), null),
                Triple(Language.CHINA, "简体中文", null),
                Triple(Language.TRADITIONAL_CHINESE, "繁體中文", null),
                Triple(Language.ENGLISH, "English", null),
            ),
            selected = when {
                currentLang.isBlank() -> Language.AUTO
                currentLang.startsWith("zh-TW") || currentLang.startsWith("zh-Hant") -> Language.TRADITIONAL_CHINESE
                currentLang.startsWith("zh") -> Language.CHINA
                currentLang.startsWith("en") -> Language.ENGLISH
                else -> null
            },
            onDismiss = { dialog = null },
            onPick = { picked ->
                dialog = null
                AppLocaleManager.setApplicationLanguage(picked.code)
            },
        )

        "about" -> AboutDialog(onDismiss = { dialog = null })
    }
}

@Composable
private fun <T> ChoiceDialog(
    title: String,
    options: List<Triple<T, String, String?>>,
    selected: T?,
    onDismiss: () -> Unit,
    onPick: (T) -> Unit,
    footer: (@Composable () -> Unit)? = null,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                options.forEach { (value, label, desc) ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onPick(value) }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val on = value == selected
                        Box(
                            Modifier.size(20.dp).clip(CircleShape)
                                .border(if (on) 6.dp else 2.dp, if (on) Honey else MaterialTheme.colorScheme.outlineVariant, CircleShape)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(label, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            if (desc != null) Text(desc, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                footer?.invoke()
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.fatbee_close), color = MaterialTheme.colorScheme.onSurface) }
        },
    )
}

@Composable
private fun AboutDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var showLicenses by remember { mutableStateOf(false) }
    if (showLicenses) {
        // 开源许可证：原版自带的清单（GPL 要求保留）
        AlertDialog(
            onDismissRequest = { showLicenses = false },
            title = { Text(stringResource(R.string.fatbee_oss_license)) },
            text = {
                AndroidView(
                    modifier = Modifier.fillMaxWidth().height(420.dp),
                    factory = { ctx -> WebView(ctx).apply { loadUrl("file:///android_asset/open_source_licenses.html") } },
                )
            },
            confirmButton = {
                TextButton(onClick = { showLicenses = false }) { Text(stringResource(R.string.fatbee_close), color = MaterialTheme.colorScheme.onSurface) }
            },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Image(painterResource(R.drawable.ic_fatbee_logo), contentDescription = null, modifier = Modifier.size(56.dp)) },
        title = { Text("${stringResource(R.string.app_name)}  ${BuildConfig.VERSION_NAME}", fontWeight = FontWeight.Bold) },
        text = {
            Column {
                // 署名（ADDITIONAL_TERMS.md 要求改装版保留，不要删改）
                Text(stringResource(R.string.fatbee_attribution), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.fatbee_about_based), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                MeLine(stringResource(R.string.fatbee_original_project), "↗") { FatbeeWeb.openUrl(context, FatbeeConfig.ORIGINAL_PROJECT_URL) }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                if (FatbeeConfig.WEBSITE_URL.isNotBlank()) {
                    MeLine(stringResource(R.string.fatbee_website), "↗") { FatbeeWeb.openUrl(context, FatbeeConfig.WEBSITE_URL) }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    MeLine(stringResource(R.string.fatbee_privacy), "↗") { FatbeeWeb.openUrl(context, FatbeeConfig.WEBSITE_URL + "/privacy") }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                if (FatbeeConfig.SOURCE_URL.isNotBlank()) {
                    MeLine(stringResource(R.string.fatbee_source_code), "↗") { FatbeeWeb.openUrl(context, FatbeeConfig.SOURCE_URL) }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                MeLine(stringResource(R.string.fatbee_oss_license), "›") { showLicenses = true }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.fatbee_close), color = MaterialTheme.colorScheme.onSurface) }
        },
    )
}

@Composable
private fun MeLine(title: String, trailing: String, subtitle: String? = null, dot: Boolean = false, count: Int = 0, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                if (dot) {
                    Spacer(Modifier.width(6.dp))
                    // 说得出几个的写数字，说不出的一个小圆点
                    if (count > 0) androidx.compose.material3.Badge(containerColor = Bad, contentColor = Color.White) { Text(count.toString()) }
                    else Box(Modifier.size(9.dp).clip(CircleShape).background(Bad))
                }
            }
            // 有红点时这行小字也用红色（“客服回复了你的工单”）
            if (subtitle != null) Text(subtitle, fontSize = 12.sp, color = if (dot) Bad else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(trailing, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
    }
}

// ============================== 小部件 ==============================

@Composable
private fun Card(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(16.dp),
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(padding)) { content() }
    }
}

@Composable
private fun Label(text: String) {
    Text(text, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun DelayText(delay: Long, modifier: Modifier = Modifier) {
    val (text, color) = when {
        delay > 0 -> "${delay}ms" to when {
            delay < 300 -> Good
            delay < 800 -> Warn
            else -> Bad
        }
        delay < 0 -> stringResource(R.string.fatbee_timeout) to Bad
        else -> "" to Color.Unspecified
    }
    if (text.isNotEmpty()) Text(text, color = color, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = modifier)
}

private fun protocolCategory(row: ServerRowUiModel): String {
    val p = row.profile
    return when {
        p.security.equals("reality", ignoreCase = true) -> "Reality"
        p.configType == EConfigType.HYSTERIA2 -> "Hysteria2"
        else -> p.configType.name.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) }
    }
}

private fun protocolLabel(row: ServerRowUiModel): String {
    val p = row.profile
    return when {
        p.configType == EConfigType.VLESS && p.security.equals("reality", ignoreCase = true) -> "VLESS Reality"
        p.configType == EConfigType.HYSTERIA2 -> "Hysteria2"
        else -> row.typeDescription
    }
}

private fun gb(bytes: Long): String = String.format(Locale.ROOT, "%.1f GB", bytes / 1073741824.0)

private fun formatDuration(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return String.format(Locale.ROOT, "%02d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60)
}

private fun Color.luminanceLow(): Boolean = (red * 0.299f + green * 0.587f + blue * 0.114f) < 0.5f

// ============================== 联系客服 ==============================

/** 客服邮箱（会员自己点了才会看到、才会用） */
private const val SUPPORT_EMAIL = "support@fatbeecloud.com"

/** 打开邮件 App：主题写 App 名，正文带上账号和版本号。手机没设置邮件时，复制邮箱地址并提示 */
private fun emailSupport(context: android.content.Context, account: String) {
    val subject = "${context.getString(R.string.app_name)} Android"
    val body = "\n\n—\n$account\n$subject ${BuildConfig.VERSION_NAME}"
    val uri = android.net.Uri.parse("mailto:$SUPPORT_EMAIL?subject=" + android.net.Uri.encode(subject) + "&body=" + android.net.Uri.encode(body))
    try {
        context.startActivity(android.content.Intent(android.content.Intent.ACTION_SENDTO, uri))
    } catch (e: Exception) {
        runCatching {
            val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("email", SUPPORT_EMAIL))
        }
        context.toast(context.getString(R.string.fatbee_support_no_mail), long = true)
    }
}

/** “联系客服”从底部弹出的小面板：两张卡片，每张带一行小字 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun SupportSheet(unread: Boolean, report: Pair<String, String>?, onReport: () -> Unit, onAsk: () -> Unit, onEmail: () -> Unit, onDismiss: () -> Unit) {
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 20.dp)) {
            Text(
                stringResource(R.string.fatbee_support_title), fontWeight = FontWeight.Bold, fontSize = 18.sp,
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            SupportChoice("💬", stringResource(R.string.fatbee_support_ticket), stringResource(R.string.fatbee_support_ticket_sub), unread, onAsk)
            report?.let { (title, desc) ->
                Spacer(Modifier.height(10.dp))
                SupportChoice("🩺", title, desc, false, onReport)
            }
            Spacer(Modifier.height(10.dp))
            SupportChoice("✉️", stringResource(R.string.fatbee_support_email, SUPPORT_EMAIL), stringResource(R.string.fatbee_support_hint), false, onEmail)
        }
    }
}

@Composable
private fun SupportChoice(emoji: String, title: String, sub: String, dot: Boolean, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(emoji, fontSize = 22.sp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    if (dot) {
                        Spacer(Modifier.width(6.dp))
                        Box(Modifier.size(9.dp).clip(CircleShape).background(Bad))
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(sub, fontSize = 12.sp, lineHeight = 17.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (dot) Text(stringResource(R.string.fatbee_ticket_unread), fontSize = 12.sp, color = Bad, fontWeight = FontWeight.Bold)
            }
            Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 18.sp)
        }
    }
}
