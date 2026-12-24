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

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 线路断了自动换：先重连原线路，仍不通才换，不来回跳，会员一动手就停 */
class FailoverRunnerTest {

    /** 假的手机：哪些线路通、测出来多少毫秒都由测试摆 */
    private class Fake : FailoverHost {
        var clock = 1_000_000_000L
        var on = true
        var checkable = true
        var current: String? = "a"
        var running = "a"
        val good = mutableSetOf("b", "c")
        var delays = mapOf("b" to 200L, "c" to 100L, "d" to -1L)
        var group = emptyList<String>()
        var byGroup = false
        val past = mutableListOf<Long>()
        var back = 0L
        var coreStarts = true
        var gaveUp = false
        val log = mutableListOf<String>()
        var onMeasure: () -> Unit = {}
        var onReconnect: () -> Unit = {}

        override fun now() = clock
        override fun wallClock() = clock
        override suspend fun sleep(ms: Long) { clock += ms }
        override fun isOn() = on
        override fun canCheck() = checkable
        override suspend fun probe() = if (running in good) Probe.OK else Probe.FAIL
        override suspend fun reconnect(): Boolean {
            log += "连$current"
            if (coreStarts) running = current.orEmpty()
            onReconnect()
            return coreStarts
        }
        override fun giveUp() { gaveUp = true }
        override fun selected() = current
        override fun select(guid: String) { current = guid }
        override fun lines() = listOf("a", "b", "c", "d")
        override fun preferred() = group
        override fun byGroup() = byGroup
        override suspend fun measure(guids: List<String>): Map<String, Long> {
            log += "测" + guids.joinToString("")
            onMeasure()
            return delays
        }
        override fun history() = past.toList()
        override fun backAt() = back
        override fun switched(from: String, to: String) {
            past += clock
            log += "$from→$to"
        }
    }

    private fun Fake.steps(n: Int): List<String?> = runBlocking { FailoverRunner(this@steps).let { r -> List(n) { r.step() } } }

    @Test
    fun staysOnTheNewLineForAWhileAfterSwitching() {
        val min = 60_000L
        val now = 100 * min
        fun away(switchedAt: Long, since: Long) = FailoverRunner.staysAway(switchedAt, since, now)
        assertTrue(away(now - min, 10 * min), "默认线路刚断过：重新连接先不连回去")
        assertFalse(away(now - 30 * min, 10 * min), "过了半小时，又用默认线路")
        assertFalse(away(now - min, now - 1), "换线之后会员重新选了运营商，或点了“换回去”")
        assertFalse(away(0L, 10 * min), "没自动换过")
        assertFalse(away(now + min, 10 * min), "手机时间往回调过，不当真")
    }

    @Test
    fun switchesToFastestAfterTwoFailures() {
        val f = Fake()
        assertEquals(listOf(null, "c"), f.steps(2), "第一次不通先不动")
        assertEquals(listOf("连a", "测bcd", "连c", "a→c"), f.log, "先重连原线路，再测别的，换到最快的")
        assertEquals("c", f.current)
    }

    @Test
    fun reconnectingIsEnough() {
        val f = Fake()
        f.onReconnect = { f.good += "a" }
        assertEquals(listOf(null, null), f.steps(2))
        assertEquals(listOf("连a"), f.log, "重连后通了就不换")
        assertEquals("a", f.current)
    }

    @Test
    fun pickedGroupFirst() {
        val f = Fake().apply { group = listOf("b") }
        assertEquals("b", f.steps(2).last(), "b 慢一点，但在会员选的组里")
        assertEquals(listOf("b", "c"), FailoverRunner.rank(mapOf("b" to 200L, "c" to 100L, "d" to -1L), listOf("b")))
        assertEquals(listOf("1", "2", "9"), FailoverRunner.rank(mapOf("1" to 1L, "2" to 2L, "3" to 3L, "9" to 9L), listOf("1", "2", "3")), "组里再多也留一个名额给组外的")
        assertEquals(listOf("1", "2", "3"), FailoverRunner.rank(mapOf("1" to 1L, "2" to 2L, "3" to 3L), listOf("1", "2", "3")))
        assertEquals(listOf("3", "1", "9"), FailoverRunner.rank(mapOf("1" to 1L, "2" to -1L, "3" to 3L, "9" to 2L), listOf("3", "2", "1")), "组里按站长填的优先级，不按快慢；不通的跳过")
    }

    private fun Fake.connect(): String? = runBlocking { FailoverRunner(this@connect).afterConnect() }

    @Test
    fun nextInGroupWhenDefaultLineIsDead() {
        // 开关关着也算：线路是按会员选的运营商定的
        val f = Fake().apply { on = false; byGroup = true; group = listOf("a", "d", "b", "c") }
        assertEquals("b", f.connect(), "d 测不通跳过；c 更快，但站长把 b 排在前面")
        assertEquals(listOf("测adbc", "连b", "a→b"), f.log)

        val last = Fake().apply { byGroup = true; group = listOf("a", "b", "c"); good -= "b" }
        assertEquals("c", last.connect(), "b 测得通、连过去却不通：再下一条")
    }

    @Test
    fun defaultLineStaysWhenItShould() {
        fun fake(change: Fake.() -> Unit) = Fake().apply { byGroup = true; group = listOf("a", "b", "c") }.apply(change)
        val own = fake { byGroup = false }
        assertNull(own.connect())
        assertTrue(own.log.isEmpty(), "会员自己挑的线路：不替他换")
        val fine = fake { good += "a" }
        assertNull(fine.connect())
        assertTrue(fine.log.isEmpty(), "通的：不测别的，不多花流量")
        assertNull(fake { delays = mapOf("a" to 90L, "b" to 80L) }.connect(), "只是刚连上慢了一下")
        assertNull(fake { delays = emptyMap() }.connect(), "都不通：多半是手机的网络，不折腾")
        val alone = fake { group = listOf("a") }
        assertNull(alone.connect())
        assertTrue(alone.log.isEmpty(), "组里没有别的线路")
        assertNull(fake { back = clock - 60_000 }.connect(), "会员刚点了“换回去”")
        val moved = fake { onMeasure = { current = "d" } }
        assertNull(moved.connect())
        assertEquals("d", moved.current, "测的时候会员自己选了别的：不动")
        val dead = fake { good.clear() }
        assertNull(dead.connect())
        assertEquals("a", dead.current, "一条都连不通：回到第一条")
        assertFalse(dead.gaveUp)
    }

    @Test
    fun nextOneWhenFastestDoesNotWork() {
        val f = Fake().apply { good -= "c" }
        assertEquals("b", f.steps(2).last())
        assertEquals(listOf("连a", "测bcd", "连c", "连b", "a→b"), f.log)
    }

    @Test
    fun backToOriginalWhenNothingWorks() {
        val f = Fake().apply { good.clear() }
        assertNull(f.steps(2).last())
        assertEquals("a", f.current, "都不行就回到会员原来选的那条")
        assertEquals("a", f.running)
        assertFalse(f.gaveUp)
        f.log.clear()
        // 接着 5 分钟里不再折腾
        val r = FailoverRunner(f)
        runBlocking { repeat(2) { r.step() }; f.log.clear(); repeat(5) { r.step() } }
        assertTrue(f.log.isEmpty())
    }

    @Test
    fun doesNotJumpBackAndForth() {
        val now = 1_000_000_000L
        val minute = 60_000L
        assertTrue(FailoverRunner.maySwitch(emptyList(), 0, now))
        assertFalse(FailoverRunner.maySwitch(listOf(now - 4 * minute), 0, now), "5 分钟内换过")
        assertTrue(FailoverRunner.maySwitch(listOf(now - 6 * minute), 0, now))
        assertFalse(FailoverRunner.maySwitch(listOf(now - 50 * minute, now - 30 * minute, now - 10 * minute), 0, now), "1 小时里换过 3 次")
        assertTrue(FailoverRunner.maySwitch(listOf(now - 61 * minute, now - 30 * minute, now - 10 * minute), 0, now))
        assertFalse(FailoverRunner.maySwitch(emptyList(), now - 29 * minute, now), "会员刚点了换回去")
        assertTrue(FailoverRunner.maySwitch(emptyList(), now - 31 * minute, now))
        assertTrue(FailoverRunner.maySwitch(listOf(now + minute), now + minute, now), "手机时间往回调过")

        val f = Fake().apply { back = clock - 1 }
        assertNull(f.steps(2).last())
        assertEquals(listOf("连a"), f.log, "只重连，不换")
    }

    @Test
    fun memberChoiceWins() {
        val picked = Fake()
        picked.onMeasure = { picked.current = "d" }
        assertNull(picked.steps(2).last())
        assertEquals("d", picked.current, "测的时候会员自己选了别的：不动")

        val off = Fake()
        off.onMeasure = { off.on = false }
        assertNull(off.steps(2).last())
        assertEquals("a", off.current, "测的时候关了开关：不换")
    }

    @Test
    fun offOrNoNetworkDoesNothing() {
        val off = Fake().apply { on = false }
        off.steps(4)
        assertTrue(off.log.isEmpty())
        val noNetwork = Fake().apply { checkable = false }
        noNetwork.steps(4)
        assertTrue(noNetwork.log.isEmpty(), "手机自己没网、屏幕关着：不换")
    }

    @Test
    fun disconnectsWhenCoreCannotStart() {
        val f = Fake().apply { coreStarts = false }
        assertNull(f.steps(2).last())
        assertTrue(f.gaveUp, "起不来就干净地断开，不留一个连着却没网的状态")
        assertEquals("a", f.current)
    }

    @Test
    fun abandonGivesLineBack() {
        val f = Fake().apply { good.clear() }
        val r = FailoverRunner(f)
        // 正在试 c 的时候会员断开了：马上还成原来的线路
        f.onReconnect = { if (f.current == "c") { r.abandon(); assertEquals("a", f.current) } }
        runBlocking { repeat(2) { r.step() } }
        assertEquals("a", f.current)
    }
}
