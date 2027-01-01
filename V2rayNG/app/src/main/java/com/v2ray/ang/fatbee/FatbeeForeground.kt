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

import android.app.Activity
import android.app.Application
import android.os.Bundle

/**
 * 会员是不是离开过 App（去了浏览器、桌面、别的软件）又回来。在 App 自己的几个页面之间走动不算。
 * 主界面回到最前面时问一次：离开过就跟面板同步一次，在官网买的套餐和流量马上出来。
 */
object FatbeeForeground : Application.ActivityLifecycleCallbacks {
    private var started = 0
    private var left = false

    fun watch(app: Application) = app.registerActivityLifecycleCallbacks(this)

    /** 问完就清掉 */
    fun takeReturned(): Boolean = left.also { left = false }

    override fun onActivityStarted(activity: Activity) {
        started++
    }

    override fun onActivityStopped(activity: Activity) {
        started--
        // 转屏、换语言是同一个页面重开，不算离开
        if (started <= 0 && !activity.isChangingConfigurations) left = true
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}
