package com.huimao.ghosttrack.data.username

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UsernameReportTest {
    private val site = UsernameSite(
        name = "Example, Inc.",
        urlTemplate = "https://example.com/{}",
        strategy = CheckStrategy.StatusCode,
        category = "social",
    )

    private val results = listOf(
        SiteResult(site, CheckStatus.FOUND, "https://example.com/test"),
        SiteResult(
            site.copy(name = "Blocked"),
            CheckStatus.UNKNOWN,
            "https://example.com/test2",
            CheckIssue.BLOCKED,
            403,
        ),
        SiteResult(
            site.copy(name = "Skipped"),
            CheckStatus.SKIPPED,
            "https://example.com/invalid",
            CheckIssue.INVALID_USERNAME,
        ),
    )

    @Test
    fun `found links only includes matches`() {
        val output = foundLinks(results)
        assertTrue(output.contains("/test"))
        assertFalse(output.contains("/test2"))
    }

    @Test
    fun `csv escapes commas and includes issue`() {
        val output = csvReport(results)
        assertTrue(output.contains("\"Example, Inc.\""))
        assertTrue(output.contains("blocked,403"))
    }

    @Test
    fun `json includes metadata and structured results`() {
        val output = jsonReport("test", "social", results)
        assertTrue(output.contains("\"username\": \"test\""))
        assertTrue(output.contains("\"httpCode\": 403"))
    }

    @Test
    fun `text report only lists found profiles`() {
        val output = textReport("test", null, results)
        assertTrue(output.contains("Found: 1/3"))
        assertTrue(output.contains("Example, Inc."))
        assertFalse(output.contains("Blocked:"))
    }
}
