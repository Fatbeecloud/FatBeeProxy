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

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import com.v2ray.ang.core.CoreNativeManager
import com.v2ray.ang.dto.RealPingEvent
import com.v2ray.ang.service.RealPingWorkerService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * 自动换线时测别的线路用。放在单独的 :tasks 进程：核心库测别的线路时会改动它自己进程里的全局状态（DNS、线路管理），
 * 跟正在用的连接放在同一个进程里会互相影响。只能被 App 自己绑定，测完就解绑，不出通知、不往界面发消息。
 */
class FatbeeProbeService : Service() {

    private var worker: RealPingWorkerService? = null

    private val messenger by lazy {
        Messenger(object : Handler(Looper.getMainLooper()) {
            override fun handleMessage(msg: Message) {
                if (msg.what == START) begin(msg.data.getStringArrayList(GUIDS).orEmpty(), msg.replyTo)
            }
        })
    }

    override fun onCreate() {
        super.onCreate()
        CoreNativeManager.initCoreEnv(this)
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onDestroy() {
        worker?.cancel()
        worker = null
        super.onDestroy()
    }

    private fun begin(guids: List<String>, reply: Messenger?) {
        worker?.cancel()
        worker = RealPingWorkerService(context = this, guids = guids, onEvent = { event ->
            val message = when (event) {
                is RealPingEvent.Result -> Message.obtain(null, RESULT).apply {
                    data = Bundle().apply {
                        putString(GUID, event.guid)
                        putLong(DELAY, event.delayMillis)
                    }
                }
                is RealPingEvent.Finish -> Message.obtain(null, FINISH)
                is RealPingEvent.Progress -> null
            }
            if (message != null) runCatching { reply?.send(message) }
        }).also { it.start() }
    }

    companion object {
        private const val START = 1
        private const val RESULT = 2
        private const val FINISH = 3
        private const val GUIDS = "guids"
        private const val GUID = "guid"
        private const val DELAY = "delay"
        private const val TIMEOUT_MS = 40_000L

        /** 一起测这几条线路，最多等 40 秒；到时间还没测完的就不算。返回 编号 → 毫秒（不通是负数） */
        suspend fun measure(context: Context, guids: List<String>): Map<String, Long> {
            if (guids.isEmpty()) return emptyMap()
            val results = ConcurrentHashMap<String, Long>()
            val finished = CompletableDeferred<Unit>()
            val replies = Messenger(object : Handler(Looper.getMainLooper()) {
                override fun handleMessage(msg: Message) {
                    when (msg.what) {
                        RESULT -> msg.data.getString(GUID)?.let { results[it] = msg.data.getLong(DELAY, -1L) }
                        FINISH -> finished.complete(Unit)
                    }
                }
            })
            val connection = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                    val start = Message.obtain(null, START).apply {
                        data = Bundle().apply { putStringArrayList(GUIDS, ArrayList(guids)) }
                        replyTo = replies
                    }
                    runCatching { Messenger(binder).send(start) }.onFailure { finished.complete(Unit) }
                }

                override fun onServiceDisconnected(name: ComponentName?) {
                    finished.complete(Unit)
                }
            }
            try {
                if (context.bindService(Intent(context, FatbeeProbeService::class.java), connection, Context.BIND_AUTO_CREATE)) {
                    withTimeoutOrNull(TIMEOUT_MS) { finished.await() }
                }
            } finally {
                runCatching { context.unbindService(connection) }
            }
            return results.toMap()
        }
    }
}
