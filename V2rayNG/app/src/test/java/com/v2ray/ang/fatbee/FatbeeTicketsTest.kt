/*
 * FatBeeProxy — Copyright (C) 2026 FatBeeCloud
 * https://github.com/Fatbeecloud/FatBeeProxy
 *
 * This file is part of FatBeeProxy, which is based on v2rayNG (https://github.com/2dust/v2rayNG).
 * Licensed under the GNU General Public License v3.0 with additional terms under Section 7
 * (see LICENSE and ADDITIONAL_TERMS.md).
 */
package com.v2ray.ang.fatbee

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FatbeeTicketsTest {

    private fun t(id: Long, status: Int, reply: Int, updated: Long) = Ticket(id, "s$id", status, reply, 1, updated)

    @Test
    fun listIsParsed() {
        val list = PanelTickets.parseList(
            """{"status":"success","data":[
               {"id":7,"level":1,"reply_status":1,"status":0,"subject":"线路慢","message":null,"created_at":100,"updated_at":200},
               {"id":5,"level":1,"reply_status":0,"status":1,"subject":"旧的","message":null,"created_at":10,"updated_at":20}]}"""
        )
        assertEquals(2, list.size)
        assertEquals("线路慢", list[0].subject)
        assertTrue(list[0].replied)
        assertFalse(list[0].closed)
        assertTrue(list[1].closed)
        assertFalse(list[1].replied)
        assertEquals(200L, list[0].updatedAt)
    }

    @Test
    fun detailTellsMemberFromSupport() {
        val d = PanelTickets.parseDetail(
            """{"status":"success","data":{"id":7,"reply_status":1,"status":0,"subject":"线路慢","created_at":100,"updated_at":200,
               "message":[{"id":1,"ticket_id":7,"is_me":true,"message":"晚上慢","created_at":100},
                          {"id":2,"ticket_id":7,"is_me":0,"message":"收到","created_at":150},
                          {"id":3,"ticket_id":7,"is_me":1,"message":"好的","created_at":160}]}}"""
        )
        assertEquals(listOf(true, false, true), d.messages.map { it.mine })
        assertEquals("收到", d.messages[1].text)
    }

    @Test
    fun emptyOrOddListGivesNothing() {
        assertEquals(0, PanelTickets.parseList("""{"status":"success","data":[]}""").size)
        assertEquals(0, PanelTickets.parseList("""{"data":null}""").size)
    }

    @Test
    fun repliedAndNewerThanSeenIsUnread() {
        val list = listOf(t(1, 0, 1, 200), t(2, 0, 0, 300), t(3, 0, 1, 50))
        assertEquals(setOf(1L), TicketLogic.unread(list, mapOf(1L to 100L, 3L to 50L)))
        // 没看过的、已回复的，算未读
        assertEquals(setOf(1L, 3L), TicketLogic.unread(list, emptyMap()))
        // 等待回复的不算
        assertFalse(2L in TicketLogic.unread(list, emptyMap()))
    }

    @Test
    fun openingMarksItRead() {
        val list = listOf(t(1, 0, 1, 200))
        val seen = mapOf(1L to 200L)
        assertEquals(emptySet<Long>(), TicketLogic.unread(list, seen))
        // 客服后来又回了一句：又变成未读
        assertEquals(setOf(1L), TicketLogic.unread(listOf(t(1, 0, 1, 260)), seen))
    }

    @Test
    fun firstCheckIgnoresOldClosedTickets() {
        val list = listOf(t(1, 1, 1, 200), t(2, 0, 1, 300))
        val seen = TicketLogic.firstSeen(list)
        assertEquals(mapOf(1L to 200L), seen)
        assertEquals(setOf(2L), TicketLogic.unread(list, seen))
    }

    @Test
    fun seenRecordSurvivesSaving() {
        val seen = mapOf(1L to 200L, 22L to 1765432100L)
        assertEquals(seen, TicketLogic.decode(TicketLogic.encode(seen)))
        assertEquals(emptyMap<Long, Long>(), TicketLogic.decode(""))
        assertEquals(mapOf(3L to 4L), TicketLogic.decode("x:1,3:4,:5,6"))
    }

    @Test
    fun oneOpenTicketBlocksNew() {
        assertTrue(TicketLogic.hasOpen(listOf(t(1, 1, 1, 1), t(2, 0, 0, 2))))
        assertFalse(TicketLogic.hasOpen(listOf(t(1, 1, 1, 1))))
        assertFalse(TicketLogic.hasOpen(emptyList()))
    }

    @Test
    fun closingATicketIsNotANewReply() {
        // 工单 1：客服在 100 回复，会员在 100 看过；后来工单结束，更新时间变成 200（状态仍是“已回复”）
        val closed = Ticket(1, "s", 1, 1, 10, 200)
        val seen = mapOf(1L to 100L)
        // 光看列表像未读，所以要去看详情
        assertEquals(listOf(closed), TicketLogic.doubtful(listOf(closed), seen))
        // 详情里最后一句客服的话是 100：只是结束了，不算新回复
        val same = closed.copy(messages = listOf(TicketMessage(1, true, "q", 90), TicketMessage(2, false, "a", 100)))
        assertTrue(TicketLogic.onlyClosed(same, 100))
        // 客服在 150 又回了一句再结束：是真的新回复
        val more = closed.copy(messages = same.messages + TicketMessage(3, false, "b", 150))
        assertFalse(TicketLogic.onlyClosed(more, 100))
        // 没打开看过的、还开着的工单：不用核，直接算未读
        assertEquals(emptyList<Ticket>(), TicketLogic.doubtful(listOf(closed), emptyMap()))
        assertEquals(emptyList<Ticket>(), TicketLogic.doubtful(listOf(Ticket(2, "s", 0, 1, 10, 200)), mapOf(2L to 100L)))
    }
}
