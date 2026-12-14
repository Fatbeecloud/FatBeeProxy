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

import com.v2ray.ang.fatbee.FatbeeUpdater.Failure
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.random.Random

class FatbeeUpdaterTest {

    private val domain = "fatbeecloud.com"
    private fun ok(url: String) = FatbeeUpdater.allowedUrl(url.toHttpUrl(), domain)

    @Test
    fun allowedDomainComesFromTheWebsite() {
        assertEquals("fatbeecloud.com", FatbeeUpdater.allowedDomain("https://fatbeecloud.com"))
        assertEquals("fatbeecloud.com", FatbeeUpdater.allowedDomain("https://www.FatBeeCloud.com/"))
        assertNull(FatbeeUpdater.allowedDomain(""))
        assertNull(FatbeeUpdater.allowedDomain("https://localhost"))
    }

    @Test
    fun onlyHttpsOnOurWebsite() {
        assertTrue(ok("https://fatbeecloud.com/downloads/FatBeeProxy-1.3.0.apk"))
        assertTrue(ok("https://dl.fatbeecloud.com/FatBeeProxy-1.3.0.apk"))
        assertTrue(ok("https://FatBeeCloud.com/download/android"))
        for (bad in listOf(
            "http://fatbeecloud.com/downloads/a.apk",           // 不是 https
            "https://fatbeecloud.com.evil.test/a.apk",          // 假冒的域名
            "https://evilfatbeecloud.com/a.apk",
            "https://evil.test/fatbeecloud.com/a.apk",
            "https://fatbeecloud.com:8443/a.apk",               // 别的端口
            "https://user:pw@fatbeecloud.com/a.apk",            // 带账号密码
        )) assertFalse(ok(bad), bad)
        assertFalse(FatbeeUpdater.allowedUrl("https://fatbeecloud.com/a.apk".toHttpUrl(), null))   // 官网地址没配好：一律不认
        // 调试版的假官网：只认同一个地址和端口
        val mock = "http://10.0.2.2:8765".toHttpUrl()
        assertTrue(FatbeeUpdater.allowedUrl("http://10.0.2.2:8765/downloads/a.apk".toHttpUrl(), domain, mock))
        assertFalse(FatbeeUpdater.allowedUrl("http://10.0.2.2:9999/downloads/a.apk".toHttpUrl(), domain, mock))
    }

    @Test
    fun checksumFileSitsNextToTheApk() {
        assertEquals(
            "https://fatbeecloud.com/downloads/FatBeeProxy-1.3.0.apk.sha256",
            FatbeeUpdater.checksumUrl("https://fatbeecloud.com/downloads/FatBeeProxy-1.3.0.apk?x=1#top".toHttpUrl()).toString(),
        )
    }

    @Test
    fun checksumFileFormats() {
        val h = "32eb781a7b43d34e41c06dbb01eebc4c1d05b2367a1a04659aac4e0d81ef1782"
        assertEquals(h, FatbeeUpdater.parseChecksum(h))
        assertEquals(h, FatbeeUpdater.parseChecksum("$h  FatBeeProxy-1.3.0.apk\n"))   // sha256sum 的格式
        assertEquals(h, FatbeeUpdater.parseChecksum("$h *FatBeeProxy-1.3.0.apk"))
        assertEquals(h, FatbeeUpdater.parseChecksum(h.uppercase() + "\r\n"))
        for (bad in listOf(null, "", "not a hash", h.dropLast(1), h + "0", "<html>404</html>", h.replace('a', 'g'))) {
            assertNull(FatbeeUpdater.parseChecksum(bad), "$bad")
        }
    }

    @Test
    fun localFileName() {
        assertEquals("FatBeeProxy-1.3.0.apk", FatbeeUpdater.localName("https://fatbeecloud.com/downloads/FatBeeProxy-1.3.0.apk".toHttpUrl()))
        assertEquals("ab.apk", FatbeeUpdater.localName("https://fatbeecloud.com/x/a%20%2F..b.apk".toHttpUrl()).replace("..", ""))
        assertEquals("FatBeeProxy-update.apk", FatbeeUpdater.localName("https://fatbeecloud.com/download/android".toHttpUrl()))
    }

    @Test
    fun nothingIsFetchedFromAWrongAddress() {
        val client = OkHttpClient()
        val e = assertThrows<FatbeeUpdater.UpdateException> {
            FatbeeUpdater.resolveApk(client, "http://fatbeecloud.com/downloads/a.apk", { ok(it.toString()) })
        }
        assertEquals(Failure.BAD_ADDRESS, e.failure)
        // 本身就是官网上的 .apk：直接用，不用先去问
        assertEquals(
            "https://fatbeecloud.com/downloads/FatBeeProxy-1.3.0.apk",
            FatbeeUpdater.resolveApk(client, "https://fatbeecloud.com/downloads/FatBeeProxy-1.3.0.apk", { ok(it.toString()) }).toString(),
        )
    }

    // ---------- 真的下载一遍（本机上开一个很小的网站） ----------

    private val apkBytes = Random(7).nextBytes(300_000)
    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .readTimeout(5, TimeUnit.SECONDS).build()
    private val local: (HttpUrl) -> Boolean = { it.host == "127.0.0.1" }

    private fun site(extra: Map<String, Route> = emptyMap()): TinyServer = TinyServer(
        mapOf(
            "/download/android" to Route(302, mapOf("Location" to "/downloads/FatBeeProxy-9.9.9.apk")),
            "/downloads/FatBeeProxy-9.9.9.apk" to Route(200, body = apkBytes),
            "/downloads/FatBeeProxy-9.9.9.apk.sha256" to Route(200, body = "${sha(apkBytes)}  FatBeeProxy-9.9.9.apk\n".toByteArray()),
        ) + extra,
    )

    @Test
    fun followsTheDownloadPageAndChecksTheFile(@TempDir dir: File) {
        site().use { s ->
            var last: Pair<Long, Long?>? = null
            val file = FatbeeUpdater.downloadVerified(client, "${s.base}/download/android", dir, local) { d, t -> last = d to t }
            assertEquals("FatBeeProxy-9.9.9.apk", file.name)
            assertArrayEquals(apkBytes, file.readBytes())
            assertEquals(apkBytes.size.toLong() to apkBytes.size.toLong(), last)
            assertEquals(listOf("FatBeeProxy-9.9.9.apk"), dir.list()!!.toList())   // 没有留下 .part
            assertEquals(listOf("/download/android", "/downloads/FatBeeProxy-9.9.9.apk.sha256", "/downloads/FatBeeProxy-9.9.9.apk"), s.hits)
        }
    }

    @Test
    fun directApkAddressWorksToo(@TempDir dir: File) {
        site().use { s ->
            val file = FatbeeUpdater.downloadVerified(client, "${s.base}/downloads/FatBeeProxy-9.9.9.apk", dir, local) { _, _ -> }
            assertArrayEquals(apkBytes, file.readBytes())
        }
    }

    private fun failure(
        dir: File,
        routes: Map<String, Route> = emptyMap(),
        start: String = "/download/android",
        session: FatbeeUpdater.Session = FatbeeUpdater.Session(),
    ): Failure =
        site(routes).use { s ->
            val e = assertThrows<FatbeeUpdater.UpdateException> {
                FatbeeUpdater.downloadVerified(client, s.base + start, dir, local, session) { _, _ -> }
            }
            assertTrue(dir.listFiles().orEmpty().isEmpty(), "失败了不留文件：${dir.list()?.toList()}")
            e.failure
        }

    @Test
    fun wrongChecksumIsNotKept(@TempDir dir: File) {
        val wrong = sha("别的文件".toByteArray())
        assertEquals(Failure.CHECKSUM, failure(dir, mapOf("/downloads/FatBeeProxy-9.9.9.apk.sha256" to Route(200, body = wrong.toByteArray()))))
    }

    @Test
    fun missingChecksumFileStopsTheUpdate(@TempDir dir: File) {
        assertEquals(Failure.CHECKSUM, failure(dir, mapOf("/downloads/FatBeeProxy-9.9.9.apk.sha256" to Route(404))))
        assertEquals(Failure.CHECKSUM, failure(dir, mapOf("/downloads/FatBeeProxy-9.9.9.apk.sha256" to Route(200, body = "<html>hi</html>".toByteArray()))))
    }

    @Test
    fun redirectsMustStayOnOurWebsite(@TempDir dir: File) {
        assertEquals(
            Failure.BAD_ADDRESS,
            failure(dir, mapOf("/download/android" to Route(302, mapOf("Location" to "https://evil.test/FatBeeProxy-9.9.9.apk")))),
        )
        // 下载页没跳转（返回了一个网页）、或者一直跳来跳去
        assertEquals(Failure.BAD_ADDRESS, failure(dir, mapOf("/download/android" to Route(200, body = "<html></html>".toByteArray()))))
        assertEquals(
            Failure.BAD_ADDRESS,
            failure(
                dir,
                mapOf("/a" to Route(302, mapOf("Location" to "/b")), "/b" to Route(302, mapOf("Location" to "/a"))),
                start = "/a",
            ),
        )
    }

    @Test
    fun brokenDownloadsFail(@TempDir dir: File) {
        // 服务器说有 300000 字节，只给了一半就断了
        val half = apkBytes.copyOf(apkBytes.size / 2)
        assertEquals(
            Failure.DOWNLOAD,
            failure(dir, mapOf("/downloads/FatBeeProxy-9.9.9.apk" to Route(200, mapOf("Content-Length" to apkBytes.size.toString()), half))),
        )
        assertEquals(Failure.DOWNLOAD, failure(dir, mapOf("/downloads/FatBeeProxy-9.9.9.apk" to Route(500))))
    }

    @Test
    fun cancelStopsEverything(@TempDir dir: File) {
        val session = FatbeeUpdater.Session().apply { cancel() }
        assertEquals(Failure.DOWNLOAD, failure(dir, session = session))
    }

    // ---------- 一个很小的本机网站：只认 GET，按路径给固定的回复 ----------

    class Route(val code: Int, val headers: Map<String, String> = emptyMap(), val body: ByteArray = ByteArray(0))

    class TinyServer(private val routes: Map<String, Route>) : AutoCloseable {
        private val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val base = "http://127.0.0.1:${socket.localPort}"
        val hits: MutableList<String> = Collections.synchronizedList(mutableListOf())

        init {
            thread(isDaemon = true) {
                while (!socket.isClosed) {
                    val c = runCatching { socket.accept() }.getOrNull() ?: break
                    thread(isDaemon = true) { runCatching { handle(c) } }
                }
            }
        }

        private fun handle(c: Socket): Unit = c.use {
            val reader = c.getInputStream().bufferedReader(Charsets.ISO_8859_1)
            val line = reader.readLine() ?: return
            while (true) {
                val h = reader.readLine() ?: break
                if (h.isEmpty()) break
            }
            val path = line.split(' ').getOrElse(1) { "/" }
            hits += path
            val r = routes[path] ?: Route(404, body = "not found".toByteArray())
            val head = StringBuilder("HTTP/1.1 ${r.code} X\r\nConnection: close\r\n")
            if (r.headers.keys.none { it.equals("Content-Length", true) }) head.append("Content-Length: ${r.body.size}\r\n")
            r.headers.forEach { (k, v) -> head.append("$k: $v\r\n") }
            head.append("\r\n")
            val out = c.getOutputStream()
            out.write(head.toString().toByteArray(Charsets.ISO_8859_1))
            out.write(r.body)
            out.flush()
        }

        override fun close() = socket.close()
    }
}
