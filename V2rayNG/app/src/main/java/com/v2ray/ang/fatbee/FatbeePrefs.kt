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

import android.os.SystemClock
import com.tencent.mmkv.MMKV
import com.v2ray.ang.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest

/** 这部手机上的 FatBeeCloud 设置（跟账号无关） */
object FatbeePrefs {
    private const val KEY_ADMIN = "admin_unlocked"
    private const val KEY_ORIGINAL_UI = "original_ui"
    private const val KEY_CONNECTED_AT = "connected_at"
    private const val KEY_AUTO_PICK = "auto_pick_pending"
    private const val KEY_CANCELLED_AT = "connect_cancelled_at"
    private const val KEY_LET_THROUGH_AT = "let_through_at"
    private const val CANCEL_VALID_MS = 30_000L

    /**
     * 管理员暗号的 SHA-256 指纹：编译时从 gradle 属性 fatbeeAdminCodeSha256 传入（正式版放在 GitHub Secrets），
     * 代码和仓库里都没有。暗号原文只有站长知道；留空就不启用管理员模式。
     */
    private val ADMIN_CODE_SHA256: String get() = BuildConfig.FATBEE_ADMIN_CODE_SHA256.trim().lowercase()

    private val kv by lazy { MMKV.mmkvWithID("fatbee_prefs", MMKV.MULTI_PROCESS_MODE) }

    private val _admin by lazy { MutableStateFlow(kv.decodeBool(KEY_ADMIN, false)) }
    val adminUnlocked: StateFlow<Boolean> get() = _admin.asStateFlow()

    private val _originalUi by lazy { MutableStateFlow(kv.decodeBool(KEY_ORIGINAL_UI, false) && kv.decodeBool(KEY_ADMIN, false)) }
    /** 管理员可以切回原版 v2rayNG 界面 */
    val originalUi: StateFlow<Boolean> get() = _originalUi.asStateFlow()
    /** 现在是不是原版界面，从存储里现读（后台更新线路、VPN 服务都在别的进程里） */
    fun usesOriginalUi(): Boolean = kv.decodeBool(KEY_ORIGINAL_UI, false) && kv.decodeBool(KEY_ADMIN, false)
    fun setOriginalUi(on: Boolean) {
        val value = on && _admin.value
        kv.encode(KEY_ORIGINAL_UI, value)
        _originalUi.value = value
    }

    /** 输入的是管理员暗号就切换管理员模式，返回切换后的状态；不是暗号返回 null */
    fun tryAdminCode(input: String): Boolean? {
        if (!isAdminCode(input)) return null
        val now = !_admin.value
        kv.encode(KEY_ADMIN, now)
        _admin.value = now
        if (!now) setOriginalUi(false)
        return now
    }

    internal fun isAdminCode(input: String): Boolean {
        val t = input.trim()
        if (t.length < 6 || ADMIN_CODE_SHA256.length != 64) return false
        val hex = MessageDigest.getInstance("SHA-256").digest(t.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return hex == ADMIN_CODE_SHA256
    }

    /** 本次连接开始的时间（用来显示“已连接 00:12:36”） */
    var connectedAt: Long
        get() = kv.decodeLong(KEY_CONNECTED_AT, 0L)
        set(value) {
            kv.encode(KEY_CONNECTED_AT, value)
        }

    /** 刚登录，还没替会员自动选过最快的线路（选过一次就不再自动换） */
    var autoPickPending: Boolean
        get() = kv.decodeBool(KEY_AUTO_PICK, false)
        set(value) {
            kv.encode(KEY_AUTO_PICK, value)
        }

    /** “正在连接…”时点了取消：界面记，VPN 服务那边看（两个进程）。只管刚才那一次，过了一会儿就不算，免得挡住以后系统自己拉起来的连接 */
    fun cancelConnecting() {
        kv.encode(KEY_CANCELLED_AT, SystemClock.elapsedRealtime())
    }

    fun newConnecting() = kv.removeValueForKey(KEY_CANCELLED_AT)

    fun connectingCancelled(): Boolean = isJustCancelled(kv.decodeLong(KEY_CANCELLED_AT, 0L), SystemClock.elapsedRealtime())

    /** 时间都是开机以来的毫秒；重启过手机的，记的时间会比现在晚，不算 */
    internal fun isJustCancelled(at: Long, now: Long): Boolean = at > 0L && now - at in 0 until CANCEL_VALID_MS

    /** 手上的信息说不能用、又问不到面板，放行去连（见 FatbeeGate）。界面和 VPN 服务两个进程都看；只管这一次连接，面板一有回音就作废 */
    fun markLetThrough() {
        kv.encode(KEY_LET_THROUGH_AT, SystemClock.elapsedRealtime())
    }

    fun clearLetThrough() = kv.removeValueForKey(KEY_LET_THROUGH_AT)

    fun letThrough(): Boolean = isJustCancelled(kv.decodeLong(KEY_LET_THROUGH_AT, 0L), SystemClock.elapsedRealtime())

    /** 试用会员能看到、但不能选的线路（每次同步时更新；不是试用就是空的） */
    val lockedServers = MutableStateFlow<List<LockedServer>>(emptyList())

    /** 本次打开 App 是否已经跟面板同步过一次（同步会刷新节点列表，自动测速要等它完成） */
    val syncDone = MutableStateFlow(false)
}
