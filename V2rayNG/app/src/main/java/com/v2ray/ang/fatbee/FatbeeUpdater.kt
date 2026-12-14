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
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import com.v2ray.ang.AppConfig
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 一键升级（站长 2026-12-14：“不论什么端都要做成如果我有版本升级，会提醒会员点自动升级”）。跟 Windows 版同一套规矩：
 * 1. 只认 https、官网域名（fatbeecloud.com 或它的子域名）、默认端口、不带账号密码的 .apk。
 *    版本文件里写了 apk 地址就用它；没写（或者是面板来的版本）就从下载页地址跟着跳转找，每一跳都要合规矩。
 * 2. 先读安装包旁边的“安装包地址 + .sha256”校验文件，再下载（显示进度，可以取消），算出的 SHA-256 对上才算数。
 * 3. 再看安装包本身：包名要跟这个 App 一样、版本要比现在装的新、签名证书要跟现在装的一样（不一样系统也装不上，登录还会丢）。
 * 4. 调起系统安装界面：安卓规定要会员自己点“安装”，第一次还要允许本 App“安装未知应用”。
 * 哪一步不成功都说明原因，并用浏览器打开官网下载页（界面负责）。
 * 下载的安装包放在 App 的缓存文件夹 cache/fatbee-update/，开始新的下载、或者已经装上新版之后删掉。
 */
object FatbeeUpdater {

    enum class Failure {
        /** 下载地址不是官网上的 https .apk */
        BAD_ADDRESS,
        /** 下载失败（断网、服务器出错、文件太大、没下完） */
        DOWNLOAD,
        /** 官网上没有 .sha256 校验文件，或者下载下来的文件和校验值对不上 */
        CHECKSUM,
        /** 下载下来的不是这个 App 的安装包，或者打不开 */
        BAD_APK,
        /** 官网上的安装包还不比手机上的新（站长还没换好） */
        NOT_NEWER,
        /** 安装包的签名跟手机上的不一样：装不上 */
        SIGNATURE,
        /** 调不起系统的安装界面 */
        INSTALL,
    }

    class UpdateException(val failure: Failure, detail: String? = null, cause: Throwable? = null) :
        IOException(detail ?: failure.name, cause)

    sealed interface State {
        data object Idle : State
        data class Downloading(val version: AppVersion, val done: Long, val total: Long?) : State
        data class Verifying(val version: AppVersion) : State
        /** launched：已经自动调起过一次系统安装界面 */
        data class Ready(val version: AppVersion, val file: File, val launched: Boolean = false) : State
        /** browserOpened：已经自动用浏览器打开过官网下载页 */
        data class Failed(val version: AppVersion, val failure: Failure, val browserOpened: Boolean = false) : State
    }

    /** 安装包大小上限（现在约 70 MB）：超过就当下载出错，防止被塞进一个巨大的文件 */
    const val MAX_APK_BYTES = 300L * 1024 * 1024
    private const val MAX_REDIRECTS = 5
    private const val FOLDER = "fatbee-update"

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> get() = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 一次升级：取消时把正在进行的网络请求也停掉；旧的一次结束得晚，也不会改到新的一次的状态 */
    internal class Session {
        val cancelled = AtomicBoolean(false)
        @Volatile
        var call: Call? = null

        fun track(c: Call): Call {
            call = c
            if (cancelled.get()) c.cancel()
            return c
        }

        fun cancel() {
            cancelled.set(true)
            call?.cancel()
        }
    }

    @Volatile
    private var current: Session? = null

    private val client by lazy {
        OkHttpClient.Builder()
            .dns(FatbeeRelay.dns)            // 打开了“官网专用加速器”就走备用机器
            .followRedirects(false)          // 跳转自己跟，每一跳都要检查
            .followSslRedirects(false)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    // ---------- 地址规矩（单独拿出来，方便单元测试） ----------

    /** 允许下载的域名：官网的域名（gradle.properties 里的 fatbeeWebsiteUrl，正式就是 fatbeecloud.com），去掉 www. */
    internal fun allowedDomain(websiteUrl: String = FatbeeConfig.WEBSITE_URL): String? =
        websiteUrl.toHttpUrlOrNull()?.host?.lowercase()?.removePrefix("www.")?.takeIf { it.contains('.') }

    /** 地址合不合规矩：https、官网域名或它的子域名、默认端口、不带账号密码 */
    internal fun allowedUrl(url: HttpUrl, domain: String?, debugBase: HttpUrl? = null): Boolean {
        // 调试版的演示页：电脑上的假官网（正式版里 debugBase 一定是 null）
        if (debugBase != null && url.scheme == debugBase.scheme && url.host == debugBase.host && url.port == debugBase.port) return true
        if (domain == null || !url.isHttps || url.port != 443) return false
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) return false
        val host = url.host.lowercase()
        return host == domain || host.endsWith(".$domain")
    }

    internal fun isApk(url: HttpUrl): Boolean = url.encodedPath.endsWith(".apk", ignoreCase = true)

    /** 校验文件的地址：安装包地址后面加 .sha256（不带问号后面的参数） */
    internal fun checksumUrl(apk: HttpUrl): HttpUrl =
        apk.newBuilder().encodedPath(apk.encodedPath + ".sha256").query(null).fragment(null).build()

    /** 校验文件里第一个 64 位十六进制串（sha256sum 的格式“哈希  文件名”也行）；没有就是 null */
    internal fun parseChecksum(text: String?): String? =
        text?.split(' ', '\t', '\r', '\n', '*')?.firstOrNull { t -> t.length == 64 && t.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' } }
            ?.lowercase()

    /** 安装包在本机的文件名（取地址最后一段，只留安全的字符） */
    internal fun localName(apk: HttpUrl): String {
        val name = apk.pathSegments.lastOrNull().orEmpty().filter { it.isLetterOrDigit() && it.code < 128 || it in ".-_" }
        return if (name.length < 5 || !name.endsWith(".apk", ignoreCase = true)) "FatBeeProxy-update.apk" else name
    }

    private fun debugBase(): HttpUrl? =
        if (BuildConfig.DEBUG) FatbeeUpdate.debugSite?.toHttpUrlOrNull() else null

    private fun allowed(url: HttpUrl) = allowedUrl(url, allowedDomain(), debugBase())

    // ---------- 下载 ----------

    /**
     * 从 start 开始找安装包地址：本身就是 .apk 直接用；否则（例如 /download/android）跟着跳转找，
     * 每一跳都要合规矩，最后必须落在 .apk 上。
     */
    internal fun resolveApk(client: OkHttpClient, start: String, allowed: (HttpUrl) -> Boolean, session: Session = Session()): HttpUrl {
        var url = start.trim().toHttpUrlOrNull() ?: throw UpdateException(Failure.BAD_ADDRESS, "bad url")
        repeat(MAX_REDIRECTS + 1) {
            if (!allowed(url)) throw UpdateException(Failure.BAD_ADDRESS, url.host)
            if (isApk(url)) return url
            val next = try {
                session.track(client.newCall(Request.Builder().url(url).get().header("Cache-Control", "no-cache").build())).execute().use { resp ->
                    if (!resp.isRedirect) throw UpdateException(Failure.BAD_ADDRESS, "HTTP ${resp.code}")
                    resp.header("Location")?.let { url.resolve(it) }
                }
            } catch (e: UpdateException) {
                throw e
            } catch (e: IOException) {
                throw UpdateException(Failure.DOWNLOAD, e.message, e)
            }
            url = next ?: throw UpdateException(Failure.BAD_ADDRESS, "no location")
        }
        throw UpdateException(Failure.BAD_ADDRESS, "too many redirects")
    }

    internal fun fetchChecksum(client: OkHttpClient, apk: HttpUrl, session: Session = Session()): String {
        val text = try {
            session.track(client.newCall(Request.Builder().url(checksumUrl(apk)).get().header("Cache-Control", "no-cache").build())).execute().use { resp ->
                if (!resp.isSuccessful) throw UpdateException(Failure.CHECKSUM, "HTTP ${resp.code}")
                val body = resp.body ?: throw UpdateException(Failure.CHECKSUM, "empty")
                if (body.contentLength() > 4096) throw UpdateException(Failure.CHECKSUM, "checksum file too large")
                resp.peekBody(4096).string()
            }
        } catch (e: UpdateException) {
            throw e
        } catch (e: IOException) {
            throw UpdateException(Failure.DOWNLOAD, e.message, e)
        }
        return parseChecksum(text) ?: throw UpdateException(Failure.CHECKSUM, "no checksum in file")
    }

    /** 下载到 file（先写 .part，下完改名），边下边算 SHA-256，返回小写十六进制 */
    internal fun download(client: OkHttpClient, apk: HttpUrl, file: File, session: Session = Session(), progress: (Long, Long?) -> Unit): String {
        // 每次下载用自己的临时文件：取消后马上重来，旧的那次收尾时不会删掉新的这次正在写的文件
        val part = File(file.path + "." + System.nanoTime() + ".part")
        try {
            session.track(client.newCall(Request.Builder().url(apk).get().build())).execute().use { resp ->
                if (!resp.isSuccessful) throw UpdateException(Failure.DOWNLOAD, "HTTP ${resp.code}")
                val body = resp.body ?: throw UpdateException(Failure.DOWNLOAD, "empty")
                val total = body.contentLength().takeIf { it > 0 }
                if (total != null && total > MAX_APK_BYTES) throw UpdateException(Failure.DOWNLOAD, "apk too large")
                val digest = MessageDigest.getInstance("SHA-256")
                var done = 0L
                var lastReport = 0L
                progress(0, total)
                body.byteStream().use { input ->
                    part.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            if (session.cancelled.get()) throw IOException("cancelled")
                            val read = input.read(buffer)
                            if (read < 0) break
                            done += read
                            if (done > MAX_APK_BYTES) throw UpdateException(Failure.DOWNLOAD, "apk too large")
                            digest.update(buffer, 0, read)
                            output.write(buffer, 0, read)
                            val now = System.currentTimeMillis()
                            if (now - lastReport >= 200) { progress(done, total); lastReport = now }
                        }
                    }
                }
                if (total != null && done != total) throw UpdateException(Failure.DOWNLOAD, "incomplete download")
                progress(done, total)
                file.delete()
                if (!part.renameTo(file)) throw UpdateException(Failure.DOWNLOAD, "rename failed")
                return digest.digest().joinToString("") { "%02x".format(it) }
            }
        } catch (e: UpdateException) {
            throw e
        } catch (e: IOException) {
            throw UpdateException(Failure.DOWNLOAD, e.message, e)
        } finally {
            part.delete()
        }
    }

    /** 找地址 → 读校验值 → 下载 → 对校验值。对不上就删掉文件。返回本机安装包 */
    internal fun downloadVerified(
        client: OkHttpClient,
        start: String,
        folder: File,
        allowed: (HttpUrl) -> Boolean,
        session: Session = Session(),
        progress: (Long, Long?) -> Unit,
    ): File {
        val apk = resolveApk(client, start, allowed, session)
        val expected = fetchChecksum(client, apk, session)
        folder.mkdirs()
        val file = File(folder, localName(apk))
        val actual = download(client, apk, file, session, progress)
        if (actual != expected) {
            file.delete()
            throw UpdateException(Failure.CHECKSUM, "checksum mismatch")
        }
        return file
    }

    // ---------- 安卓这一头：看安装包、调起系统安装 ----------

    fun folder(context: Context): File = File(context.cacheDir, FOLDER)

    @Suppress("DEPRECATION")
    private fun info(pm: PackageManager, archive: File?, packageName: String): PackageInfo? {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        return runCatching {
            if (archive != null) pm.getPackageArchiveInfo(archive.path, flags) else pm.getPackageInfo(packageName, flags)
        }.getOrNull()
    }

    @Suppress("DEPRECATION")
    private fun certs(p: PackageInfo): Set<String> {
        val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            p.signingInfo?.let { if (it.hasMultipleSigners()) it.apkContentsSigners else it.signingCertificateHistory }
        } else {
            p.signatures
        }
        val md = MessageDigest.getInstance("SHA-256")
        return sigs.orEmpty().filterNotNull().map { s -> md.digest(s.toByteArray()).joinToString("") { "%02x".format(it) } }.toSet()
    }

    @Suppress("DEPRECATION")
    private fun code(p: PackageInfo): Long = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) p.longVersionCode else p.versionCode.toLong()

    /** 安装包是不是这个 App 的、比现在的新、签名一样 */
    private fun checkApk(context: Context, file: File) {
        val pm = context.packageManager
        val archive = info(pm, file, context.packageName) ?: throw UpdateException(Failure.BAD_APK, "unreadable apk")
        if (archive.packageName != context.packageName) throw UpdateException(Failure.BAD_APK, archive.packageName)
        val installed = info(pm, null, context.packageName) ?: return
        if (code(archive) <= code(installed)) throw UpdateException(Failure.NOT_NEWER, "${code(archive)} <= ${code(installed)}")
        val a = certs(archive)
        val b = certs(installed)
        // 有的手机读不出安装包里的证书：那就交给系统安装界面去查（签名不一样系统也会拒绝）
        if (a.isNotEmpty() && b.isNotEmpty() && a.intersect(b).isEmpty()) throw UpdateException(Failure.SIGNATURE)
    }

    /** 安卓 8 起要会员允许本 App“安装未知应用”（第一次升级时系统会问） */
    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    /** 调起系统安装界面。会员要自己点“安装” */
    fun install(context: Context, file: File): Boolean = try {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.cache", file)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    } catch (e: Exception) {
        LogUtil.e(AppConfig.TAG, "FatBee: open installer failed", e)
        false
    }

    // ---------- 给界面用 ----------

    /** “立即升级”：在后台下载、校验、检查安装包。进度和结果看 state */
    @Synchronized
    fun start(context: Context, v: AppVersion) {
        val app = context.applicationContext
        if (_state.value is State.Downloading || _state.value is State.Verifying) return
        current?.cancel()
        val session = Session()
        current = session
        fun publish(s: State) {
            if (current === session && !session.cancelled.get()) _state.value = s
        }
        _state.value = State.Downloading(v, 0, null)
        scope.launch {
            val folder = folder(app)
            val result = runCatching {
                folder.deleteRecursively()
                val file = downloadVerified(client, v.apkUrl ?: v.downloadUrl, folder, ::allowed, session) { done, total ->
                    publish(State.Downloading(v, done, total))
                }
                publish(State.Verifying(v))
                checkApk(app, file)
                file
            }
            if (session.cancelled.get()) {
                if (current === session || current == null) folder.deleteRecursively()
                return@launch
            }
            result.fold(
                onSuccess = { publish(State.Ready(v, it)) },
                onFailure = { e ->
                    LogUtil.e(AppConfig.TAG, "FatBee: update failed", e)
                    folder.deleteRecursively()
                    publish(State.Failed(v, (e as? UpdateException)?.failure ?: Failure.DOWNLOAD))
                },
            )
        }
    }

    /** “取消”：停下载，下了一半的文件删掉 */
    @Synchronized
    fun cancel() {
        current?.cancel()
        current = null
        _state.value = State.Idle
    }

    fun markLaunched() {
        (_state.value as? State.Ready)?.let { _state.value = it.copy(launched = true) }
    }

    fun markBrowserOpened() {
        (_state.value as? State.Failed)?.let { _state.value = it.copy(browserOpened = true) }
    }

    /** 安装界面调不起来：当失败处理 */
    fun installFailed() {
        (_state.value as? State.Ready)?.let { _state.value = State.Failed(it.version, Failure.INSTALL) }
    }

    /** 关掉弹窗。下好的安装包留着（会员可能等一下再装）；已经装上新版的话，下次打开时删掉 */
    fun dismiss() {
        if (_state.value is State.Downloading || _state.value is State.Verifying) return
        _state.value = State.Idle
    }

    /** 打开 App 时调用：缓存里留着的安装包不比现在新了（已经装上了），就删掉 */
    fun cleanUp(context: Context) {
        if (_state.value !is State.Idle) return
        val folder = folder(context)
        val files = folder.listFiles() ?: return
        val pm = context.packageManager
        val installed = info(pm, null, context.packageName)?.let(::code) ?: return
        val keep = files.any { f -> f.name.endsWith(".apk") && (info(pm, f, context.packageName)?.let(::code) ?: 0L) > installed }
        if (!keep) folder.deleteRecursively()
    }
}
