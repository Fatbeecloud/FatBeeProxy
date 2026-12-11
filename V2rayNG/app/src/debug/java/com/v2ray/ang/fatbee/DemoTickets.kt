/*
 * FatBeeProxy — Copyright (C) 2026 FatBeeCloud
 * https://github.com/Fatbeecloud/FatBeeProxy
 *
 * This file is part of FatBeeProxy, which is based on v2rayNG (https://github.com/2dust/v2rayNG).
 * Licensed under the GNU General Public License v3.0 with additional terms under Section 7
 * (see LICENSE and ADDITIONAL_TERMS.md).
 */
package com.v2ray.ang.fatbee

package com.v2ray.ang.fatbee

/**
 * 只在调试版里：工单页的演示数据，用来截图给站长验收，不连面板、不提交真工单。
 * 打开方式：调试版 TicketActivity 带 extra fatbee_demo=true（fatbee_ticket_page = new / 工单编号 可以直接打开某一页）。
 */
object DemoTickets : TicketSource {
    private val now get() = System.currentTimeMillis() / 1000

    private var tickets = listOf(
        Ticket(
            101, "日本线路晚上慢（演示）", 0, 1, now - 5 * 3600, now - 1800,
            listOf(
                TicketMessage(1, true, "晚上 9 点以后用东京 01，看视频一直转圈，白天正常。", now - 5 * 3600),
                TicketMessage(2, false, "你好，已经收到。请先到线路页点“一键测速”，换一条延迟低的线路试试；东京 01 我们今晚会排查。", now - 1800),
            ),
        ),
        Ticket(
            96, "怎么在电脑上用（演示）", 1, 1, now - 9 * 86400, now - 8 * 86400,
            listOf(
                TicketMessage(3, true, "电脑上怎么用？", now - 9 * 86400),
                TicketMessage(4, false, "会员中心的“APP 下载”里有 Windows 安装包，装好后用同一个账号登录就行。", now - 8 * 86400),
            ),
        ),
    )

    override fun list(): List<Ticket> = tickets.map { it.copy(messages = emptyList()) }

    override fun detail(id: Long): Ticket = tickets.firstOrNull { it.id == id } ?: throw XboardException("工单不存在（演示）")

    override fun create(subject: String, message: String) {
        val id = (tickets.maxOfOrNull { it.id } ?: 100) + 1
        tickets = listOf(Ticket(id, subject.trim(), 0, 0, now, now, listOf(TicketMessage(id * 10, true, message.trim(), now)))) + tickets
    }

    override fun reply(id: Long, message: String) {
        tickets = tickets.map { t ->
            if (t.id != id) t
            else t.copy(replyStatus = 0, updatedAt = now, messages = t.messages + TicketMessage(now, true, message.trim(), now))
        }
    }

    override fun close(id: Long) {
        tickets = tickets.map { if (it.id == id) it.copy(status = 1, updatedAt = now) else it }
    }
}
