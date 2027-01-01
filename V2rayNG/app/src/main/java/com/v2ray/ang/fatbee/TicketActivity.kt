/*
 * FatBeeProxy — Copyright (C) 2026 FatBeeCloud
 * https://github.com/Fatbeecloud/FatBeeProxy
 *
 * This file is part of FatBeeProxy, which is based on v2rayNG (https://github.com/2dust/v2rayNG).
 * Licensed under the GNU General Public License v3.0 with additional terms under Section 7
 * (see LICENSE and ADDITIONAL_TERMS.md).
 */
package com.v2ray.ang.fatbee

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.R
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.extension.toast
import com.v2ray.ang.ui.base.BaseComponentActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 我的工单（站长 2026-12-10 定，和 iPhone 版一样）：在 App 里问客服，不用跳网页。
 * 三页：列表 → 新建 / 详情（聊天气泡）。客服回复后“我的”出红点，不靠邮件。
 */
class TicketActivity : BaseComponentActivity() {

    companion object {
        private const val EXTRA_DEMO = "fatbee_demo"
        private const val EXTRA_PAGE = "fatbee_ticket_page"

        /** 调试版的演示页打开时设成 true：之后打开的工单页也用演示数据（正式版忽略） */
        @Volatile
        var demoNext = false

        fun open(context: Context) {
            context.startActivity(Intent(context, TicketActivity::class.java).putExtra(EXTRA_DEMO, BuildConfig.DEBUG && demoNext))
        }

        /** 演示数据只在调试版里（用反射找，正式版里根本没有这个类） */
        internal fun demoTickets(): TicketSource =
            runCatching { Class.forName("com.v2ray.ang.fatbee.DemoTickets").getField("INSTANCE").get(null) as TicketSource }.getOrDefault(PanelTickets)
    }

    @Composable
    override fun ScreenContent() {
        val demo = BuildConfig.DEBUG && intent.getBooleanExtra(EXTRA_DEMO, false)
        val source = remember { if (demo) demoTickets() else PanelTickets }
        // 调试版截图用：直接打开某一页（new = 新建；数字 = 那张工单的详情）
        val startPage = if (BuildConfig.DEBUG) intent.getStringExtra(EXTRA_PAGE) else null
        TicketScreen(
            source = source,
            startPage = startPage,
            onBack = { finish() },
            onSessionExpired = {
                LauncherManager.stopService(this)
                FatbeeSession.expire()
                startActivity(Intent(this, LoginActivity::class.java)
                    .putExtra(LoginActivity.EXTRA_MESSAGE, getString(R.string.fatbee_session_expired))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                finish()
            },
        )
    }

}

private sealed interface TicketPage {
    data object List : TicketPage
    data object New : TicketPage
    data class Detail(val id: Long) : TicketPage
}

private val NoteBg = Color(0xFFFFF4CC)
private val NoteInk = Color(0xFF3D2E00)
private val Red = Color(0xFFDC2626)
private val Honey = Color(0xFFF5B800)
private val Ink = Color(0xFF14130F)

private fun day(sec: Long): String =
    if (sec <= 0) "" else Instant.ofEpochSecond(sec).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))

@Composable
private fun TicketScreen(source: TicketSource, startPage: String?, onBack: () -> Unit, onSessionExpired: () -> Unit) {
    var page by remember {
        mutableStateOf<TicketPage>(
            startPage?.toLongOrNull()?.let { TicketPage.Detail(it) } ?: if (startPage == "new") TicketPage.New else TicketPage.List
        )
    }
    var reload by remember { mutableIntStateOf(0) }
    var closeAsk by remember { mutableStateOf<Ticket?>(null) }
    var current by remember { mutableStateOf<Ticket?>(null) }
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val msgNetwork = stringResource(R.string.fatbee_error_network)

    fun fail(e: Throwable): String {
        if (e is XboardException && e.isUnauthorized) onSessionExpired()
        return (e as? XboardException)?.panelMessage ?: msgNetwork
    }

    val goBack: () -> Unit = {
        if (page == TicketPage.List) onBack() else {
            page = TicketPage.List
            current = null
            reload++
        }
    }
    BackHandler(enabled = page != TicketPage.List) { goBack() }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
            // 顶栏
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = goBack, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)) {
                    Text("‹", fontSize = 26.sp)
                }
                Text(
                    stringResource(if (page == TicketPage.New) R.string.fatbee_ticket_new else R.string.fatbee_ticket_title),
                    fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f),
                )
                val t = current
                if (page is TicketPage.Detail && t != null && !t.closed) {
                    TextButton(onClick = { closeAsk = t }, colors = ButtonDefaults.textButtonColors(contentColor = Red)) {
                        Text(stringResource(R.string.fatbee_ticket_close), fontWeight = FontWeight.Bold)
                    }
                }
            }
            // 黄色提示条：三页都有
            Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), shape = RoundedCornerShape(14.dp), color = NoteBg) {
                Text(stringResource(R.string.fatbee_ticket_email_note), fontSize = 12.5.sp, lineHeight = 18.sp, color = NoteInk, modifier = Modifier.padding(12.dp))
            }
            when (val p = page) {
                TicketPage.List -> ListPage(source, reload, ::fail, onNew = { page = TicketPage.New }, onOpen = { page = TicketPage.Detail(it.id) })
                TicketPage.New -> NewPage(source, ::fail, onSent = {
                    context.toast(context.getString(R.string.fatbee_ticket_sent), long = true)
                    page = TicketPage.List
                    reload++
                })
                is TicketPage.Detail -> DetailPage(source, p.id, reload, ::fail, onLoaded = { current = it })
            }
        }
    }

    closeAsk?.let { t ->
        AlertDialog(
            onDismissRequest = { closeAsk = null },
            title = { Text(stringResource(R.string.fatbee_ticket_close)) },
            text = { Text(stringResource(R.string.fatbee_ticket_close_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    closeAsk = null
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { source.close(t.id) }
                            page = TicketPage.List
                            current = null
                            reload++
                        } catch (e: IOException) {
                            context.toast(fail(e), long = true)
                        }
                    }
                }) { Text(stringResource(R.string.fatbee_ticket_close), color = Red, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { closeAsk = null }) { Text(stringResource(android.R.string.cancel), color = MaterialTheme.colorScheme.onSurface) }
            },
        )
    }
}

// ============================== 列表 ==============================

@Composable
private fun ListPage(source: TicketSource, reload: Int, fail: (Throwable) -> String, onNew: () -> Unit, onOpen: (Ticket) -> Unit) {
    var list by remember { mutableStateOf<List<Ticket>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    val unread by FatbeeTickets.unread.collectAsState()

    LaunchedEffect(reload, retry) {
        error = null
        try {
            val got = withContext(Dispatchers.IO) { source.list() }
            list = got
            if (source === PanelTickets) {
                FatbeeTickets.update(got)
                withContext(Dispatchers.IO) { FatbeeTickets.settle(source, got) }
            }
        } catch (e: IOException) {
            error = fail(e)
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
        val all = list
        when {
            error != null -> {
                Text(error.orEmpty(), color = MaterialTheme.colorScheme.error, fontSize = 14.sp, modifier = Modifier.padding(vertical = 12.dp))
                TextButton(onClick = { retry++ }) { Text(stringResource(R.string.fatbee_retry)) }
            }
            all == null -> Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp, color = Honey)
            }
            else -> {
                val open = all.filter { !it.closed }
                val past = all.filter { it.closed }
                if (open.isEmpty()) {
                    Button(
                        onClick = onNew,
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Honey, contentColor = Ink),
                    ) { Text(stringResource(R.string.fatbee_ticket_new), fontWeight = FontWeight.Bold, fontSize = 15.sp) }
                } else {
                    open.forEach { TicketRow(it, it.id in unread) { onOpen(it) } }
                    Text(
                        stringResource(R.string.fatbee_ticket_one_open), fontSize = 12.5.sp, lineHeight = 18.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                    )
                }
                if (past.isNotEmpty()) {
                    Text(
                        stringResource(R.string.fatbee_ticket_history), fontSize = 13.sp, fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, top = 16.dp, bottom = 4.dp),
                    )
                    past.forEach { TicketRow(it, it.id in unread) { onOpen(it) } }
                }
                if (all.isEmpty()) {
                    Text(
                        stringResource(R.string.fatbee_ticket_none), fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp, vertical = 16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun TicketRow(t: Ticket, unread: Boolean, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp).clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            if (unread) {
                Box(Modifier.size(9.dp).clip(CircleShape).background(Red))
                Spacer(Modifier.width(8.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(t.subject, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 2)
                Spacer(Modifier.height(2.dp))
                Text(day(t.updatedAt), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(8.dp))
            StatusTag(t)
        }
    }
}

@Composable
private fun StatusTag(t: Ticket) {
    val (label, bg, ink) = when {
        t.closed -> Triple(R.string.fatbee_ticket_closed, MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
        t.replied -> Triple(R.string.fatbee_ticket_replied, Color(0xFFDCFCE7), Color(0xFF166534))
        else -> Triple(R.string.fatbee_ticket_waiting, NoteBg, Color(0xFF8A6500))
    }
    Surface(shape = RoundedCornerShape(8.dp), color = bg) {
        Text(stringResource(label), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = ink, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
    }
}

// ============================== 新建 ==============================

/** 还缺什么，返回要说的那句话；都写了是 null */
internal fun needed(subject: String, message: String): Int? = when {
    subject.isBlank() && message.isBlank() -> R.string.fatbee_ticket_need_both
    subject.isBlank() -> R.string.fatbee_ticket_need_subject
    message.isBlank() -> R.string.fatbee_ticket_need_message
    else -> null
}

@Composable
private fun NewPage(source: TicketSource, fail: (Throwable) -> String, onSent: () -> Unit) {
    val context = LocalContext.current
    val subjectField = remember { FocusRequester() }
    val messageField = remember { FocusRequester() }
    var subject by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
        OutlinedTextField(
            value = subject, onValueChange = { subject = it.take(100); error = null },
            placeholder = { Text(stringResource(R.string.fatbee_ticket_subject)) },
            singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().focusRequester(subjectField),
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = message, onValueChange = { message = it.take(4000); error = null },
            placeholder = { Text(stringResource(R.string.fatbee_ticket_message_hint)) },
            shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp).focusRequester(messageField),
        )
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp)) }
        Spacer(Modifier.height(14.dp))
        Button(
            onClick = {
                // 按钮不锁死：缺什么说什么，光标跳过去，什么也不发
                needed(subject, message)?.let {
                    error = context.getString(it)
                    (if (subject.isBlank()) subjectField else messageField).requestFocus()
                    return@Button
                }
                busy = true
                error = null
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { source.create(subject, message) }
                        onSent()
                    } catch (e: IOException) {
                        error = fail(e)
                    } finally {
                        busy = false
                    }
                }
            },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().height(50.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Honey, contentColor = Ink),
        ) { Text(stringResource(R.string.fatbee_ticket_submit), fontWeight = FontWeight.Bold, fontSize = 15.sp) }
    }
}

// ============================== 详情（聊天气泡） ==============================

@Composable
private fun DetailPage(source: TicketSource, id: Long, reload: Int, fail: (Throwable) -> String, onLoaded: (Ticket) -> Unit) {
    var ticket by remember { mutableStateOf<Ticket?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var again by remember { mutableIntStateOf(0) }
    var draft by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()

    LaunchedEffect(id, reload, again) {
        error = null
        try {
            val t = withContext(Dispatchers.IO) { source.detail(id) }
            ticket = t
            onLoaded(t)
            // 打开看过了：这张单当时的更新时间记成“已看”
            FatbeeTickets.markRead(t)
        } catch (e: IOException) {
            error = fail(e)
        }
    }
    LaunchedEffect(ticket?.messages?.size) { scroll.animateScrollTo(scroll.maxValue) }

    val t = ticket
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(horizontal = 16.dp, vertical = 8.dp)) {
            when {
                t == null && error != null -> {
                    Text(error.orEmpty(), color = MaterialTheme.colorScheme.error, fontSize = 14.sp, modifier = Modifier.padding(vertical = 12.dp))
                    TextButton(onClick = { again++ }) { Text(stringResource(R.string.fatbee_retry)) }
                }
                t == null -> Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp, color = Honey)
                }
                else -> {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 8.dp)) {
                        Text(t.subject, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        StatusTag(t)
                    }
                    t.messages.forEach { Bubble(it) }
                }
            }
        }
        if (t != null && !t.closed) {
            if (error != null) Text(error.orEmpty(), color = MaterialTheme.colorScheme.error, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.Bottom) {
                OutlinedTextField(
                    value = draft, onValueChange = { draft = it.take(4000) },
                    placeholder = { Text(stringResource(R.string.fatbee_ticket_reply_hint)) },
                    shape = RoundedCornerShape(14.dp), maxLines = 4, modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        busy = true
                        error = null
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) { source.reply(t.id, draft) }
                                draft = ""
                                again++
                            } catch (e: IOException) {
                                error = fail(e)
                            } finally {
                                busy = false
                            }
                        }
                    },
                    enabled = !busy && draft.isNotBlank(),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Honey, contentColor = Ink),
                    modifier = Modifier.height(52.dp),
                ) { Text("↑", fontSize = 20.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

@Composable
private fun Bubble(m: TicketMessage) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 5.dp),
        horizontalAlignment = if (m.mine) Alignment.End else Alignment.Start,
    ) {
        Text(
            stringResource(if (m.mine) R.string.fatbee_ticket_me else R.string.fatbee_ticket_support) + "  " + day(m.createdAt),
            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
        )
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = if (m.mine) NoteBg else MaterialTheme.colorScheme.surfaceContainerLow,
            border = if (m.mine) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.widthIn(max = 300.dp),
        ) {
            Text(FatbeeText.plain(m.text), fontSize = 14.5.sp, lineHeight = 21.sp, color = if (m.mine) NoteInk else MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp))
        }
    }
}
