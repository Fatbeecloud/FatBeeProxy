package com.v2ray.ang.ui.main

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** VPN 服务被系统杀掉以后，界面不能一直显示“已连接” */
class ServiceWatchTest {
    private fun run(steps: suspend ServiceWatch.() -> Unit): Int = runBlocking {
        var gone = 0
        val scope = CoroutineScope(coroutineContext)
        ServiceWatch(scope) { gone++ }.steps()
        delay(400)
        gone
    }

    @Test
    fun noAnswerMeansGone() {
        assertEquals(1, run { expect(100) })
        assertEquals(1, run { expect(100, stop = true) })
        // 无关的消息不算回音
        assertEquals(1, run { expect(100); heard(MainServiceEvent.LineChanged) })
        // 连着问两次，只判一次
        assertEquals(1, run { expect(100); expect(100) })
    }

    @Test
    fun anAnswerSettlesIt() {
        assertEquals(0, run { expect(100); heard(MainServiceEvent.StateRunning) })
        assertEquals(0, run { expect(100); heard(MainServiceEvent.StateNotRunning) })
        assertEquals(0, run { expect(100, stop = true); heard(MainServiceEvent.StateStopSuccess) })
    }

    /** 点了断开，“还连着”不算回音，回前台问的那一次也不能把它顶掉 */
    @Test
    fun stillRunningDoesNotCancelAStop() {
        assertEquals(1, run { expect(100, stop = true); heard(MainServiceEvent.StateRunning) })
        assertEquals(1, run { expect(100, stop = true); expect(60_000) })
    }
}
