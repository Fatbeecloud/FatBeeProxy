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

import android.content.Intent
import android.net.VpnService
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.R
import com.v2ray.ang.extension.toast
import com.v2ray.ang.handler.SettingsChangeManager
import com.v2ray.ang.ui.base.BaseComponentActivity

/**
 * “我的 → 更多功能”：会员自己开关的功能都在这一页。
 * 显示哪些、叫什么、说明怎么写、一开始是开还是关，后台都能改（见 [FatbeeFeatures]）；后台没写的用 App 内置的。
 */
class FeatureActivity : BaseComponentActivity() {

    companion object {
        /** 这一页里的功能，按顺序。全被后台关掉时“我的”页不显示入口 */
        val LISTED = listOf(Feature.AUTO_START, Feature.AUTO_CONNECT, Feature.FAILOVER, Feature.KILL_SWITCH, Feature.TRAY_SPEED)
        private const val EXTRA_PAGE = "fatbee_feature_page"
        private const val STATE_ASKING = "asking"
        private const val STATE_KILL_SWITCH = "kill_switch_page"
    }

    /** 会员点了要 VPN 权限的开关、系统正在问他的时候，记着是哪个开关 */
    private var asking: Feature? = null
    private var changed by mutableIntStateOf(0)
    private var killSwitchPage by mutableStateOf(false)

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        // 调试版截图用：直接打开断网保护的说明
        if (BuildConfig.DEBUG && intent.getStringExtra(EXTRA_PAGE) == "kill") killSwitchPage = true
        savedInstanceState?.let { saved ->
            asking = saved.getString(STATE_ASKING)?.let { name -> Feature.entries.firstOrNull { it.name == name } }
            killSwitchPage = saved.getBoolean(STATE_KILL_SWITCH, killSwitchPage)
        }
    }

    /** 系统在问 VPN 权限、或者会员去了系统设置的时候，这一页可能被系统收走重建：记着问到哪个开关、停在哪一页 */
    override fun onSaveInstanceState(outState: android.os.Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_ASKING, asking?.name)
        outState.putBoolean(STATE_KILL_SWITCH, killSwitchPage)
    }

    override fun onResume() {
        super.onResume()
        changed++   // 从系统设置回来，断网保护的状态可能变了
    }

    /** 系统的 VPN 设置页。安卓没有办法直接跳到某个开关，也不让 App 替会员打开 */
    private fun openSystemVpnSettings() {
        runCatching { startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) }
            .onFailure { toast(R.string.fatbee_kill_switch_no_page, long = true) }
    }

    private val askVpn = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val feature = asking ?: return@registerForActivityResult
        asking = null
        if (it.resultCode == RESULT_OK) set(feature, true) else toast(R.string.fatbee_feature_needs_permission, long = true)
    }

    private fun set(feature: Feature, on: Boolean) {
        FatbeeFeatures.choose(feature, on)
        changed++
        // 网速要连接时就开始统计：返回“我的”时，正在连接的话会重连一次（跟高级设置里改开关一样）
        if (feature == Feature.TRAY_SPEED) SettingsChangeManager.makeRestartService()
    }

    /** 开机启动、自动连接要以前允许过 VPN 连接才能自己连上：没允许过就现在问，不允许就不打开开关 */
    private fun toggle(feature: Feature, on: Boolean) {
        if (on && feature in listOf(Feature.AUTO_START, Feature.AUTO_CONNECT) && !FatbeeAutoStart.hasPermission(this)) {
            val intent = VpnService.prepare(this)
            if (intent != null) {
                asking = feature
                askVpn.launch(intent)
                return
            }
        }
        set(feature, on)
    }

    @Composable
    override fun ScreenContent() {
        val config by FatbeeFeatures.config.collectAsState()
        BackHandler(enabled = killSwitchPage) { killSwitchPage = false }
        if (killSwitchPage) {
            FeaturePage(featureTitle(config, Feature.KILL_SWITCH), onBack = { killSwitchPage = false }) {
                KillSwitchGuide(config, remember(changed) { FatbeeKillSwitch.last() }, onOpen = ::openSystemVpnSettings)
            }
            return
        }
        FeaturePage(stringResource(R.string.fatbee_features), onBack = { finish() }) {
            FeatureCard {
                LISTED.filter(config::show).forEachIndexed { i, feature ->
                    if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    if (feature == Feature.KILL_SWITCH) {
                        // 真正的开关在手机系统里，这里只带会员去看说明
                        LinkLine(featureTitle(config, feature), featureDesc(config, feature)) { killSwitchPage = true }
                        return@forEachIndexed
                    }
                    val on = remember(changed, config) { config.isOn(feature, FatbeeFeatures.chosen(feature)) }
                    SwitchLine(featureTitle(config, feature), featureDesc(config, feature), on) { toggle(feature, it) }
                }
            }
        }
    }
}

/** 内置的标题和说明 */
private fun builtIn(f: Feature): Pair<Int, Int> = when (f) {
    Feature.AUTO_START -> R.string.fatbee_auto_start to R.string.fatbee_auto_start_desc
    Feature.AUTO_CONNECT -> R.string.fatbee_auto_connect to R.string.fatbee_auto_connect_desc
    Feature.FAILOVER -> R.string.fatbee_failover to R.string.fatbee_failover_desc
    Feature.KILL_SWITCH -> R.string.fatbee_kill_switch to R.string.fatbee_kill_switch_desc
    Feature.TRAY_SPEED -> R.string.fatbee_tray_speed to R.string.fatbee_tray_speed_desc
    Feature.SPLIT_APPS -> R.string.fatbee_per_app to R.string.fatbee_per_app_desc
    Feature.DIAGNOSTICS -> R.string.fatbee_diag to R.string.fatbee_diag_desc
    // 收藏只用标题（线路页那一块），没有说明，这一句用不到
    Feature.FAVORITES -> R.string.fatbee_favorites to R.string.fatbee_features_desc
    Feature.GIFTS -> R.string.fatbee_gifts_title to R.string.fatbee_gifts_desc
    Feature.INVITE -> R.string.fatbee_referral_title to R.string.fatbee_referral_subtitle
    // 只有登录页那一句话，没有标题
    Feature.LOGIN -> R.string.fatbee_login_button to R.string.fatbee_login_line
}

/** 功能的名字：后台写了就用后台的，没写用内置的 */
@Composable
internal fun featureTitle(config: AppFeatureConfig, f: Feature, builtIn: Int = builtIn(f).first): String =
    FatbeeFeatures.text(config, f, "title") ?: stringResource(builtIn)

@Composable
internal fun featureDesc(config: AppFeatureConfig, f: Feature, builtIn: Int = builtIn(f).second): String =
    FatbeeFeatures.text(config, f, "desc") ?: stringResource(builtIn)

/** 功能页面里的别的字：后台写了用后台的（{to} 这样的代号换成 values 里的），没写用内置的 */
@Composable
internal fun featureWords(config: AppFeatureConfig, f: Feature, part: String, builtIn: String, values: Map<String, String> = emptyMap()): String =
    FatbeeFeatures.text(config, f, part)?.let { FatbeeFeatures.fill(it, values) } ?: builtIn

/** 带返回键和标题的一页 */
@Composable
internal fun FeaturePage(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)) {
                    Text("‹", fontSize = 26.sp)
                }
                Text(title, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            }
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) { content() }
        }
    }
}

@Composable
internal fun FeatureCard(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) { content() }
    }
}

/** 断网保护：先说清楚开了会怎样、怎么关，再给去系统设置的按钮 */
@Composable
private fun KillSwitchGuide(config: AppFeatureConfig, state: FatbeeKillSwitch.State, onOpen: () -> Unit) {
    val context = LocalContext.current
    val app = remember { FatbeeKillSwitch.nameInSystemSettings(context) }
    val stateText = when (state) {
        FatbeeKillSwitch.State.LOCKDOWN -> R.string.fatbee_kill_switch_on
        FatbeeKillSwitch.State.ALWAYS_ON -> R.string.fatbee_kill_switch_half
        FatbeeKillSwitch.State.OFF -> R.string.fatbee_kill_switch_off
        FatbeeKillSwitch.State.UNKNOWN -> null
    }
    FeatureCard {
        GuideText(stringResource(R.string.fatbee_kill_switch_what))
        stateText?.let { GuideText(stringResource(it), bold = true) }
    }
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        shape = RoundedCornerShape(20.dp), color = Color(0xFFFFF4CC),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            val ink = Color(0xFF3D2E00)
            GuideText(stringResource(R.string.fatbee_kill_switch_risk_title), bold = true, color = ink)
            listOf(R.string.fatbee_kill_switch_risk_1, R.string.fatbee_kill_switch_risk_2, R.string.fatbee_kill_switch_risk_3)
                .forEach { GuideText("• " + stringResource(it), color = ink) }
        }
    }
    FeatureCard {
        GuideText(stringResource(R.string.fatbee_kill_switch_how_title), bold = true)
        GuideText(featureWords(config, Feature.KILL_SWITCH, "steps", stringResource(R.string.fatbee_kill_switch_how, app), mapOf("app" to app)))
        GuideText(stringResource(R.string.fatbee_kill_switch_undo_title), bold = true)
        GuideText(featureWords(config, Feature.KILL_SWITCH, "undo", stringResource(R.string.fatbee_kill_switch_undo), mapOf("app" to app)))
    }
    Button(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).height(50.dp),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF5B800), contentColor = Color(0xFF14130F)),
    ) { Text(stringResource(R.string.fatbee_kill_switch_open), fontWeight = FontWeight.Bold, fontSize = 15.sp) }
}

@Composable
private fun GuideText(text: String, bold: Boolean = false, color: Color = MaterialTheme.colorScheme.onSurface) {
    Text(
        text, fontSize = 14.sp, lineHeight = 21.sp, color = color,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.padding(vertical = 5.dp),
    )
}

@Composable
internal fun LinkLine(title: String, desc: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            if (desc.isNotBlank()) {
                Text(desc, fontSize = 12.5.sp, lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
            }
        }
        Spacer(Modifier.width(12.dp))
        Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 16.sp)
    }
}

@Composable
internal fun SwitchLine(title: String, desc: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!on) }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            if (desc.isNotBlank()) {
                Text(desc, fontSize = 12.5.sp, lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
            }
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = on, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedThumbColor = Color(0xFF14130F), checkedTrackColor = Color(0xFFF5B800)),
        )
    }
}
