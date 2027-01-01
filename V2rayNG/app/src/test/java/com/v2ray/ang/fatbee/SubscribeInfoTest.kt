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

import com.google.gson.Gson
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 会员手里的流量怎么算（包月、不过期流量包）、金额写法 */
class SubscribeInfoTest {

    private val gib = 1L shl 30

    @Test
    fun subscribeShowsPackTraffic() {
        val info = XboardApi.parseSubscribe("""{"data":{"subscribe_url":"x","plan_id":21,"u":0,"d":${10 * gib},"transfer_enable":${100 * gib},"expired_at":null,
            "plan":{"name":"流量包","group_id":2},"addons":[{"id":1,"left_bytes":${70 * gib},"data_pack":true},{"id":2,"left_bytes":${20 * gib},"data_pack":false}],
            "packs":{"addon":{"price_cents":300,"unit_gb":20,"max_units":5,"expiry":"never","expires_at":null},"trial":false}}}""")
        assertEquals(70 * gib, info.packRemaining)
        assertTrue(info.packHolder)
        assertNull(info.expiredAt)
        // 有到期日的包月会员手里也可以有流量包
        assertFalse(info.copy(expiredAt = 2_000_000_000).packHolder)
        // 不会显示得比总剩余还多
        assertEquals(5 * gib, info.copy(download = 95 * gib).packRemaining)
    }

    @Test
    fun oldPanelAndOldCacheStillWork() {
        val old = XboardApi.parseSubscribe("""{"data":{"subscribe_url":"x","plan_id":1,"u":0,"d":0,"transfer_enable":10}}""")
        assertEquals(0L, old.packRemaining)
        // 1.3.0 存在手机里的信息没有 addons，还多着已经不用的补充包价格：读出来不能崩
        val saved = Gson().fromJson("""{"subscribeUrl":"x","email":"e","upload":0,"download":0,"total":10,"planId":1,
            "addon":{"priceCents":300,"unitGb":20,"maxUnits":1,"allowCoupon":true,"allowBalance":true,"foreignCents":{}}}""", SubscribeInfo::class.java)
        assertEquals(0L, saved.packRemaining)
        assertFalse(saved.packHolder)
        val again = Gson().fromJson(Gson().toJson(old.copy(total = 10, addons = listOf(AddonRecord(4, true)))), SubscribeInfo::class.java)
        assertEquals(4L, again.packRemaining)
    }

    @Test
    fun moneyFormat() {
        assertEquals("¥13.88", Money.format(1388, "CNY"))
        assertEquals("C$3.99", Money.format(399, "CAD"))
        assertEquals("C$0.05", Money.format(5, "CAD"))
        assertEquals("−¥1.00", Money.format(-100, "CNY"))
        assertEquals("JP¥500", Money.format(50000, "JPY"))
    }
}
