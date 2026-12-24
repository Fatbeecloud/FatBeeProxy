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

import android.net.VpnService
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import com.v2ray.ang.extension.toast
import com.v2ray.ang.ui.base.BaseComponentActivity

/**
 * “我的 → 更多功能”：会员自己开关的功能都在这一页。
 * 显示哪些、叫什么、说明怎么写、一开始是开还是关，后台都能改（见 [FatbeeFeatures]）；后台没写的用 App 内置的。
 */
class FeatureActivity : BaseComponentActivity() {

    companion object {
        /** 这一页里的功能，按顺序。全被后台关掉时“我的”页不显示入口 */
        val LISTED = listOf(Feature.AUTO_START, Feature.AUTO_CONNECT, Feature.FAILOVER)
    }

    /** 会员点了要 VPN 权限的开关、系统正在问他的时候，记着是哪个开关 */
    private var asking: Feature? = null
    private var changed by mutableIntStateOf(0)

    private val askVpn = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val feature = asking ?: return@registerForActivityResult
        asking = null
        if (it.resultCode == RESULT_OK) set(feature, true) else toast(R.string.fatbee_feature_needs_permission, long = true)
    }

    private fun set(feature: Feature, on: Boolean) {
        FatbeeFeatures.choose(feature, on)
        changed++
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
        FeaturePage(stringResource(R.string.fatbee_features), onBack = { finish() }) {
            FeatureCard {
                LISTED.filter(config::show).forEachIndexed { i, feature ->
                    if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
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
    else -> R.string.fatbee_features to R.string.fatbee_features_desc
}

/** 功能的名字：后台写了就用后台的，没写用内置的 */
@Composable
internal fun featureTitle(config: AppFeatureConfig, f: Feature, builtIn: Int = builtIn(f).first): String =
    FatbeeFeatures.text(config, f, "title") ?: stringResource(builtIn)

@Composable
internal fun featureDesc(config: AppFeatureConfig, f: Feature, builtIn: Int = builtIn(f).second): String =
    FatbeeFeatures.text(config, f, "desc") ?: stringResource(builtIn)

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
