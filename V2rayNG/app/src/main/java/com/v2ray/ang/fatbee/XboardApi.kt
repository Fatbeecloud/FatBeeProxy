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

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.v2ray.ang.BuildConfig
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 面板返回的错误。httpCode 403 = 没登录或登录已过期。
 * code 是钱包接口给的错误代码（例如 order.price_changed）；body 是面板返回的原文（要从里面再取东西时用）。
 */
class XboardException(
    message: String,
    val httpCode: Int = 0,
    val code: String? = null,
    val body: String? = null,
) : IOException(message) {
    val isUnauthorized: Boolean get() = httpCode == 403
}

data class LoginResult(
    val authData: String,
    val isAdmin: Boolean,
)

/** /api/v1/user/getSubscribe 里 App 用得到的部分。流量单位是字节，时间是 unix 秒。 */
data class SubscribeInfo(
    val subscribeUrl: String,
    val email: String,
    val planName: String?,
    val upload: Long,
    val download: Long,
    val total: Long,
    val expiredAt: Long?,
    val resetDay: Int?,
    /** 订阅凭证（检查更新接口用）。旧版本存下的信息里没有这个字段 */
    val token: String? = null,
    /** 当前套餐编号（买流量补充包时用）。1.0 存下的信息里没有 */
    val planId: Int? = null,
    /** 当前套餐的流量补充包（面板 getSubscribe 的 packs.addon）；不卖就是 null */
    val addon: AddonPack? = null,
    /** 是不是试用套餐（试用不能买补充包） */
    val trial: Boolean = false,
    /** 手里的补充流量和流量包，每份一条。1.3.0 及以前存下的信息、旧面板没有（null） */
    val addons: List<AddonRecord>? = null,
    /** 当前套餐的权限组（找它在购买页属于哪一档） */
    val groupId: Int? = null,
) {
    val remaining: Long get() = (total - upload - download).coerceAtLeast(0)

    /** 剩余流量里，不过期流量包还剩多少（字节，已经算在 remaining 里） */
    val packRemaining: Long get() = addons.orEmpty().filter { it.dataPack }.sumOf { it.leftBytes }.coerceIn(0, remaining)

    /** 没有到期日、也不会重置：流量包会员 */
    val packHolder: Boolean get() = expiredAt == null && planId != null && addons.orEmpty().any { it.dataPack }
}

/** 手里的一份补充流量：还剩多少字节；dataPack = 不过期流量包 */
data class AddonRecord(val leftBytes: Long, val dataPack: Boolean)

/** 套餐外的一条线路：只有名字和协议类型，连不上，只用来显示 */
data class LockedServer(val name: String, val type: String)

/** 流量补充包：每份多少 GB、最多几份、人民币单价和外币单价（分） */
data class AddonPack(
    val priceCents: Long?,
    val unitGb: Int,
    val maxUnits: Int,
    val allowCoupon: Boolean,
    val allowBalance: Boolean,
    val foreignCents: Map<String, Long>,
    /** 什么时候作废：plan / month_first / month_purchase / never / year_first / year_purchase；旧面板、旧缓存没有（null） */
    val expiry: String? = null,
    /** 现在买的话哪天作废（unix 秒）；用完为止的没有 */
    val expiresAt: Long? = null,
) {
    /** 这个币种的单价（分）；没定价返回 null */
    fun unitCents(currency: String): Long? =
        if (currency == "CNY") priceCents?.takeIf { it > 0 } else foreignCents[currency]?.takeIf { it > 0 }
}

/** 面板公告。content 是 Markdown（App 里转成纯文字显示） */
data class Notice(
    val id: Long,
    val title: String,
    val content: String,
    val tags: List<String>,
    val createdAt: Long,
) {
    /** 后台给公告打上“弹窗”标签：打开 App 时弹出一次（跟 Xboard 网页规则一样） */
    val isPopup: Boolean get() = tags.any { it.trim() == "弹窗" }
}

/** 注册页要知道的面板设置（/api/v1/guest/comm/config） */
data class GuestConfig(
    val captcha: Boolean,
    val captchaType: String,
    val emailVerify: Boolean,
    val codeMinutes: Int,
    val inviteForce: Boolean,
    val tosUrl: String?,
) {
    /**
     * App 的人机验证小窗（面板的 /fatbee/app-captcha 页面）过得了的验证方式：
     * turnstile（Cloudflare 方块）和 pow（面板 2026-12-11 加的自建无感验证，页面自己在后台算，不出方块）。
     * 两种都是页面把结果当 token 交回 App，App 照旧放在 turnstile_token 里。别的方式（reCAPTCHA）App 过不了，只能去网页注册。
     */
    val captchaInApp: Boolean get() = captchaType == "turnstile" || captchaType == "pow"
}

/**
 * 一个可以下载的 App 版本。面板后台只给版本号和地址；官网的版本文件（FatbeeUpdate）还带内部版本号和更新说明。
 * 后面几项可以没有（旧版本存在手机里的记录、面板来的都没有），所以给了默认值、说明可以是 null。
 */
data class AppVersion(
    val version: String,
    val downloadUrl: String,
    val versionCode: Int = 0,
    val notesZh: String? = null,
    val notesEn: String? = null,
    /** 强制更新：现在不做，字段先留着，读出来不使用 */
    val force: Boolean = false,
    /**
     * 安装包本身的地址（官网版本文件 1.3.0 起的 apk 字段），一键升级从这里下载、旁边的 .sha256 核对。
     * 没有的话（旧文件、面板来的版本）一键升级就从 downloadUrl 跟着跳转找安装包。
     */
    val apkUrl: String? = null,
)

/**
 * Xboard 原版用户接口（登录、注册、订阅信息、公告、邀请码、检查更新）。
 * 都是阻塞调用，必须在后台线程里用。
 */
object XboardApi {

    private val client by lazy {
        OkHttpClient.Builder()
            .dns(FatbeeRelay.dns)   // “仅通官网备用节点”打开时，面板域名直接连备用机器
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            // 所有面板接口（注册、发验证码、登录、购买……）都从这里发：统一带上 App 名字、系统版本和手机型号
            .addInterceptor { chain ->
                chain.proceed(chain.request().newBuilder().header("User-Agent", FatbeeUserAgent.panel).build())
            }
            .build()
    }

    internal fun language(): String = FatbeeLang.current().header

    @Throws(IOException::class)
    fun login(email: String, password: String): LoginResult {
        val body = FormBody.Builder()
            .add("email", email)
            .add("password", password)
            .build()
        val request = Request.Builder()
            .url("$syncPanel/api/v1/passport/auth/login")
            .post(body)
            .header("Accept", "application/json")
            .header("Content-Language", language())
            .build()
        return execute(request, ::parseLogin)
    }

    /**
     * 自建无感验证：跟面板要一道题，当场算出答案，返回可以直接放进 turnstile_token 的字符串。
     * 面板没选这种验证方式时接口回 404（抛 XboardException）。在后台线程调用。
     */
    @Throws(IOException::class)
    fun powToken(): String {
        val request = Request.Builder()
            .url("${FatbeeConfig.PANEL_URL}/api/v1/guest/comm/powChallenge")
            .get()
            .header("Accept", "application/json")
            .header("Cache-Control", "no-store")
            .build()
        val challenge = execute(request, ::parsePowChallenge)
        val number = PowCaptcha.solve(challenge) ?: throw XboardException("Bad response")
        return PowCaptcha.token(challenge, number)
    }

    internal fun parsePowChallenge(text: String): PowCaptcha.Challenge {
        val data = dataObject(text)
        return PowCaptcha.Challenge(
            algorithm = data.str("algorithm").orEmpty(),
            challenge = data.str("challenge").orEmpty(),
            salt = data.str("salt").orEmpty(),
            maxNumber = runCatching { data.get("maxnumber").asInt }.getOrDefault(-1),
            signature = data.str("signature").orEmpty(),
        )
    }

    /** 注册页设置：要不要人机验证、要不要邮箱验证码、验证码几分钟有效 */
    @Throws(IOException::class)
    fun guestConfig(): GuestConfig {
        val request = Request.Builder()
            .url("${FatbeeConfig.PANEL_URL}/api/v1/guest/comm/config")
            .get()
            .header("Accept", "application/json")
            .header("Content-Language", language())
            .build()
        return execute(request, ::parseGuestConfig)
    }

    /**
     * 发注册验证码。password 一起带上：面板寄出的信里会多一个“完成注册”按钮（点了在网页上注册好）。
     * captchaToken 是人机验证小页面交回来的结果。
     */
    @Throws(IOException::class)
    fun sendEmailVerify(email: String, password: String?, captchaToken: String?) {
        val body = FormBody.Builder().add("email", email)
        if (!password.isNullOrEmpty()) body.add("password", password)
        if (!captchaToken.isNullOrEmpty()) body.add("turnstile_token", captchaToken)
        val request = Request.Builder()
            .url("${FatbeeConfig.PANEL_URL}/api/v1/passport/comm/sendEmailVerify")
            .post(body.build())
            .header("Accept", "application/json")
            .header("Content-Language", language())
            .build()
        execute(request) { }
    }

    /** 注册。成功直接拿到登录凭证（跟登录一样），新会员面板会自动送试用 */
    @Throws(IOException::class)
    fun register(email: String, password: String, emailCode: String, captchaToken: String? = null): LoginResult {
        val body = FormBody.Builder()
            .add("email", email)
            .add("password", password)
            .add("email_code", emailCode)
        if (!captchaToken.isNullOrEmpty()) body.add("turnstile_token", captchaToken)
        val request = Request.Builder()
            .url("${FatbeeConfig.PANEL_URL}/api/v1/passport/auth/register")
            .post(body.build())
            .header("Accept", "application/json")
            .header("Content-Language", language())
            .build()
        return execute(request, ::parseLogin)
    }

    /** 登录和同步线路用的那几个接口。调试版可以改连电脑上的假面板（见 DemoMainActivity 的 --es mock）；正式版永远是真面板 */
    private val syncPanel: String get() = FatbeeAppNotices.debugPanel?.takeIf { BuildConfig.DEBUG } ?: FatbeeConfig.PANEL_URL

    @Throws(IOException::class)
    fun getSubscribe(authData: String): SubscribeInfo {
        val request = Request.Builder()
            .url("$syncPanel/api/v1/user/getSubscribe")
            .get()
            .header("Accept", "application/json")
            .header("Content-Language", language())
            .header("Authorization", authData)
            .build()
        return execute(request, ::parseSubscribe)
    }

    /**
     * 拿一个 60 秒有效的“免密登录网页”链接，打开后直接进入会员中心的 page 页。
     * 面板返回的链接用的是后台设置的站点地址，这里统一换成 App 配置的面板地址，避免后台地址没设对时打不开。
     */
    @Throws(IOException::class)
    fun getQuickLoginUrl(authData: String, page: String): String {
        val body = FormBody.Builder().add("redirect", page).build()
        val request = Request.Builder()
            .url("${FatbeeConfig.PANEL_URL}/api/v1/passport/auth/getQuickLoginUrl")
            .post(body)
            .header("Accept", "application/json")
            .header("Authorization", authData)
            .build()
        return execute(request) { rewriteQuickLoginUrl(parseQuickLoginUrl(it), FatbeeConfig.PANEL_URL) }
    }

    internal fun <T> execute(request: Request, parse: (String) -> T): T {
        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw XboardException(parseErrorMessage(text) ?: "HTTP ${response.code}", response.code, parseErrorCode(text), text)
            }
            return parse(text)
        }
    }

    /** 钱包接口失败时的错误代码（{"status":"fail","code":"order.pending",...}）；原版接口没有 */
    internal fun parseErrorCode(text: String): String? = try {
        JsonParser.parseString(text).asJsonObject.get("code")?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotBlank() }
    } catch (_: Exception) {
        null
    }

    // ---------- 解析（单独拿出来，方便单元测试） ----------

    internal fun parseLogin(text: String): LoginResult {
        val data = dataObject(text)
        val authData = data.str("auth_data")
        if (authData.isNullOrBlank()) throw XboardException(parseErrorMessage(text) ?: "Login failed")
        return LoginResult(
            authData = authData,
            isAdmin = data.get("is_admin")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false,
        )
    }

    internal fun parseAddon(o: JsonObject): AddonPack? {
        val unitGb = o.long("unit_gb")?.toInt() ?: return null
        val foreign = o.get("foreign_cents")?.takeIf { it.isJsonObject }?.asJsonObject?.entrySet()
            ?.mapNotNull { (k, v) -> v.takeIf { it.isJsonPrimitive }?.let { runCatching { k to it.asLong }.getOrNull() } }
            ?.toMap().orEmpty()
        fun flag(key: String, default: Boolean) = o.get(key)?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asBoolean }.getOrNull() } ?: default
        return AddonPack(
            priceCents = o.long("price_cents"),
            unitGb = unitGb,
            maxUnits = (o.long("max_units")?.toInt() ?: 1).coerceAtLeast(1),
            allowCoupon = flag("allow_coupon", true),
            allowBalance = flag("allow_balance", true),
            foreignCents = foreign,
            expiry = o.str("expiry"),
            expiresAt = o.long("expires_at")?.takeIf { it > 0 },
        )
    }

    internal fun parseGuestConfig(text: String): GuestConfig {
        val data = dataObject(text)
        fun flag(key: String) = data.get(key)?.takeIf { it.isJsonPrimitive }?.let { p ->
            runCatching { p.asInt != 0 }.getOrNull() ?: runCatching { p.asBoolean }.getOrDefault(false)
        } ?: false
        return GuestConfig(
            captcha = flag("is_captcha"),
            captchaType = data.str("captcha_type").orEmpty(),
            emailVerify = flag("is_email_verify"),
            codeMinutes = data.long("signup_code_minutes")?.toInt()?.takeIf { it > 0 } ?: 15,
            inviteForce = flag("is_invite_force"),
            tosUrl = data.str("tos_url")?.trim()?.takeIf { it.startsWith("https://") || it.startsWith("http://") },
        )
    }

    /** 面板说“请先完成人机验证”（中、繁、英三种说法） */
    internal fun isCaptchaNeeded(message: String?): Boolean = message?.trim() in setOf(
        "Please complete the human verification first.", "请先完成人机验证", "請先完成人機驗證",
    )

    /** 面板说“邮箱已存在”（中、繁、英三种说法，含真实邮箱注册的别名提示） */
    internal fun isEmailTaken(message: String?): Boolean {
        val m = message?.trim().orEmpty()
        return m in setOf("Email already exists", "邮箱已在系统中存在", "郵箱已在系統中存在") ||
            m.startsWith("This email is already registered")
    }

    internal fun parseSubscribe(text: String): SubscribeInfo {
        val data = dataObject(text)
        val url = data.str("subscribe_url")
        if (url.isNullOrBlank()) throw XboardException("No subscription")
        val plan = data.get("plan")?.takeIf { it.isJsonObject }?.asJsonObject
        val packs = data.get("packs")?.takeIf { it.isJsonObject }?.asJsonObject
        return SubscribeInfo(
            subscribeUrl = url,
            email = data.str("email").orEmpty(),
            planName = plan?.str("name"),
            upload = data.long("u") ?: 0,
            download = data.long("d") ?: 0,
            total = data.long("transfer_enable") ?: 0,
            expiredAt = data.long("expired_at")?.takeIf { it > 0 },
            resetDay = data.long("reset_day")?.toInt(),
            token = data.str("token"),
            planId = data.long("plan_id")?.toInt()?.takeIf { it > 0 },
            addon = packs?.get("addon")?.takeIf { it.isJsonObject }?.asJsonObject?.let(::parseAddon),
            trial = packs?.get("trial")?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asBoolean }.getOrNull() } ?: false,
            addons = data.get("addons")?.takeIf { it.isJsonArray }?.asJsonArray?.mapNotNull { el ->
                val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                AddonRecord(
                    leftBytes = (o.long("left_bytes") ?: 0).coerceAtLeast(0),
                    dataPack = o.get("data_pack")?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asBoolean }.getOrNull() } ?: false,
                )
            },
            groupId = plan?.long("group_id")?.toInt(),
        )
    }

    @Throws(IOException::class)
    fun fetchNotices(authData: String): List<Notice> {
        val request = Request.Builder()
            .url("$syncPanel/api/v1/user/notice/fetch?current=1")
            .get()
            .header("Accept", "application/json")
            .header("Content-Language", language())
            .header("Authorization", authData)
            .build()
        return execute(request, ::parseNotices)
    }

    /** 套餐外的线路：只有名字和协议类型（显示成灰色、不能选）。旧面板没有这个接口，会抛异常 */
    @Throws(IOException::class)
    fun lockedServers(authData: String): List<LockedServer> {
        val request = Request.Builder()
            .url("$syncPanel/api/v1/user/server/locked")
            .get()
            .header("Accept", "application/json")
            .header("Content-Language", language())
            .header("Authorization", authData)
            .build()
        return execute(request, ::parseLockedServers)
    }

    internal fun parseLockedServers(text: String): List<LockedServer> {
        val root = try {
            JsonParser.parseString(text).asJsonObject
        } catch (e: Exception) {
            throw XboardException("Bad response")
        }
        val arr = root.get("data")?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val name = o.str("name")?.trim().orEmpty()
            if (name.isEmpty()) null else LockedServer(name, o.str("type").orEmpty())
        }
    }

    /** 面板后台“APP 设置”里的安卓版本号和下载地址；没填就返回 null */
    @Throws(IOException::class)
    fun getAndroidVersion(subscriptionToken: String): AppVersion? {
        val url = "$syncPanel/api/v1/client/app/getVersion".toHttpUrl().newBuilder()
            .addQueryParameter("token", subscriptionToken)
            .build()
        val request = Request.Builder().url(url).get().header("Accept", "application/json").build()
        return execute(request, ::parseAppVersion)
    }

    /**
     * 这个账号目前没用掉的邀请码（Xboard 原版 /user/invite/fetch，只返回未使用的）。
     * 跟网站“我的邀请”是同一个接口。
     */
    @Throws(IOException::class)
    fun fetchInviteCodes(authData: String): List<String> {
        val request = Request.Builder()
            .url("${FatbeeConfig.PANEL_URL}/api/v1/user/invite/fetch")
            .get()
            .header("Accept", "application/json")
            .header("Content-Language", language())
            .header("Authorization", authData)
            .build()
        return execute(request, ::parseInviteCodes)
    }

    /**
     * 生成邀请码（Xboard 原版 /user/invite/save）。
     * 面板可以在生成时加限制（例如每人每天 1 个），超出时抛出带面板提示的 XboardException。
     */
    @Throws(IOException::class)
    fun generateInviteCode(authData: String) {
        val request = Request.Builder()
            .url("${FatbeeConfig.PANEL_URL}/api/v1/user/invite/save")
            .get()
            .header("Accept", "application/json")
            .header("Content-Language", language())
            .header("Authorization", authData)
            .build()
        execute(request) { }
    }

    internal fun parseInviteCodes(text: String): List<String> {
        val codes = dataObject(text).get("codes")?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        return codes.mapNotNull { el ->
            val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val status = o.long("status") ?: 0L
            o.str("code")?.takeIf { it.isNotBlank() && status == 0L }
        }
    }

    /** 注册链接，跟网站“我的邀请”生成的一样 */
    fun inviteLink(code: String): String = FatbeeConfig.webUrl("register?code=$code")

    /** 公告列表：{"data":[{id,title,content,tags,created_at,...}],"total":n}（外面没有 status 包装） */
    internal fun parseNotices(text: String): List<Notice> {
        val root = try {
            JsonParser.parseString(text).asJsonObject
        } catch (e: Exception) {
            throw XboardException("Bad response")
        }
        val arr = root.get("data")?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val id = o.long("id") ?: return@mapNotNull null
            val tags = o.get("tags")?.takeIf { it.isJsonArray }?.asJsonArray
                ?.mapNotNull { t -> t.takeIf { it.isJsonPrimitive }?.asString }.orEmpty()
            Notice(
                id = id,
                title = o.str("title").orEmpty(),
                content = o.str("content").orEmpty(),
                tags = tags,
                createdAt = o.long("created_at") ?: 0L,
            )
        }
    }

    internal fun parseAppVersion(text: String): AppVersion? {
        val data = runCatching { dataObject(text) }.getOrNull() ?: return null
        val version = data.str("android_version")?.trim().orEmpty()
        val url = data.str("android_download_url")?.trim().orEmpty()
        if (version.isEmpty() || url.isEmpty()) return null
        return AppVersion(version, url)
    }

    /** 比较版本号：1.2.10 比 1.2.9 新；前面带 v、后面带 -beta 之类的都能比 */
    internal fun isNewer(remote: String, local: String): Boolean {
        fun parts(v: String) = v.trim().removePrefix("v").removePrefix("V")
            .split('.', '-', '_').map { p -> p.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val a = parts(remote)
        val b = parts(local)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    internal fun parseQuickLoginUrl(text: String): String {
        val root = try {
            JsonParser.parseString(text).asJsonObject
        } catch (e: Exception) {
            throw XboardException("Bad response")
        }
        val url = root.str("data")
        if (url.isNullOrBlank()) throw XboardException(root.str("message") ?: "Bad response")
        return url
    }

    /** 把 https://任意地址/#/login?verify=... 换成 面板地址/#/login?verify=... */
    internal fun rewriteQuickLoginUrl(url: String, panelUrl: String): String {
        val i = url.indexOf("/#/")
        return if (i >= 0 && panelUrl.isNotBlank()) panelUrl.trimEnd('/') + url.substring(i) else url
    }

    /** 失败时面板一般回 {"message": "..."}；表单校验失败回 {"message": "...", "errors": {...}} */
    internal fun parseErrorMessage(text: String): String? = try {
        val obj = JsonParser.parseString(text).asJsonObject
        val errors = obj.get("errors")?.takeIf { it.isJsonObject }?.asJsonObject
        val firstError = errors?.entrySet()?.firstOrNull()?.value?.let { v ->
            if (v.isJsonArray && v.asJsonArray.size() > 0) v.asJsonArray[0].asString else null
        }
        firstError ?: obj.str("message")?.takeIf { it.isNotBlank() }
    } catch (_: Exception) {
        null
    }

    internal fun dataObject(text: String): JsonObject {
        val root = try {
            JsonParser.parseString(text).asJsonObject
        } catch (e: Exception) {
            throw XboardException("Bad response")
        }
        return root.get("data")?.takeIf { it.isJsonObject }?.asJsonObject
            ?: throw XboardException(root.str("message") ?: "Bad response")
    }

    internal fun JsonObject.str(key: String): String? =
        get(key)?.takeIf(JsonElement::isJsonPrimitive)?.asString

    internal fun JsonObject.long(key: String): Long? =
        get(key)?.takeIf(JsonElement::isJsonPrimitive)?.let { runCatching { it.asLong }.getOrNull() }
}
