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

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 同步每一步都要等网络，会员可能就在这时候退出登录、换了账号 */
class FatbeeSyncTest {

    private fun info(name: String) = SubscribeInfo("https://$name.invalid", name, name, 0, 0, 100, null, null)

    /** 假的面板和存储。[during]：走到某一步、等网络的时候发生了什么 */
    private class Phone(var account: String?, val during: Map<String, Phone.() -> Unit> = emptyMap()) : SyncHost {
        var info: SubscribeInfo? = null
        var notices: String? = null
        /** 订阅编号 → 线路；退出登录会删掉 */
        val subs = mutableMapOf<String, String>()
        var finished = false
        var rejected = false

        fun logout() {
            account = null
            info = null
            notices = null
            subs.clear()
        }

        fun switchTo(name: String) {
            logout()
            account = name
        }

        private fun wait(step: String) {
            during[step]?.invoke(this)
        }

        override fun auth() = account
        override fun ifStill(auth: String, save: () -> Unit): Boolean = (account == auth).also { if (it) save() }
        override fun subscribe(auth: String): SubscribeInfo {
            wait("subscribe")
            if (rejected) throw XboardException("expired", 403)
            return SubscribeInfo("https://$auth.invalid", auth, auth, 0, 0, 100, null, null)
        }
        override fun expire() {
            account = null
        }
        override fun saveInfo(info: SubscribeInfo) {
            this.info = info
        }
        override fun extras(auth: String, info: SubscribeInfo) {
            wait("extras")
            ifStill(auth) { notices = auth }
        }
        override fun prepare(url: String): String = "sub-$account".also { subs[it] = "" }
        override fun updateLines(subId: String): Int {
            wait("lines")
            if (subId !in subs) return 0
            subs[subId] = "$subId 的线路"
            return 3
        }
        override fun finish(subId: String) {
            finished = true
        }
    }

    private fun at(step: String, what: Phone.() -> Unit): Map<String, Phone.() -> Unit> = mapOf(step to what)

    @Test
    fun normalSync() {
        val phone = Phone("甲")
        assertEquals(3, (FatbeeSync.sync(phone) as FatbeeSync.Result.Ok).nodeCount)
        assertEquals("甲", phone.info?.email)
        assertEquals(mapOf("sub-甲" to "sub-甲 的线路"), phone.subs)
        assertTrue(phone.finished)
    }

    /** 不管在哪一步退出，旧账号的套餐、线路都不会再冒出来 */
    @Test
    fun logoutWhileSyncingLeavesNothing() {
        listOf("subscribe", "extras", "lines").forEach { step ->
            val phone = Phone("甲", at(step) { logout() })
            assertTrue(FatbeeSync.sync(phone) is FatbeeSync.Result.Failed, step)
            assertNull(phone.info, step)
            assertNull(phone.notices, step)
            assertTrue(phone.subs.isEmpty(), step)
            assertFalse(phone.finished, step)
        }
    }

    /** 马上换了另一个账号：旧账号的东西不会写到新账号名下 */
    @Test
    fun switchingAccountWhileSyncing() {
        listOf("subscribe", "extras", "lines").forEach { step ->
            val phone = Phone("甲", at(step) { switchTo("乙"); saveInfo(info("乙")); subs["sub-乙"] = "乙的线路" })
            assertTrue(FatbeeSync.sync(phone) is FatbeeSync.Result.Failed, step)
            assertEquals("乙", phone.account, step)
            assertEquals("乙", phone.info?.email, step)
            assertNull(phone.notices, step)
            assertEquals(mapOf("sub-乙" to "乙的线路"), phone.subs, step)
        }
    }

    /** 旧账号的通行证失效，不能把刚登录的新账号踢下去 */
    @Test
    fun oldTokenRejectedAfterSwitching() {
        val phone = Phone("甲", at("subscribe") { switchTo("乙"); rejected = true })
        assertTrue(FatbeeSync.sync(phone) is FatbeeSync.Result.Failed)
        assertEquals("乙", phone.account)

        val same = Phone("甲", at("subscribe") { rejected = true })
        assertEquals(FatbeeSync.Result.SessionExpired, FatbeeSync.sync(same))
        assertNull(same.account)
        assertEquals(FatbeeSync.Result.SessionExpired, FatbeeSync.sync(same))
    }

    /** 登录过期后重新登录：同一个账号留着线路，换了账号先清掉 */
    @Test
    fun otherAccountAfterExpiry() {
        assertFalse(FatbeeSync.isOtherAccount("demo@example.com", " Demo@example.com "))
        assertFalse(FatbeeSync.isOtherAccount("demo", AccountName.toLogin("demo")))
        assertTrue(FatbeeSync.isOtherAccount("demo@example.com", "demo2@example.com"))
    }

    /** 回到前台：10 分钟以内不重复同步；上次没成功的马上再试 */
    @Test
    fun syncAgainAfterTenMinutes() {
        val at = 5_000L
        assertFalse(FatbeeSync.isStale(at, at + 10 * 60_000L - 1))
        assertTrue(FatbeeSync.isStale(at, at + 10 * 60_000L))
        assertTrue(FatbeeSync.isStale(0L, at))
        // 离开过 App 又回来：30 秒内同步成功过就不用；正显示到期、用完、被封的每次都同步
        fun back(after: Long, blocked: Boolean = false, syncedAt: Long = at) = FatbeeSync.shouldSync(returned = true, blocked = blocked, syncedAt = syncedAt, now = at + after)
        assertFalse(back(29_999))
        assertTrue(back(30_000))
        assertTrue(back(1, blocked = true))
        assertTrue(back(1, syncedAt = 0L), "还没成功过")
        assertFalse(FatbeeSync.shouldSync(returned = false, blocked = true, syncedAt = at, now = at + 60_000), "在 App 里走动不算")
    }
}
