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

import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.extension.isGroupType
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.util.LogUtil

/** 手机里的一条线路：编号和内容。每次更新线路，编号都会换新的 */
typealias SavedLine = Pair<String, ProfileItem>

/**
 * “选中的线路”只能是会员自己的（App 管理的那条订阅里的）。以前从别处导进来的线路不删，但不会被选中、被连上。
 * 管理员开着原版界面时，他自己加的线路照用。
 */
object FatbeeSelection {

    /** 会员自己的线路，按订阅里的顺序 */
    private fun ownLines(): List<SavedLine> =
        FatbeeSession.subscriptionId?.let { MmkvManager.decodeServerList(it) }.orEmpty()
            .mapNotNull { id -> MmkvManager.decodeServerConfig(id)?.let { id to it } }

    fun isOwn(guid: String): Boolean = ownLines().any { it.first == guid }

    /** 选中的不是会员自己的线路：换成自己的；自己一条都没有，就清空，不留着别人的那条。只改“选中”，不删线路 */
    fun repair() {
        runCatching {
            MmkvManager.withProfiles<Unit> {
                val selected = MmkvManager.getSelectServer()
                val config = selected?.let { MmkvManager.decodeServerConfig(it) }
                if (config != null && FatbeePrefs.usesOriginalUi()) return@withProfiles
                val own = ownLines()
                when (val next = keep(selected, config, own, FatbeeSession.subscriptionId, FatbeeLineGroups::defaultAmong)) {
                    selected -> Unit
                    null -> MmkvManager.clearSelectServer()
                    else -> MmkvManager.setSelectServer(next)
                }
            }
        }.onFailure { LogUtil.w(AppConfig.TAG, "FatBee: selected line not checked", it) }
    }

    /**
     * 会员点了 [guid] 这条，[was] 是界面上那一行的内容。正好碰上线路更新，编号已经作废的，在新列表里找回同一条。
     * 返回真正选上的编号；已经下架了返回 null，选中的不变。
     */
    fun select(guid: String, was: ProfileItem?): String? = MmkvManager.withProfiles {
        val free = FatbeePrefs.usesOriginalUi() && MmkvManager.decodeServerConfig(guid) != null
        val now = if (free) guid else resolve(guid, was, ownLines()) ?: return@withProfiles null
        now.takeIf { MmkvManager.setSelectServer(it) }
    }

    /**
     * 更新线路时，新列表里选哪条（[MmkvManager.saveServerProfiles] 存新线路的同时问，中间没有空档）。
     * 不是 App 管理的那条订阅返回 null，照原版的规矩。
     */
    fun chooserFor(subscriptionId: String): ((SelectedLine, List<SavedLine>) -> String?)? {
        if (subscriptionId != FatbeeSession.subscriptionId) return null
        val originalUi = FatbeePrefs.usesOriginalUi()
        return { old, fresh -> afterUpdate(old, fresh, originalUi, FatbeeLineGroups::defaultAmong) }
    }

    // ---------- 规则（单独拿出来，方便单元测试） ----------

    /** 更新前选中的那条。[replaced]：它就在这次被换掉的列表里 */
    data class SelectedLine(val guid: String?, val config: ProfileItem?, val replaced: Boolean)

    /** 返回 null = 选中的不用动 */
    internal fun afterUpdate(old: SelectedLine, fresh: List<SavedLine>, originalUi: Boolean, default: (List<SavedLine>) -> String?): String? {
        if (old.config != null && !old.replaced && originalUi) return null       // 管理员自己加的线路
        if (old.replaced && old.config?.configType?.isGroupType() == true) return null   // 更新时留着的分组
        return pick(old.config, fresh.filterNot { FatbeeNodeFilter.isInfoNode(it.second.remarks) }, default)
    }

    /** 选中的已经是自己的就不动；自己一条线路都没有时，只清掉不是自己的 */
    internal fun keep(
        selected: String?, config: ProfileItem?, own: List<SavedLine>, subscriptionId: String?, default: (List<SavedLine>) -> String?,
    ): String? = when {
        selected != null && own.any { it.first == selected } -> selected
        own.isNotEmpty() -> pick(config, own, default)
        config != null && subscriptionId != null && config.subscriptionId == subscriptionId -> selected
        else -> null
    }

    /** 还是原来那条（改了名、换了地址也认得）；没有了（或者刚登录还没有），选过运营商的用那一组的默认线路，没选过的先用专线，没有专线才用第一条 */
    private fun pick(old: ProfileItem?, lines: List<SavedLine>, default: (List<SavedLine>) -> String?): String? =
        old?.let { find(it, lines) } ?: default(lines) ?: lines.firstOrNull()?.first

    internal fun resolve(guid: String, was: ProfileItem?, lines: List<SavedLine>): String? =
        guid.takeIf { g -> lines.any { it.first == g } } ?: was?.let { find(it, lines) }

    private fun find(line: ProfileItem, lines: List<SavedLine>): String? =
        lines.getOrNull(FatbeeLines.find(FatbeeLines.mark(line), lines.map { FatbeeLines.mark(it.second) }))?.first
}
