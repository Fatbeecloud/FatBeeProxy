/*
 * FatBeeProxy — Copyright (C) 2026 FatBeeCloud
 * https://github.com/Fatbeecloud/FatBeeProxy
 *
 * This file is part of FatBeeProxy, which is based on v2rayNG (https://github.com/2dust/v2rayNG).
 * Licensed under the GNU General Public License v3.0 with additional terms under Section 7
 * (see LICENSE and ADDITIONAL_TERMS.md).
 */
package com.v2ray.ang.fatbee

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.tencent.mmkv.MMKV
import com.v2ray.ang.fatbee.XboardApi.long
import com.v2ray.ang.fatbee.XboardApi.str
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.FormBody
import okhttp3.Request
import java.io.IOException

/** 工单里的一句话。mine = 会员自己说的，否则是客服说的 */
data class TicketMessage(val id: Long, val mine: Boolean, val text: String, val createdAt: Long)

/** 一张工单。messages 只有看详情时才有 */
data class Ticket(
    val id: Long,
    val subject: String,
    val status: Int,
    val replyStatus: Int,
    val createdAt: Long,
    val updatedAt: Long,
    val messages: List<TicketMessage> = emptyList(),
) {
    /** 已结束（面板 status = 1） */
    val closed: Boolean get() = status == 1
    /** 客服已回复（面板 reply_status = 1；站长在后台一回复就变，发不发邮件都一样） */
    val replied: Boolean get() = replyStatus == 1
}

/** 工单从哪来：正式是面板；调试版截图用演示数据 */
interface TicketSource {
    fun list(): List<Ticket>
    fun detail(id: Long): Ticket
    fun create(subject: String, message: String)
    fun reply(id: Long, message: String)
    fun close(id: Long)
}

/** 面板的会员工单接口（和网页会员中心的工单是同一套，提交后站长后台看到的就是这个会员的工单） */
object PanelTickets : TicketSource {

    private fun auth(): String = FatbeeSession.authData ?: throw XboardException("Not signed in", 403)

    private fun get(query: String = ""): Request =
        Request.Builder().url("${FatbeeConfig.PANEL_URL}/api/v1/user/ticket/fetch$query").get()
            .header("Accept", "application/json")
            .header("Content-Language", XboardApi.language())
            .header("Authorization", auth())
            .build()

    private fun post(action: String, fields: Map<String, String>): Request {
        val body = FormBody.Builder().apply { fields.forEach { (k, v) -> add(k, v) } }.build()
        return Request.Builder().url("${FatbeeConfig.PANEL_URL}/api/v1/user/ticket/$action").post(body)
            .header("Accept", "application/json")
            .header("Content-Language", XboardApi.language())
            .header("Authorization", auth())
            .build()
    }

    @Throws(IOException::class)
    override fun list(): List<Ticket> = XboardApi.execute(get(), ::parseList)

    @Throws(IOException::class)
    override fun detail(id: Long): Ticket = XboardApi.execute(get("?id=$id"), ::parseDetail)

    /** level 固定 1（中），和 iPhone 版一样 */
    @Throws(IOException::class)
    override fun create(subject: String, message: String) {
        XboardApi.execute(post("save", mapOf("subject" to subject.trim(), "level" to "1", "message" to message.trim()))) { }
    }

    @Throws(IOException::class)
    override fun reply(id: Long, message: String) {
        XboardApi.execute(post("reply", mapOf("id" to id.toString(), "message" to message.trim()))) { }
    }

    @Throws(IOException::class)
    override fun close(id: Long) {
        XboardApi.execute(post("close", mapOf("id" to id.toString()))) { }
    }

    // ---------- 解析（单独拿出来，方便单元测试） ----------

    internal fun parseList(text: String): List<Ticket> {
        val root = try {
            JsonParser.parseString(text).asJsonObject
        } catch (e: Exception) {
            throw XboardException("Bad response")
        }
        val arr = root.get("data")?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        return arr.mapNotNull { el -> el.takeIf { it.isJsonObject }?.asJsonObject?.let(::ticketFrom) }
    }

    internal fun parseDetail(text: String): Ticket =
        ticketFrom(XboardApi.dataObject(text)) ?: throw XboardException("Bad response")

    private fun ticketFrom(o: JsonObject): Ticket? {
        val id = o.long("id") ?: return null
        val messages = o.get("message")?.takeIf { it.isJsonArray }?.asJsonArray?.mapNotNull { el ->
            val m = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            // is_me 有时是 true/false 有时是 1/0，两种都认
            val mine = m.get("is_me")?.takeIf { it.isJsonPrimitive }?.asJsonPrimitive?.let { p ->
                if (p.isNumber) p.asInt != 0 else if (p.isBoolean) p.asBoolean else p.asString == "1" || p.asString.equals("true", true)
            } ?: false
            TicketMessage(m.long("id") ?: 0, mine, m.str("message").orEmpty(), m.long("created_at") ?: 0)
        }.orEmpty()
        return Ticket(
            id = id,
            subject = o.str("subject").orEmpty(),
            status = o.long("status")?.toInt() ?: 0,
            replyStatus = o.long("reply_status")?.toInt() ?: 0,
            createdAt = o.long("created_at") ?: 0,
            updatedAt = o.long("updated_at") ?: 0,
            messages = messages,
        )
    }
}

/**
 * 客服回复的红点（不靠邮件）：记住会员上次打开每张工单时它的更新时间，
 * “已回复、而且比上次看的时候新”就算未读。记录只存在本机，退出登录时清掉。
 */
object FatbeeTickets {
    private const val KEY_SEEN = "ticket_seen"
    private val kv by lazy { MMKV.mmkvWithID("fatbee_prefs", MMKV.MULTI_PROCESS_MODE) }

    private val _unread = MutableStateFlow<Set<Long>>(emptySet())
    /** 有新回复、会员还没打开看过的工单 */
    val unread: StateFlow<Set<Long>> get() = _unread.asStateFlow()

    /** 去面板查一次（阻塞，后台线程用）。查不到就保持原样 */
    fun check(source: TicketSource = PanelTickets) {
        val auth = FatbeeSession.authData ?: return
        val list = runCatching { source.list() }.getOrNull() ?: return
        if (FatbeeSession.ifStill(auth) { update(list) }) settle(source, list)
    }

    /**
     * 已结束的工单再核一遍（阻塞，后台线程用）：工单结束（会员自己点结束，或面板在客服回复 24 小时后自动结束）
     * 也会让“更新时间”变新，看起来像有新回复。会员以前打开看过的这种工单，去看一眼最后一句客服的话：
     * 不比上次看的时候新，就不亮红点，并把这次的时间记成已看。
     */
    fun settle(source: TicketSource, list: List<Ticket>) {
        val seen = TicketLogic.decode(kv.decodeString(KEY_SEEN).orEmpty())
        val doubtful = TicketLogic.doubtful(list, seen).take(5)
        if (doubtful.isEmpty()) return
        val auth = FatbeeSession.authData
        var settled = seen
        for (t in doubtful) {
            val detail = runCatching { source.detail(t.id) }.getOrNull() ?: continue
            if (TicketLogic.onlyClosed(detail, seen[t.id] ?: 0L)) settled = settled + (t.id to t.updatedAt)
        }
        if (settled != seen) FatbeeSession.exclusive {
            if (FatbeeSession.authData != auth) return@exclusive   // 核对的时候会员退出了、换了账号
            save(settled)
            _unread.value = TicketLogic.unread(list, settled)
        }
    }

    /** 拿到工单列表后更新红点 */
    fun update(list: List<Ticket>) {
        val stored = kv.decodeString(KEY_SEEN)
        val seen = if (stored == null) TicketLogic.firstSeen(list).also(::save) else TicketLogic.decode(stored)
        _unread.value = TicketLogic.unread(list, seen)
    }

    /** 会员打开了这张工单：记成已看 */
    fun markRead(t: Ticket) {
        val seen = TicketLogic.decode(kv.decodeString(KEY_SEEN).orEmpty()) + (t.id to t.updatedAt)
        save(seen)
        _unread.value = _unread.value - t.id
    }

    /** 退出登录 */
    fun clear() {
        kv.removeValueForKey(KEY_SEEN)
        _unread.value = emptySet()
    }

    /** 调试版演示页用：直接摆出红点，不存记录 */
    internal fun demoUnread(ids: Set<Long>) {
        _unread.value = ids
    }

    private fun save(seen: Map<Long, Long>) {
        kv.encode(KEY_SEEN, TicketLogic.encode(seen))
    }
}

/** 红点的纯计算（不碰手机存储，方便单元测试） */
object TicketLogic {
    /** 刚装好第一次查：以前已经结束的旧工单不算新回复 */
    fun firstSeen(list: List<Ticket>): Map<Long, Long> = list.filter { it.closed }.associate { it.id to it.updatedAt }

    fun unread(list: List<Ticket>, seen: Map<Long, Long>): Set<Long> =
        list.filter { it.replied && it.updatedAt > (seen[it.id] ?: 0L) }.map { it.id }.toSet()

    /** 已结束、看着像未读、而且会员以前打开看过的工单：要看详情才知道是真有新回复，还是只是“结束”让时间变新了 */
    fun doubtful(list: List<Ticket>, seen: Map<Long, Long>): List<Ticket> {
        val unread = unread(list, seen)
        return list.filter { it.closed && it.id in unread && seen.containsKey(it.id) }
    }

    /** 详情里最后一句客服的话不比上次看的时候新 = 没有新回复，只是工单结束了 */
    fun onlyClosed(detail: Ticket, seenAt: Long): Boolean =
        (detail.messages.lastOrNull { !it.mine }?.createdAt ?: 0L) <= seenAt

    fun encode(seen: Map<Long, Long>): String = seen.entries.joinToString(",") { "${it.key}:${it.value}" }

    fun decode(text: String): Map<Long, Long> = text.split(',').mapNotNull { part ->
        val i = part.indexOf(':')
        if (i <= 0) return@mapNotNull null
        val k = part.substring(0, i).toLongOrNull() ?: return@mapNotNull null
        val v = part.substring(i + 1).toLongOrNull() ?: return@mapNotNull null
        k to v
    }.toMap()

    /** 有没有还没结束的工单（面板一次只允许一张） */
    fun hasOpen(list: List<Ticket>): Boolean = list.any { !it.closed }
}
