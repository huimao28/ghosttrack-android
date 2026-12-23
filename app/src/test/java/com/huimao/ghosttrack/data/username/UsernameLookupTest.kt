package com.huimao.ghosttrack.data.username

import java.io.ByteArrayInputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class UsernameLookupTest {

    private val statusSite =
        UsernameSite("Status", "https://example.com/{}", CheckStrategy.StatusCode)
    private val redirectSite = UsernameSite(
        "Redirect", "https://example.com/{}",
        CheckStrategy.RedirectMarkers(listOf("accounts/login")),
    )
    private val markerSite = UsernameSite(
        "Marker", "https://example.com/{}",
        CheckStrategy.MissingMarkers(listOf("User not found")),
    )

    @Test
    fun `statusCode 200 means found`() {
        assertEquals(
            CheckStatus.FOUND,
            evaluate(statusSite, 200, "https://example.com/u", null),
        )
    }

    @Test
    fun `statusCode 404 means not found`() {
        assertEquals(
            CheckStatus.NOT_FOUND,
            evaluate(statusSite, 404, "https://example.com/u", null),
        )
    }

    @Test
    fun `statusCode other means unknown`() {
        assertEquals(
            CheckStatus.UNKNOWN,
            evaluate(statusSite, 403, "https://example.com/u", null),
        )
        assertEquals(
            CheckStatus.UNKNOWN,
            evaluate(statusSite, 999, "https://example.com/u", null),
        )
    }

    @Test
    fun `redirect to login means not found`() {
        assertEquals(
            CheckStatus.NOT_FOUND,
            evaluate(
                redirectSite, 200,
                "https://www.instagram.com/accounts/login/?next=%2Fu%2F",
                null,
            ),
        )
    }

    @Test
    fun `redirect 200 at profile means found`() {
        assertEquals(
            CheckStatus.FOUND,
            evaluate(redirectSite, 200, "https://www.instagram.com/someuser/", null),
        )
    }

    @Test
    fun `marker in body means not found`() {
        assertEquals(
            CheckStatus.NOT_FOUND,
            evaluate(markerSite, 200, "https://example.com/u", "<html>User not found</html>"),
        )
    }

    @Test
    fun `marker 404 means not found even without body`() {
        assertEquals(
            CheckStatus.NOT_FOUND,
            evaluate(markerSite, 404, "https://example.com/u", null),
        )
    }

    @Test
    fun `marker clean 200 means found`() {
        assertEquals(
            CheckStatus.FOUND,
            evaluate(markerSite, 200, "https://example.com/u", "<html>profile page</html>"),
        )
    }

    @Test
    fun `telegram contact-marker means not found`() {
        val tg = USERNAME_SITES.first { it.name == "Telegram" }
        val body = """<meta property="og:title" content="Telegram: Contact @nosuchuser" />"""
        assertEquals(
            CheckStatus.NOT_FOUND,
            evaluate(tg, 200, "https://t.me/nosuchuser", body),
        )
    }

    @Test
    fun `telegram real display name means found`() {
        val tg = USERNAME_SITES.first { it.name == "Telegram" }
        val body = """<meta property="og:title" content="Pavel Durov" />"""
        assertEquals(
            CheckStatus.FOUND,
            evaluate(tg, 200, "https://t.me/durov", body),
        )
    }

    @Test
    fun `tiktok statusCode 10221 means not found`() {
        val tt = USERNAME_SITES.first { it.name == "TikTok" }
        assertEquals(
            CheckStatus.NOT_FOUND,
            evaluate(tt, 200, "https://www.tiktok.com/@x", """{"statusCode":10221}"""),
        )
        assertEquals(
            CheckStatus.FOUND,
            evaluate(tt, 200, "https://www.tiktok.com/@x", """{"nickname":"x"}"""),
        )
    }

    @Test
    fun `response status uses original redirect response`() {
        val site = statusSite.copy(strategy = CheckStrategy.ResponseStatus)
        assertEquals(CheckStatus.FOUND, evaluate(site, 204, "https://example.com/u", null))
        assertEquals(CheckStatus.NOT_FOUND, evaluate(site, 302, "https://example.com/u", null))
    }

    @Test
    fun `blocked status remains unknown`() {
        assertEquals(CheckStatus.UNKNOWN, evaluate(statusSite, 403, "https://example.com/u", null))
        assertEquals(CheckStatus.UNKNOWN, evaluate(statusSite, 429, "https://example.com/u", null))
    }

    @Test
    fun `site username regex can skip incompatible names without network`() {
        val site = statusSite.copy(usernameRegex = "^[a-z]+$")
        val result = UsernameChecker().checkOne(site, "not.valid")

        assertEquals(CheckStatus.SKIPPED, result.status)
        assertEquals(CheckIssue.INVALID_USERNAME, result.issue)
    }

    @Test
    fun `all sites have unique names and valid templates`() {
        val names = USERNAME_SITES.map { it.name }
        assertEquals(names.size, names.toSet().size)
        USERNAME_SITES.forEach { site ->
            val hasUsernamePlaceholder = site.urlTemplate.contains("{}") ||
                site.probeUrlTemplate?.contains("{}") == true ||
                site.requestPayload?.contains("{}") == true
            assertTrue("${site.name} 规则缺少用户名占位符", hasUsernamePlaceholder)
            assertTrue("${site.name} 模板不是 https", site.urlTemplate.startsWith("https://"))
            assertTrue("${site.name} 分类为空", site.category.isNotBlank())
        }
    }

    @Test
    fun `asset catalogue parses expanded site rules`() {
        val asset = File("src/main/assets/username_sites.json").readText()
        val parsed = UsernameSiteLoader.parse(asset)

        assertEquals(462, parsed.size)
        assertTrue(parsed.any { it.name == "GitLab" && it.probeUrlTemplate != null })
        assertTrue(parsed.any { it.name == "Reddit" && it.category == "social" })
        assertTrue(parsed.any { it.name == "Itch.io" && it.usernameRegex != null })
        assertTrue(parsed.any { it.name == "Discord" && it.requestMethod == "POST" })
        assertTrue(parsed.none { it.name.contains("Porn", ignoreCase = true) })
        assertEquals(parsed.size, parsed.map { it.name }.toSet().size)
    }

    @Test
    fun `invalid document falls back atomically`() {
        val sentinel = listOf(statusSite)
        val loaded = UsernameSiteLoader.load(
            openStream = { ByteArrayInputStream("not json".toByteArray()) },
            fallback = sentinel,
        )

        assertEquals(sentinel, loaded)
    }

    @Test
    fun `catalogue rejects invalid templates and duplicate names`() {
        val invalidTemplate = """[
            {"name":"Site","category":"social","urlTemplate":"http://example.com/user",
             "strategy":{"type":"status_code"}}
        ]"""
        assertParseFails(invalidTemplate)

        val duplicates = """[
            {"name":"Site","category":"social","urlTemplate":"https://a.example/{}",
             "strategy":{"type":"status_code"}},
            {"name":"Site","category":"social","urlTemplate":"https://b.example/{}",
             "strategy":{"type":"status_code"}}
        ]"""
        assertParseFails(duplicates)
    }

    @Test
    fun `catalogue rejects unknown strategy and empty markers`() {
        val unknown = """[
            {"name":"Site","category":"social","urlTemplate":"https://example.com/{}",
             "strategy":{"type":"magic"}}
        ]"""
        assertParseFails(unknown)

        val emptyMarkers = """[
            {"name":"Site","category":"social","urlTemplate":"https://example.com/{}",
             "strategy":{"type":"missing_markers","markers":[]}}
        ]"""
        assertParseFails(emptyMarkers)
    }

    @Test
    fun `server 5xx errors evaluate as unknown instead of not found`() {
        assertEquals(CheckStatus.UNKNOWN, evaluate(statusSite, 500, "https://example.com/u", null))
        assertEquals(CheckStatus.UNKNOWN, evaluate(statusSite, 502, "https://example.com/u", null))
        assertEquals(CheckStatus.UNKNOWN, evaluate(statusSite, 503, "https://example.com/u", null))
        val respSite = statusSite.copy(strategy = CheckStrategy.ResponseStatus)
        assertEquals(CheckStatus.UNKNOWN, evaluate(respSite, 503, "https://example.com/u", null))
    }

    @Test
    fun `buildTargetUrl encodes path and query safely while preserving subdomains`() {
        assertEquals(
            "https://example.com/users/john%20doe%2Fadmin",
            buildTargetUrl("https://example.com/users/{}", "john doe/admin"),
        )
        assertEquals(
            "https://example.com/search?u=john+doe%26a%3D1",
            buildTargetUrl("https://example.com/search?u={}", "john doe&a=1"),
        )
        assertEquals(
            "https://alice-1.itch.io",
            buildTargetUrl("https://{}.itch.io", "alice-1"),
        )
        assertTrue(isHostTemplateCompatible("https://{}.itch.io", "alice-1"))
        assertEquals(false, isHostTemplateCompatible("https://{}.itch.io", "bad user/name"))
    }

    @Test
    fun `escapeJsonValue escapes quotes and backslashes`() {
        assertEquals("a\\\"b\\\\c\\nd", escapeJsonValue("a\"b\\c\nd"))
    }

    @Test
    fun `readBoundedBody caps memory usage on oversized responses`() {
        val huge = "x".repeat(50_000)
        val body = okhttp3.ResponseBody.Companion.run { huge.toResponseBody(null) }
        val bounded = readBoundedBody(body, maxBytes = 1024L)
        assertEquals(1024, bounded?.length)
    }

    @Test
    fun `popular site preset matches bundled catalogue`() {
        val asset = File("src/main/assets/username_sites.json").readText()
        val parsed = UsernameSiteLoader.parse(asset)
        val matched = parsed.count { it.name in POPULAR_SITE_NAMES }
        assertTrue("Expected at least 30 popular sites in catalogue, found $matched", matched >= 30)
    }

    @Test
    fun `checkOne preserves per-site custom User-Agent header`() {
        var seenUa: String? = null
        val customClient = okhttp3.OkHttpClient.Builder()
            .addInterceptor { chain ->
                seenUa = chain.request().header("User-Agent")
                okhttp3.Response.Builder()
                    .request(chain.request())
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(okhttp3.ResponseBody.Companion.run { "ok".toResponseBody(null) })
                    .build()
            }
            .build()
        val site = statusSite.copy(headers = mapOf("User-Agent" to "CustomDesktopUA/1.0"))
        val result = UsernameChecker(client = customClient).checkOne(site, "alice")
        assertEquals(CheckStatus.FOUND, result.status)
        assertEquals("CustomDesktopUA/1.0", seenUa)
    }

    private fun assertParseFails(content: String) {
        try {
            UsernameSiteLoader.parse(content)
            fail("Expected site catalogue parsing to fail")
        } catch (_: Exception) {
            // Expected: malformed catalogues must never be partially accepted.
        }
    }
}
