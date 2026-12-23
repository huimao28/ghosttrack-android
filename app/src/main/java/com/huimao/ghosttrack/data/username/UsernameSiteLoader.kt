package com.huimao.ghosttrack.data.username

import android.content.res.AssetManager
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import java.io.InputStream
import java.net.URI

private const val USERNAME_SITES_ASSET = "username_sites.json"
private const val USERNAME_SITES_CLASSPATH = "assets/$USERNAME_SITES_ASSET"

@Serializable
private data class SiteConfig(
    val name: String,
    val category: String,
    val urlTemplate: String,
    val probeUrlTemplate: String? = null,
    val usernameRegex: String? = null,
    val requestMethod: String = "GET",
    val requestPayload: JsonElement? = null,
    val headers: Map<String, String> = emptyMap(),
    val absentStatusCodes: List<Int> = emptyList(),
    val strategy: StrategyConfig,
)

@Serializable
private data class StrategyConfig(
    val type: String,
    val markers: List<String> = emptyList(),
)

/** Loads and validates the versioned-in-app username site catalogue. */
object UsernameSiteLoader {
    private val json = Json {
        ignoreUnknownKeys = false
        isLenient = false
    }

    @Volatile
    private var cachedSites: List<UsernameSite>? = null

    /** Android entry point. Invalid or unreadable assets return [fallback] as a whole. */
    fun load(
        assets: AssetManager,
        fallback: List<UsernameSite> = FALLBACK_USERNAME_SITES,
    ): List<UsernameSite> = load({ assets.open(USERNAME_SITES_ASSET) }, fallback)

    /** Cached Android entry point to avoid re-parsing the 462-site JSON on every screen/ViewModel. */
    fun loadCached(assets: AssetManager): List<UsernameSite> {
        cachedSites?.let { return it }
        return synchronized(this) {
            cachedSites ?: load(assets).also { cachedSites = it }
        }
    }

    /** Stream entry point kept independent of Android resources for local tests. */
    internal fun load(
        openStream: () -> InputStream,
        fallback: List<UsernameSite> = FALLBACK_USERNAME_SITES,
    ): List<UsernameSite> = try {
        openStream().bufferedReader(Charsets.UTF_8).use { parse(it.readText()) }
    } catch (_: Exception) {
        fallback
    }

    internal fun loadBundled(
        fallback: List<UsernameSite> = FALLBACK_USERNAME_SITES,
    ): List<UsernameSite> = load(
        openStream = {
            checkNotNull(UsernameSiteLoader::class.java.classLoader)
                .getResourceAsStream(USERNAME_SITES_CLASSPATH)
                ?: error("Missing $USERNAME_SITES_CLASSPATH")
        },
        fallback = fallback,
    )

    internal fun parse(content: String): List<UsernameSite> {
        val configs = json.decodeFromString<List<SiteConfig>>(content)
        require(configs.isNotEmpty()) { "Site catalogue must not be empty" }

        val sites = configs.mapIndexed { index, config -> config.toSite(index) }
        require(sites.map { it.name }.distinct().size == sites.size) {
            "Site names must be unique"
        }
        return sites
    }
}

private fun SiteConfig.toSite(index: Int): UsernameSite {
    val location = "Site entry $index"
    val normalizedName = name.trim()
    val normalizedCategory = category.trim()
    require(normalizedName.isNotEmpty()) { "$location has an empty name" }
    require(normalizedName == name) { "$location name has surrounding whitespace" }
    require(normalizedCategory.matches(Regex("[a-z][a-z0-9_-]*"))) {
        "$location has an invalid category"
    }
    validateTemplate(urlTemplate, location, "URL")
    probeUrlTemplate?.let { validateTemplate(it, location, "probe URL") }
    val placeholderCount = urlTemplate.countOccurrences("{}") +
        (probeUrlTemplate?.countOccurrences("{}") ?: 0) +
        (requestPayload?.toString()?.countOccurrences("{}") ?: 0)
    require(placeholderCount > 0) { "$location must contain a username placeholder" }
    usernameRegex?.let { pattern ->
        require(pattern.isNotBlank()) { "$location has an empty username regex" }
        try {
            Regex(pattern)
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("$location has an invalid username regex", e)
        }
    }
    require(requestMethod == "GET" || requestMethod == "POST") {
        "$location has an unsupported request method"
    }
    require(requestMethod == "POST" || requestPayload == null) {
        "$location GET request cannot have a payload"
    }
    headers.forEach { (name, value) ->
        require(name.isNotBlank() && value.isNotBlank()) { "$location has an invalid header" }
    }

    val checkStrategy = when (strategy.type) {
        "status_code" -> {
            require(strategy.markers.isEmpty()) { "$location status_code cannot have markers" }
            CheckStrategy.StatusCode
        }
        "missing_markers" -> CheckStrategy.MissingMarkers(strategy.validMarkers(location))
        "redirect_markers" -> CheckStrategy.RedirectMarkers(strategy.validMarkers(location))
        "response_status" -> {
            require(strategy.markers.isEmpty()) { "$location response_status cannot have markers" }
            CheckStrategy.ResponseStatus
        }
        else -> throw IllegalArgumentException("$location has unknown strategy '${strategy.type}'")
    }
    return UsernameSite(
        normalizedName,
        urlTemplate,
        checkStrategy,
        normalizedCategory,
        probeUrlTemplate,
        usernameRegex,
        requestMethod,
        requestPayload?.toString(),
        headers,
        absentStatusCodes.toSet(),
    )
}

private fun validateTemplate(template: String, location: String, label: String) {
    require(template.countOccurrences("{}") <= 1) {
        "$location $label cannot contain multiple {} placeholders"
    }
    val uri = URI(template.replace("{}", "username"))
    require(uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()) {
        "$location $label must use an absolute HTTPS URL"
    }
}

private fun StrategyConfig.validMarkers(location: String): List<String> {
    require(markers.isNotEmpty() && markers.all { it.isNotEmpty() }) {
        "$location marker strategy requires non-empty markers"
    }
    return markers
}

private fun String.countOccurrences(token: String): Int =
    windowed(token.length, 1).count { it == token }
