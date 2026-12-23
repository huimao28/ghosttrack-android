package com.huimao.ghosttrack.data.username

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlin.coroutines.resume

/**
 * 用户名搜索：在一批站点上并发检查用户名是否存在。
 *
 * 判定策略是逐站点实测得出的（见 docs/CHECK_STRATEGIES.md），因为很多站点对不
 * 存在的用户名并不返回 404（返回 200、302 跳转到登录页等）。结果分四种：
 * FOUND（存在）、NOT_FOUND（不存在）、UNKNOWN（无法判断，如被反爬拦截）、SKIPPED（格式不适用）。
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
    /** 200=存在，3xx/4xx=不存在（401/403/429 及 5xx 判未知） */
    data object StatusCode : CheckStrategy

    /** 页面包含任一标记 => 不存在；404 => 不存在；200 且无标记 => 存在 */
    data class MissingMarkers(val markers: List<String>) : CheckStrategy

    /** 最终 URL 包含任一标记（如登录页） => 不存在；2xx => 存在 */
    data class RedirectMarkers(val markers: List<String>) : CheckStrategy

    /** 不跟随跳转；原始响应为 2xx 时存在，5xx 与拦截码判未知。 */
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
) {
    internal val compiledUsernameRegex: Regex? by lazy(LazyThreadSafetyMode.PUBLICATION) {
        usernameRegex?.let(::Regex)
    }
}

data class SiteResult(
    val site: UsernameSite,
    val status: CheckStatus,
    /** 实际打开的个人主页 URL */
    val url: String,
    val issue: CheckIssue? = null,
    val httpCode: Int? = null,
)

/** 精选常用站点集合，用于快速模式筛选与结果海报优先展示。 */
val POPULAR_SITE_NAMES: Set<String> = linkedSetOf(
    "GitHub", "Twitter", "X", "Instagram", "YouTube", "TikTok", "Reddit",
    "Telegram", "Discord", "LinkedIn", "GitLab", "Twitch", "Medium",
    "Pinterest", "Snapchat", "Bluesky", "threads", "Dribbble", "Behance",
    "SoundCloud", "Spotify", "Steam Community (User)", "Roblox", "Minecraft",
    "Substack", "BitBucket", "HackerNews", "Kaggle", "npm", "PyPi",
    "Docker Hub", "Hugging Face", "Codepen", "Patreon", "Linktree",
    "Keybase", "Gravatar", "Vimeo", "WordPress", "Itch.io", "ProductHunt",
    "Duolingo", "Chess", "Letterboxd", "MyAnimeList", "tumblr", "last.fm",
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

private const val MAX_BODY_BYTES = 1_048_576L // 1 MiB 上限，避免超大响应体导致 OOM
private val VALID_HOST_LABEL_CHARS = Regex("^[A-Za-z0-9._-]+$")

/**
 * 将模板中的 `{}` 替换为编码后的用户名：
 * - 主机名/子域名位置保持原样（需符合域名字符约束）
 * - Query 参数位置做标准 URL 表单编码
 * - Path 位置做 RFC 3986 路径段百分号编码
 */
internal fun buildTargetUrl(template: String, username: String): String {
    val placeholderIdx = template.indexOf("{}")
    if (placeholderIdx < 0) return template
    val schemeEnd = template.indexOf("://")
    val authorityStart = if (schemeEnd >= 0) schemeEnd + 3 else 0
    val authorityEnd = template.indexOfAny(charArrayOf('/', '?', '#'), startIndex = authorityStart)
        .let { if (it < 0) template.length else it }
    val queryStart = template.indexOf('?', startIndex = authorityEnd)

    val replacement = when {
        placeholderIdx < authorityEnd -> username
        queryStart >= 0 && placeholderIdx > queryStart ->
            URLEncoder.encode(username, StandardCharsets.UTF_8.name())
        else -> URLEncoder.encode(username, StandardCharsets.UTF_8.name())
            .replace("+", "%20")
            .replace("%2E", ".")
            .replace("%2D", "-")
            .replace("%5F", "_")
            .replace("%7E", "~")
    }
    return template.replace("{}", replacement)
}

internal fun isHostTemplateCompatible(template: String, username: String): Boolean {
    val placeholderIdx = template.indexOf("{}")
    if (placeholderIdx < 0) return true
    val schemeEnd = template.indexOf("://")
    val authorityStart = if (schemeEnd >= 0) schemeEnd + 3 else 0
    val authorityEnd = template.indexOfAny(charArrayOf('/', '?', '#'), startIndex = authorityStart)
        .let { if (it < 0) template.length else it }
    return if (placeholderIdx < authorityEnd) {
        VALID_HOST_LABEL_CHARS.matches(username) && !username.startsWith('-') && !username.endsWith('-')
    } else {
        true
    }
}

internal fun escapeJsonValue(value: String): String = buildString(value.length) {
    value.forEach { ch ->
        when (ch) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\b' -> append("\\b")
            '\u000C' -> append("\\f")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (ch < ' ') {
                append("\\u%04x".format(ch.code))
            } else {
                append(ch)
            }
        }
    }
}

internal fun readBoundedBody(body: ResponseBody?, maxBytes: Long = MAX_BODY_BYTES): String? {
    if (body == null) return null
    val source = body.source()
    val buffer = Buffer()
    var remaining = maxBytes
    while (remaining > 0L) {
        val read = source.read(buffer, minOf(remaining, 8192L))
        if (read == -1L) break
        remaining -= read
    }
    val charset = body.contentType()?.charset(StandardCharsets.UTF_8) ?: StandardCharsets.UTF_8
    return buffer.readString(charset)
}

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
): CheckStatus = if (code == 401 || code == 403 || code == 429 || code in 500..599) {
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
        code in 300..499 -> CheckStatus.NOT_FOUND
        else -> CheckStatus.UNKNOWN
    }
    CheckStrategy.ResponseStatus -> when {
        code in 200..299 -> CheckStatus.FOUND
        code in 300..499 -> CheckStatus.NOT_FOUND
        else -> CheckStatus.UNKNOWN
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
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val original = chain.request()
            val builder = original.newBuilder()
            if (original.header("User-Agent") == null) {
                builder.header("User-Agent", BROWSER_UA)
            }
            if (original.header("Accept-Language") == null) {
                builder.header("Accept-Language", "en-US,en;q=0.9")
            }
            chain.proceed(builder.build())
        }
        .build()
    private val noRedirectClient: OkHttpClient = this.client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    private fun validateAndBuildRequest(
        site: UsernameSite,
        normalizedUsername: String,
    ): Pair<String, Pair<Request, OkHttpClient>?> {
        val url = buildTargetUrl(site.urlTemplate, normalizedUsername)
        val regex = site.compiledUsernameRegex
        if (regex != null && !regex.matches(normalizedUsername)) {
            return url to null
        }
        val probeTemplate = site.probeUrlTemplate ?: site.urlTemplate
        if (!isHostTemplateCompatible(site.urlTemplate, normalizedUsername) ||
            !isHostTemplateCompatible(probeTemplate, normalizedUsername)
        ) {
            return url to null
        }
        val probeUrl = buildTargetUrl(probeTemplate, normalizedUsername)
        val requestBuilder = Request.Builder().url(probeUrl)
        site.headers.forEach { (name, value) -> requestBuilder.header(name, value) }
        val request = when (site.requestMethod) {
            "POST" -> {
                val payload = site.requestPayload.orEmpty()
                    .replace("{}", escapeJsonValue(normalizedUsername))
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
        return url to (request to requestClient)
    }

    private fun handleResponse(site: UsernameSite, url: String, response: Response): SiteResult {
        val finalUrl = response.request.url.toString()
        // 只有需要正文标记的策略才流式读取有限字节的正文，避免下载超大页面
        val body = if (site.strategy is CheckStrategy.MissingMarkers) {
            readBoundedBody(response.body)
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
        return SiteResult(site, status, url, issue, response.code)
    }

    private fun mapFailure(site: UsernameSite, url: String, e: Throwable): SiteResult {
        val issue = when (e) {
            is SocketTimeoutException -> CheckIssue.TIMEOUT
            is UnknownHostException -> CheckIssue.DNS
            is SSLException -> CheckIssue.TLS
            else -> CheckIssue.NETWORK
        }
        return SiteResult(site, CheckStatus.UNKNOWN, url, issue)
    }

    /** 阻塞式检查单个站点（保留以兼容单测与同步调用）。 */
    fun checkOne(site: UsernameSite, username: String): SiteResult {
        val normalizedUsername = username.trim()
        val (url, requestAndClient) = try {
            validateAndBuildRequest(site, normalizedUsername)
        } catch (_: IllegalArgumentException) {
            return SiteResult(site, CheckStatus.SKIPPED, site.urlTemplate.replace("{}", normalizedUsername), CheckIssue.INVALID_USERNAME)
        }
        if (requestAndClient == null) {
            return SiteResult(site, CheckStatus.SKIPPED, url, CheckIssue.INVALID_USERNAME)
        }
        val (request, requestClient) = requestAndClient
        return try {
            requestClient.newCall(request).execute().use { response ->
                handleResponse(site, url, response)
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            mapFailure(site, url, e)
        }
    }

    /** 可立即中断的挂起式单站点检查，取消协程时会立刻中止底层 OkHttp Call。 */
    suspend fun checkOneSuspend(site: UsernameSite, username: String): SiteResult {
        val normalizedUsername = username.trim()
        val (url, requestAndClient) = try {
            validateAndBuildRequest(site, normalizedUsername)
        } catch (_: IllegalArgumentException) {
            return SiteResult(site, CheckStatus.SKIPPED, site.urlTemplate.replace("{}", normalizedUsername), CheckIssue.INVALID_USERNAME)
        }
        if (requestAndClient == null) {
            return SiteResult(site, CheckStatus.SKIPPED, url, CheckIssue.INVALID_USERNAME)
        }
        val (request, requestClient) = requestAndClient
        val call = requestClient.newCall(request)
        return suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) {
                        cont.resume(mapFailure(site, url, e))
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = try {
                        response.use { handleResponse(site, url, it) }
                    } catch (e: Exception) {
                        mapFailure(site, url, e)
                    }
                    if (cont.isActive) {
                        cont.resume(result)
                    }
                }
            })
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
                    checkOneSuspend(site, username).also(onEach)
                }
            }
        }.awaitAll()
    }
}
