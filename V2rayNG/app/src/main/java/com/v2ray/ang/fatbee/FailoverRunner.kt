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

/** 自动换线要用到的外界能力。单独列出来，换成假的就能在电脑上测规矩（见 FailoverRunnerTest） */
interface FailoverHost {
    /** 手机开机以来的毫秒（改手机时间不影响） */
    fun now(): Long
    suspend fun sleep(ms: Long)
    /** 开关开着，而且后台没关掉这个功能 */
    fun isOn(): Boolean
    /** 现在适不适合查：屏幕亮着、手机自己有网（Wi-Fi 或流量）、没在重连 */
    fun canCheck(): Boolean
    /** 用正在连的线路真的访问一次。会员已经断开的话，这里直接被取消，不会往下走 */
    suspend fun probe(): Probe
    /** 原地重连现在选中的线路（VPN 不断开）。返回成功没有 */
    suspend fun reconnect(): Boolean
    /** 怎么都连不上：干净地断开，告诉会员 */
    fun giveUp()
    /** 现在选中的线路 */
    fun selected(): String?
    fun select(guid: String)
    /** 会员套餐里的全部线路 */
    fun lines(): List<String>
    /** 会员在“推荐线路”里选的那一组有哪些线路，按站长填的优先级；没选过、没有分组就是空的 */
    fun preferred(): List<String>
    /** 现在这条是按会员选的运营商定的，不是他自己挑的 */
    fun byGroup(): Boolean
    /** 一起测这几条线路，返回毫秒；不通的是负数 */
    suspend fun measure(guids: List<String>): Map<String, Long>
    /** 最近几次自动换线是什么时候（[wallClock] 的时间，重连、重开 App 都不会清零） */
    fun history(): List<Long>
    /** 会员上次点“换回去”是什么时候，没点过是 0 */
    fun backAt(): Long
    fun wallClock(): Long
    /** 换好了：记下来、告诉会员 */
    fun switched(from: String, to: String)
}

enum class Probe { OK, FAIL, SKIP }

/**
 * 当前线路断了自动换到下一条能用的。规矩：
 * 1. 平时 60 秒查一次；查不通 10 秒后再查，连着 2 次都不通才算断。屏幕关着、手机自己没网时不查。
 * 2. 先原地重连原来的线路，重连后通了就不换。
 * 3. 仍不通，才去测会员套餐里的其他线路，先按优先级用会员选的推荐组里测得通的，再挑其他快的；换过去还要真的通了才算数，不通再试下一条（最多 3 条）。
 *    一条都不行就回到原来的线路（多半是手机的网络有问题）。
 * 4. 不来回跳：两次自动换线至少隔 5 分钟，1 小时最多 3 次；会员点了“换回去”，30 分钟内不再自动换。
 *    这一轮没换成的，5 分钟后再试。
 * 5. 测的时候会员自己换了线路、断开了，马上停手，听会员的。
 *
 * 开关管的是上面这些。另有一条不看开关：会员选了运营商，线路是替他定的，刚连上就发现不通，就用这一组的下一条（见 [afterConnect]）。
 */
class FailoverRunner(private val host: FailoverHost) {

    private var fails = 0
    private var quietUntil = 0L

    /** 正在试的线路，和试之前的那条。没在试就是 null */
    private var trial: Pair<String, String>? = null

    /**
     * 没换成：把选中的线路还给原来那条（会员自己又选了别的就不动）。
     * 试到一半会员断开时，服务会直接叫这个，不等正在进行的那次测试结束，免得会员马上再连时用错线路。
     */
    @Synchronized
    fun abandon() {
        val (trying, original) = trial ?: return
        trial = null
        if (host.selected() == trying) host.select(original)
    }

    @Synchronized
    private fun tryLine(guid: String, original: String) {
        trial = guid to original
        host.select(guid)
    }

    @Synchronized
    private fun keep() {
        trial = null
    }

    suspend fun run() {
        afterConnect()
        while (true) {
            host.sleep(if (fails > 0) RETRY_MS else CHECK_MS)
            step()
        }
    }

    /**
     * 刚连上时看一眼：按运营商定的线路要是连不上，就用这一组里测得通的下一条，按站长填的优先级。只在组里换，组里都不通就不动。
     * 原来那条也一起测：它测得通（只是刚连上慢了一下），或者都不通（多半是手机的网络有问题），都不换。
     */
    internal suspend fun afterConnect(): String? {
        if (!host.byGroup()) return null
        do {
            host.sleep(START_MS)
            while (!host.canCheck()) host.sleep(RETRY_MS)
            val result = host.probe()
            if (result == Probe.OK) return null
        } while (result == Probe.SKIP)
        val original = host.selected() ?: return null
        val group = host.preferred()
        if (group.none { it != original } || !maySwitch(emptyList(), host.backAt(), host.wallClock())) return null
        val delays = host.measure(group)
        fun works(guid: String) = (delays[guid] ?: -1L) > 0
        if (works(original) || !host.canCheck() || host.selected() != original) return null
        return tryInOrder(original, group.filter { it != original && works(it) }.take(MAX_TRIES))
    }

    /** 查一次，该换就换。返回换到了哪条（没换是 null） */
    internal suspend fun step(): String? {
        if (!host.isOn() || !host.canCheck()) {
            fails = 0
            return null
        }
        when (host.probe()) {
            Probe.OK -> {
                fails = 0
                quietUntil = 0L
                return null
            }
            Probe.SKIP -> return null
            Probe.FAIL -> fails++
        }
        if (fails < FAILS_BEFORE_ACTION || host.now() < quietUntil) return null
        val switched = recover()
        fails = 0
        if (switched == null) quietUntil = host.now() + GIVE_UP_MS
        return switched
    }

    /** 线路断了：先重连原线路，不行再换。返回换到了哪条 */
    private suspend fun recover(): String? {
        val original = host.selected() ?: return null
        if (!reconnectOrGiveUp()) return null
        host.sleep(SETTLE_MS)
        if (host.probe() != Probe.FAIL) return null
        if (!maySwitch(host.history(), host.backAt(), host.wallClock())) return null

        val others = host.lines().filter { it != original }
        if (others.isEmpty()) return null
        val ranked = rank(host.measure(others), host.preferred())
        // 测别的线路要十几秒：这段时间里开关关了、会员自己换了线路、原线路好了，都不换
        if (ranked.isEmpty() || !host.isOn() || !host.canCheck() || host.selected() != original) return null
        if (host.probe() != Probe.FAIL) return null
        return tryInOrder(original, ranked)
    }

    /** 一条条换过去试，真的通了才算；都不行就回到原来的线路。返回换到了哪条 */
    private suspend fun tryInOrder(original: String, ranked: List<String>): String? {
        if (ranked.isEmpty()) return null
        var trying: String? = null
        try {
            for (guid in ranked) {
                if (host.selected() != (trying ?: original)) return null   // 会员自己换了
                trying = guid
                tryLine(guid, original)
                if (!host.reconnect()) continue
                host.sleep(SETTLE_MS)
                if (host.probe() == Probe.OK && host.selected() == guid) {
                    keep()
                    host.switched(original, guid)
                    return guid
                }
            }
        } finally {
            abandon()
        }
        if (host.selected() == original) reconnectOrGiveUp()
        return null
    }

    /** 原来能用的线路，重连失败多半是一时的（正好在切换网络），多试两次；还不行就断开，不留一个连着却没网的状态 */
    private suspend fun reconnectOrGiveUp(): Boolean {
        repeat(RECONNECT_TRIES) {
            if (host.reconnect()) return true
            host.sleep(SETTLE_MS)
        }
        host.giveUp()
        return false
    }

    companion object {
        const val CHECK_MS = 60_000L
        const val RETRY_MS = 10_000L
        const val SETTLE_MS = 2_000L
        const val START_MS = 3_000L
        const val FAILS_BEFORE_ACTION = 2
        const val MAX_TRIES = 3
        const val RECONNECT_TRIES = 3
        const val GIVE_UP_MS = 5 * 60_000L
        const val MIN_GAP_MS = 5 * 60_000L
        const val WINDOW_MS = 60 * 60_000L
        const val MAX_IN_WINDOW = 3
        const val BACK_PAUSE_MS = 30 * 60_000L
        const val AWAY_MS = 30 * 60_000L

        /** 会不会换得太勤。时间比现在还晚的记录（会员往回调过手机时间）不算 */
        internal fun maySwitch(history: List<Long>, backAt: Long, now: Long): Boolean {
            if (backAt in 1..now && now - backAt < BACK_PAUSE_MS) return false
            val recent = history.filter { it <= now && now - it < WINDOW_MS }
            if (recent.size >= MAX_IN_WINDOW) return false
            return recent.none { now - it < MIN_GAP_MS }
        }

        /** 自动换走之后多久内，重新连接还用换到的那条。[since] 是会员后来自己做主的时间（选运营商、点“换回去”），在那之前换的不算 */
        internal fun staysAway(switchedAt: Long, since: Long, now: Long): Boolean =
            switchedAt > since && now - switchedAt in 0 until AWAY_MS

        /** 要试的线路，最多 [MAX_TRIES] 条：测通的里面，推荐组里的按优先级在前，再是其他快的。留一个名额给组外的，免得整组都不行时没得换 */
        internal fun rank(delays: Map<String, Long>, preferred: List<String> = emptyList()): List<String> {
            val fast = delays.filter { it.value > 0 }.entries.sortedBy { it.value }.map { it.key }
            val inGroup = preferred.filter { it in fast }
            val others = fast - inGroup.toSet()
            val first = inGroup.take(MAX_TRIES - 1)
            return (first + others + inGroup.drop(first.size)).take(MAX_TRIES)
        }
    }
}
