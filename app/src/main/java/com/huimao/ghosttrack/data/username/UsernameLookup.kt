package com.huimao.ghosttrack.data.username

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.UnknownHostException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

/**
 * 用户名搜索：在一批站点上并发检查用户名是否存在。
 *
 * 判定策略是逐站点实测得出的（见 docs/CHECK_STRATEGIES.md），因为很多站点对不
 * 存在的用户名并不返回 404（返回 200、302 跳转到登录页等）。结果分三种：
 * FOUND（存在）、NOT_FOUND（不存在）、UNKNOWN（无法判断，如被反爬拦截）。
 */

enum class CheckStatus { FOUND, NOT_FOUND, UNKNOWN, SKIPPED }

enum class CheckIssue {
    TIMEOUT,
    DNS,
    TLS,
    BLOCKED,
    RATE_LIMITED,
    HTTP_ERROR,
    NETWORK,
    INVALID_USERNAME,
}

sealed interface CheckStrategy {
    /** 200=存在，404=不存在，其它=未知 */
    data object StatusCode : CheckStrategy

    /** 页面包含任一标记 => 不存在；404 => 不存在；200 且无标记 => 存在 */
    data class MissingMarkers(val markers: List<String>) : CheckStrategy

    /** 最终 URL 包含任一标记（如登录页） => 不存在；2xx => 存在 */
    data class RedirectMarkers(val markers: List<String>) : CheckStrategy

    /** 不跟随跳转；原始响应为 2xx 时存在。 */
    data object ResponseStatus : CheckStrategy
}

data class UsernameSite(
    val name: String,
    /** '{}' 会被替换为用户名 */
    val urlTemplate: String,
    val strategy: CheckStrategy,
    /** Stable, non-localized category identifier from username_sites.json. */
    val category: String = "uncategorized",
    /** Optional endpoint used only for detection; results still open [urlTemplate]. */
    val probeUrlTemplate: String? = null,
    /** Optional full-match regular expression for usernames accepted by this site. */
    val usernameRegex: String? = null,
    val requestMethod: String = "GET",
    val requestPayload: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val absentStatusCodes: Set<Int> = emptySet(),
)

data class SiteResult(
    val site: UsernameSite,
    val status: CheckStatus,
    /** 实际打开的个人主页 URL */
    val url: String,
    val issue: CheckIssue? = null,
    val httpCode: Int? = null,
)

/**
 * Last-known-good catalogue used only when the packaged asset cannot be read or validated.
 * Keeping the fallback preserves search behavior even if an APK is packaged incorrectly.
 */
internal val FALLBACK_USERNAME_SITES: List<UsernameSite> = listOf(
    UsernameSite("GitHub", "https://api.github.com/users/{}", CheckStrategy.StatusCode, "developer"),
    UsernameSite("X", "https://x.com/{}", CheckStrategy.StatusCode, "social"),
    UsernameSite("Instagram", "https://www.instagram.com/{}/", CheckStrategy.RedirectMarkers(listOf("accounts/login")), "social"),
    UsernameSite("TikTok", "https://www.tiktok.com/@{}", CheckStrategy.MissingMarkers(listOf("\"statusCode\":10221")), "social"),
    UsernameSite("YouTube", "https://www.youtube.com/@{}", CheckStrategy.StatusCode, "video"),
    UsernameSite("Facebook", "https://www.facebook.com/{}", CheckStrategy.RedirectMarkers(listOf("/login", "login.php")), "social"),
    UsernameSite("Snapchat", "https://www.snapchat.com/@{}", CheckStrategy.StatusCode, "social"),
    UsernameSite("Telegram", "https://t.me/{}", CheckStrategy.MissingMarkers(listOf("Telegram: Contact @")), "messaging"),
    UsernameSite("Pinterest", "https://www.pinterest.com/{}/", CheckStrategy.MissingMarkers(listOf("User not found")), "social"),
    UsernameSite("Tumblr", "https://www.tumblr.com/{}", CheckStrategy.StatusCode, "blogging"),
    UsernameSite("Dribbble", "https://www.dribbble.com/{}", CheckStrategy.StatusCode, "design"),
    UsernameSite("SoundCloud", "https://soundcloud.com/{}", CheckStrategy.StatusCode, "audio"),
    UsernameSite("Quora", "https://www.quora.com/profile/{}", CheckStrategy.StatusCode, "knowledge"),
    UsernameSite("Behance", "https://www.behance.net/{}", CheckStrategy.StatusCode, "design"),
    UsernameSite("LinkedIn", "https://www.linkedin.com/in/{}", CheckStrategy.StatusCode, "professional"),
)

/** Asset-backed catalogue; transparently falls back to the last-known-good definitions. */
val USERNAME_SITES: List<UsernameSite> = UsernameSiteLoader.loadBundled()

/**
 * 纯判定逻辑（无网络），可单元测试。
 *
 * @param code HTTP 状态码（跟随跳转后）
 * @param finalUrl 跟随跳转后的最终 URL
 * @param body 响应正文（仅 MissingMarkers 策略需要，可为 null）
 */
fun evaluate(
    site: UsernameSite,
    code: Int,
    finalUrl: String,
    body: String?,
): CheckStatus = if (code == 401 || code == 403 || code == 429) {
    CheckStatus.UNKNOWN
} else when (val strategy = site.strategy) {
    is CheckStrategy.RedirectMarkers -> when {
        strategy.markers.any { finalUrl.contains(it, ignoreCase = true) } -> CheckStatus.NOT_FOUND
        code in 200..299 -> CheckStatus.FOUND
        else -> CheckStatus.UNKNOWN
    }
    is CheckStrategy.MissingMarkers -> when {
        code == 404 -> CheckStatus.NOT_FOUND
        body != null && strategy.markers.any { body.contains(it) } -> CheckStatus.NOT_FOUND
        code in 200..299 -> CheckStatus.FOUND
        else -> CheckStatus.UNKNOWN
    }
    CheckStrategy.StatusCode -> when {
        code in 200..299 -> CheckStatus.FOUND
        code in 300..599 -> CheckStatus.NOT_FOUND
        else -> CheckStatus.UNKNOWN
    }
    CheckStrategy.ResponseStatus -> when (code) {
        in 200..299 -> CheckStatus.FOUND
        else -> CheckStatus.NOT_FOUND
    }
}

private const val BROWSER_UA =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36"

class UsernameChecker(
    private val parallelism: Int = 12,
    client: OkHttpClient? = null,
) {
    private val client: OkHttpClient = client ?: OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(15, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val withUa = chain.request().newBuilder()
                .header("User-Agent", BROWSER_UA)
                .header("Accept-Language", "en-US,en;q=0.9")
                .build()
            chain.proceed(withUa)
        }
        .build()
    private val noRedirectClient: OkHttpClient = this.client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    /** 阻塞式检查单个站点。 */
    fun checkOne(site: UsernameSite, username: String): SiteResult {
        val normalizedUsername = username.trim()
        val url = site.urlTemplate.replace("{}", normalizedUsername)
        site.usernameRegex?.let { pattern ->
            if (!Regex(pattern).matches(normalizedUsername)) {
                return SiteResult(
                    site,
                    CheckStatus.SKIPPED,
                    url,
                    CheckIssue.INVALID_USERNAME,
                )
            }
        }
        val probeUrl = (site.probeUrlTemplate ?: site.urlTemplate)
            .replace("{}", normalizedUsername)
        return try {
            val requestBuilder = Request.Builder().url(probeUrl)
            site.headers.forEach { (name, value) -> requestBuilder.header(name, value) }
            val request = when (site.requestMethod) {
                "POST" -> {
                    val payload = site.requestPayload.orEmpty()
                        .replace("{}", normalizedUsername)
                    requestBuilder.post(
                        payload.toRequestBody("application/json".toMediaType()),
                    ).build()
                }
                else -> requestBuilder.get().build()
            }
            val requestClient = if (site.strategy == CheckStrategy.ResponseStatus) {
                noRedirectClient
            } else {
                client
            }
            requestClient.newCall(request).execute().use { response ->
                val finalUrl = response.request.url.toString()
                // 只有需要正文标记的策略才读 body，避免下载无用大页面
                val body = if (site.strategy is CheckStrategy.MissingMarkers) {
                    response.body?.string()?.take(2_000_000)
                } else {
                    null
                }
                val status = if (response.code in site.absentStatusCodes) {
                    CheckStatus.NOT_FOUND
                } else {
                    evaluate(site, response.code, finalUrl, body)
                }
                val issue = if (status == CheckStatus.UNKNOWN) {
                    when (response.code) {
                        401, 403 -> CheckIssue.BLOCKED
                        429 -> CheckIssue.RATE_LIMITED
                        else -> CheckIssue.HTTP_ERROR
                    }
                } else {
                    null
                }
                SiteResult(site, status, url, issue, response.code)
            }
        } catch (e: Exception) {
            val issue = when (e) {
                is SocketTimeoutException -> CheckIssue.TIMEOUT
                is UnknownHostException -> CheckIssue.DNS
                is SSLException -> CheckIssue.TLS
                else -> CheckIssue.NETWORK
            }
            SiteResult(site, CheckStatus.UNKNOWN, url, issue)
        }
    }

    /** 并发检查全部站点，每完成一个回调一次。 */
    suspend fun checkAll(
        username: String,
        sites: List<UsernameSite> = USERNAME_SITES,
        onEach: (SiteResult) -> Unit = {},
    ): List<SiteResult> = coroutineScope {
        val semaphore = Semaphore(parallelism)
        sites.map { site ->
            async(Dispatchers.IO) {
                semaphore.withPermit {
                    checkOne(site, username).also(onEach)
                }
            }
        }.awaitAll()
    }
}
