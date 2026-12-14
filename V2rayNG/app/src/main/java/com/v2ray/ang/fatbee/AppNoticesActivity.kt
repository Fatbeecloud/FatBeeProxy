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

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import com.v2ray.ang.ui.base.BaseComponentActivity
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * “我的 → 今日促销/公告”：站长在后台“APP端公告”里发给安卓的消息，新的在前。
 * 打开时先显示上次拉到的，同时再拉一次；拉完把列表里每一条记成看过（红点消失）。
 * 这一次打开期间，没看过的标“新”、改过的标“有更新”（按打开前的记录算），下次打开就不标了。
 */
class AppNoticesActivity : BaseComponentActivity() {

    companion object {
        fun open(context: Context) = context.startActivity(Intent(context, AppNoticesActivity::class.java))
    }

    @Composable
    override fun ScreenContent() = AppNoticesScreen(onBack = { finish() })
}

private val Honey = Color(0xFFF5B800)
private val HoneyPale = Color(0xFFFFF4CC)
private val HoneyInk = Color(0xFF3D2E00)

@Composable
private fun AppNoticesScreen(onBack: () -> Unit) {
    val list by FatbeeAppNotices.notices.collectAsState()
    val now by FatbeeAppNotices.serverNow.collectAsState()
    // 打开前的“看过”记录：这一次打开期间按它标“新”“有更新”
    val seenAtOpen = remember { FatbeeAppNotices.seen.value }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { runCatching { FatbeeAppNotices.refresh() } }
        loading = false
        FatbeeAppNotices.markSeen(FatbeeAppNotices.notices.value)
    }
    val lang = FatbeeLang.current()

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)) {
                    Text("‹", fontSize = 26.sp)
                }
                Text(stringResource(R.string.fatbee_app_notices), fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (loading) {
                    Text(
                        stringResource(R.string.fatbee_app_notices_loading), fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(end = 16.dp),
                    )
                }
            }
            if (list.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    if (!loading) {
                        Text(
                            stringResource(R.string.fatbee_app_notices_empty), fontSize = 15.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(list, key = { it.id }) { n -> NoticeCard(n, FatbeeAppNotices.mark(n, seenAtOpen), now, lang) }
                }
            }
        }
    }
}

@Composable
private fun NoticeCard(n: AppNotice, mark: FatbeeAppNotices.Mark, now: Long, lang: FatbeeLang.Lang) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, if (mark == FatbeeAppNotices.Mark.SEEN) MaterialTheme.colorScheme.outlineVariant else Honey),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (mark != FatbeeAppNotices.Mark.SEEN) {
                    Text(
                        stringResource(if (mark == FatbeeAppNotices.Mark.NEW) R.string.fatbee_app_notices_new else R.string.fatbee_app_notices_updated),
                        fontSize = 11.sp, fontWeight = FontWeight.Bold, color = HoneyInk,
                        modifier = Modifier.background(HoneyPale, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                }
                val time = FatbeeAppNotices.ago(FatbeeAppNotices.shownTime(n), now, lang)
                Text(
                    if (FatbeeAppNotices.isEdited(n) && time.isNotEmpty()) stringResource(R.string.fatbee_app_notices_updated_at, time) else time,
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (n.title.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(n.title, fontSize = 17.sp, fontWeight = FontWeight.Bold, lineHeight = 23.sp)
            }
            Spacer(Modifier.height(6.dp))
            MarkdownBody(n.body)
        }
    }
}

/** 把 FatbeeMarkdown 分好的段落画出来。只有 https 链接能点，点了用系统浏览器打开 */
@Composable
internal fun MarkdownBody(markdown: String) {
    val context = LocalContext.current
    val blocks = remember(markdown) { FatbeeMarkdown.parse(markdown) }
    val linkColor = MaterialTheme.colorScheme.primary
    val codeBg = MaterialTheme.colorScheme.surfaceVariant
    val quoteBar = MaterialTheme.colorScheme.outline
    fun text(spans: List<FatbeeMarkdown.Span>): AnnotatedString = buildAnnotatedString {
        spans.forEach { s ->
            val style = SpanStyle(
                fontWeight = if (s.bold) FontWeight.Bold else null,
                fontStyle = if (s.italic) FontStyle.Italic else null,
                fontFamily = if (s.code) FontFamily.Monospace else null,
                background = if (s.code) codeBg else Color.Unspecified,
                textDecoration = if (s.strike) TextDecoration.LineThrough else null,
            )
            val url = s.link
            if (url != null) {
                withLink(
                    LinkAnnotation.Url(
                        url,
                        TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)),
                    ) { Utils.openUri(context, url) },
                ) { withStyle(style) { append(s.text) } }
            } else {
                withStyle(style) { append(s.text) }
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        blocks.forEach { b ->
            when (b) {
                is FatbeeMarkdown.Block.Heading -> Text(
                    text(b.spans), fontWeight = FontWeight.Bold,
                    fontSize = when (b.level) { 1 -> 20.sp; 2 -> 18.sp; else -> 16.sp }, lineHeight = 26.sp,
                )
                is FatbeeMarkdown.Block.Paragraph -> Text(text(b.spans), fontSize = 15.sp, lineHeight = 22.sp)
                is FatbeeMarkdown.Block.Item -> Row(Modifier.padding(start = (b.depth * 16).dp)) {
                    Text(b.marker, fontSize = 15.sp, lineHeight = 22.sp, modifier = Modifier.width(if (b.marker == "•") 16.dp else 26.dp))
                    Text(text(b.spans), fontSize = 15.sp, lineHeight = 22.sp)
                }
                is FatbeeMarkdown.Block.Quote -> Text(
                    text(b.spans), fontSize = 15.sp, lineHeight = 22.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .drawBehind { drawLine(quoteBar, Offset(0f, 0f), Offset(0f, size.height), strokeWidth = 3.dp.toPx()) }
                        .padding(start = 12.dp),
                )
                is FatbeeMarkdown.Block.Code -> Text(
                    b.text, fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 19.sp,
                    modifier = Modifier.fillMaxWidth().background(codeBg, RoundedCornerShape(8.dp)).padding(10.dp),
                )
                FatbeeMarkdown.Block.Rule -> HorizontalDivider(Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}
