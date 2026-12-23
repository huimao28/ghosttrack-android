package com.huimao.ghosttrack.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.InetAddress
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

/**
 * IP 信息查询：数据源为免费的 ipwho.is（HTTPS，无需 key）。
 * 本机 IP 通过 api.ipify.org 获取；支持直接输入 IPv4/IPv6、域名或 URL。
 */
@Serializable
data class IpWhoIsResponse(
    val ip: String = "",
    val success: Boolean = false,
    val message: String? = null,
    val type: String = "",
    val continent: String = "",
    @SerialName("continent_code") val continentCode: String = "",
    val country: String = "",
    @SerialName("country_code") val countryCode: String = "",
    val region: String = "",
    @SerialName("region_code") val regionCode: String = "",
    val city: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    @SerialName("is_eu") val isEu: Boolean? = null,
    val postal: String? = null,
    @SerialName("calling_code") val callingCode: String? = null,
    val capital: String? = null,
    val borders: String? = null,
    val flag: FlagInfo? = null,
    val connection: ConnectionInfo? = null,
    val timezone: TimezoneInfo? = null,
)

@Serializable
data class FlagInfo(
    val img: String = "",
    val emoji: String = "",
    @SerialName("emoji_unicode") val emojiUnicode: String = "",
)

@Serializable
data class ConnectionInfo(
    val asn: Long? = null,
    val org: String? = null,
    val isp: String? = null,
    val domain: String? = null,
)

@Serializable
data class TimezoneInfo(
    val id: String = "",
    val abbr: String = "",
    @SerialName("is_dst") val isDst: Boolean? = null,
    val offset: Long? = null,
    val utc: String = "",
    @SerialName("current_time") val currentTime: String? = null,
)

@Serializable
private data class MyIpResponse(val ip: String = "")

/**
 * IP 质量检测结果（数据源：ip-api.com 免费接口，HTTP）。
 *
 * - hosting=true → 机房/数据中心 IP
 * - proxy=true → 疑似代理 / VPN / 出口中转
 * - mobile=true → 移动网络
 * - 原生 IP / 纯净度均为基于上述标记的本地启发式估算，仅供参考，
 *   不是专业风控评分。
 */
@Serializable
data class IpApiQualityResponse(
    val status: String = "",
    val message: String? = null,
    val query: String = "",
    val proxy: Boolean = false,
    val hosting: Boolean = false,
    val mobile: Boolean = false,
)

enum class NetworkType { DATACENTER, MOBILE, RESIDENTIAL }

data class IpQuality(
    val proxy: Boolean,
    val hosting: Boolean,
    val mobile: Boolean,
) {
    /** 网络类型（UI 层映射到多语言文案） */
    fun networkType(): NetworkType = when {
        hosting -> NetworkType.DATACENTER
        mobile -> NetworkType.MOBILE
        else -> NetworkType.RESIDENTIAL
    }

    /** 原生 IP（估算）：非机房且非代理 */
    fun isNative(): Boolean = !hosting && !proxy

    /** 纯净度估算分：100 起步，机房 -50，代理 -30，移动 -10 */
    fun purityScore(): Int = (100 -
        (if (hosting) 50 else 0) -
        (if (proxy) 30 else 0) -
        (if (mobile) 10 else 0)).coerceAtLeast(0)
}

data class ResolvedIpTarget(
    val ip: String,
    val resolvedFromHost: String? = null,
)

class IpLookup(private val client: OkHttpClient = defaultClient()) {

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        isLenient = true
    }

    /**
     * 规范化输入：支持纯 IPv4/IPv6、域名或带协议/路径的 URL。
     * 若输入为域名，则通过系统 DNS 解析为 IP。
     */
    fun resolveTarget(rawInput: String): Result<ResolvedIpTarget> = runCatching {
        val candidate = extractHostOrIp(rawInput)
        if (candidate.isEmpty()) throw IllegalArgumentException("Empty target")
        if (isIpLiteral(candidate)) {
            ResolvedIpTarget(ip = candidate)
        } else {
            val resolved = InetAddress.getByName(candidate).hostAddress
                ?: throw IOException("DNS resolution returned empty address")
            ResolvedIpTarget(ip = resolved, resolvedFromHost = candidate)
        }
    }

    /** 查询指定 IP，失败时 Result 携带异常信息。 */
    fun lookup(ip: String): Result<IpWhoIsResponse> = runCatching {
        val encoded = encodePathSegment(ip.trim())
        val request = Request.Builder()
            .url("https://ipwho.is/$encoded")
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val info = parseResponse(response.body?.string().orEmpty())
            if (!info.success) throw IOException(info.message ?: "Lookup failed")
            info
        }
    }

    /** 获取本机出口 IP。 */
    fun myIp(): Result<String> = runCatching {
        val request = Request.Builder()
            .url("https://api.ipify.org?format=json")
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val ip = json.decodeFromString<MyIpResponse>(response.body?.string().orEmpty()).ip
            if (ip.isBlank()) throw IOException("Empty response")
            ip
        }
    }

    /** 纯解析逻辑，供单元测试使用。 */
    fun parseResponse(body: String): IpWhoIsResponse =
        json.decodeFromString(IpWhoIsResponse.serializer(), body)

    /**
     * IP 质量检测：机房 / 代理 / 移动网络标记。
     * 注意 ip-api.com 免费档仅支持 HTTP（已通过 network_security_config 仅对该域名放行明文）。
     */
    fun quality(ip: String): Result<IpQuality> = runCatching {
        val encoded = encodePathSegment(ip.trim())
        val request = Request.Builder()
            .url("http://ip-api.com/json/$encoded?fields=status,message,query,proxy,hosting,mobile")
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            parseQuality(response.body?.string().orEmpty())
        }
    }

    /** 纯解析逻辑，供单元测试使用。 */
    fun parseQuality(body: String): IpQuality {
        val q = json.decodeFromString(IpApiQualityResponse.serializer(), body)
        if (q.status != "success") throw IOException(q.message ?: "Quality check failed")
        return IpQuality(proxy = q.proxy, hosting = q.hosting, mobile = q.mobile)
    }

    companion object {
        private val IPV4_REGEX = Regex(
            "^((25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)$",
        )
        private val IPV6_CHARS_REGEX = Regex("^[0-9a-fA-F:]+$")

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .build()

        fun isIpLiteral(value: String): Boolean {
            val trimmed = value.trim().removeSurrounding("[", "]")
            if (IPV4_REGEX.matches(trimmed)) return true
            return trimmed.contains(':') && trimmed.count { it == ':' } >= 2 && IPV6_CHARS_REGEX.matches(trimmed)
        }

        fun extractHostOrIp(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return ""
            if (isIpLiteral(trimmed)) return trimmed.removeSurrounding("[", "]")
            val parsedHost = runCatching {
                val withScheme = if ("://" in trimmed) trimmed else "https://$trimmed"
                URI(withScheme).host
            }.getOrNull()
            return (parsedHost ?: trimmed).removeSurrounding("[", "]").trimEnd('.')
        }

        private fun encodePathSegment(value: String): String =
            URLEncoder.encode(value, StandardCharsets.UTF_8.name())
                .replace("+", "%20")
                .replace("%3A", ":")
                .replace("%2E", ".")
    }
}

fun ipTextReport(
    info: IpWhoIsResponse,
    quality: IpQuality? = null,
    resolvedFromHost: String? = null,
): String = buildString {
    appendLine("GhostTrack IP report")
    resolvedFromHost?.let { appendLine("Host: $it") }
    appendLine("IP: ${info.ip}")
    if (info.type.isNotBlank()) appendLine("Type: ${info.type}")
    val location = listOf(info.city, info.region, info.country)
        .filter { it.isNotBlank() }
        .joinToString(", ")
    if (location.isNotBlank()) appendLine("Location: $location")
    info.connection?.let { conn ->
        conn.asn?.let { appendLine("ASN: AS$it") }
        conn.org?.takeIf { it.isNotBlank() }?.let { appendLine("Org: $it") }
        conn.isp?.takeIf { it.isNotBlank() }?.let { appendLine("ISP: $it") }
    }
    info.timezone?.id?.takeIf { it.isNotBlank() }?.let { tz ->
        val utc = info.timezone.utc.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
        appendLine("Timezone: $tz$utc")
    }
    if (info.latitude != null && info.longitude != null) {
        appendLine("Coordinates: ${info.latitude}, ${info.longitude}")
    }
    quality?.let { q ->
        appendLine("Network: ${q.networkType().name.lowercase()}")
        appendLine("Proxy/VPN: ${q.proxy}")
        appendLine("Native (est.): ${q.isNative()}")
        appendLine("Purity (est.): ${q.purityScore()}/100")
    }
}.trimEnd()
