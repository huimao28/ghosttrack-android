package com.huimao.ghosttrack.data.username

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant

fun foundLinks(results: List<SiteResult>): String = results
    .filter { it.status == CheckStatus.FOUND }
    .joinToString("\n") { it.url }

fun textReport(username: String, category: String?, results: List<SiteResult>): String {
    val found = results.filter { it.status == CheckStatus.FOUND }
    return buildString {
        appendLine("GhostTrack username report")
        appendLine("Username: $username")
        appendLine("Category: ${category ?: "all"}")
        appendLine("Found: ${found.size}/${results.size}")
        appendLine()
        found.forEach { appendLine("${it.site.name}: ${it.url}") }
    }.trimEnd()
}

private val prettyJson = Json { prettyPrint = true }

fun jsonReport(username: String, category: String?, results: List<SiteResult>): String {
    val root = buildJsonObject {
        put("generator", "GhostTrack")
        put("generatedAt", Instant.now().toString())
        put("username", username)
        put("category", category ?: "all")
        put("results", buildJsonArray {
            results.forEach { result ->
                add(buildJsonObject {
                    put("site", result.site.name)
                    put("category", result.site.category)
                    put("status", result.status.name.lowercase())
                    put("url", result.url)
                    result.issue?.let { put("issue", it.name.lowercase()) }
                    result.httpCode?.let { put("httpCode", it) }
                })
            }
        })
    }
    return prettyJson.encodeToString(root)
}

fun csvReport(results: List<SiteResult>): String = buildString {
    appendLine("site,category,status,url,issue,http_code")
    results.forEach { result ->
        appendLine(
            listOf(
                result.site.name,
                result.site.category,
                result.status.name.lowercase(),
                result.url,
                result.issue?.name?.lowercase().orEmpty(),
                result.httpCode?.toString().orEmpty(),
            ).joinToString(",") { csvCell(it) },
        )
    }
}.trimEnd()

private fun csvCell(value: String): String =
    if (value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
        "\"${value.replace("\"", "\"\"")}\""
    } else {
        value
    }
