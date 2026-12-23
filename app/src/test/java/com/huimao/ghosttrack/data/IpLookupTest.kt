package com.huimao.ghosttrack.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class IpLookupTest {

    private val lookup = IpLookup()

    @Test
    fun `parses full ipwhois sample response`() {
        val info = lookup.parseResponse(SAMPLE_JSON)
        assertTrue(info.success)
        assertEquals("8.8.8.8", info.ip)
        assertEquals("IPv4", info.type)
        assertEquals("North America", info.continent)
        assertEquals("United States", info.country)
        assertEquals("US", info.countryCode)
        assertEquals("California", info.region)
        assertEquals("San Jose", info.city)
        assertEquals(37.3393939, info.latitude!!, 1e-6)
        assertEquals(-121.8949553, info.longitude!!, 1e-6)
        assertEquals("95025", info.postal)
        assertEquals("1", info.callingCode)
        assertEquals("🇺🇸", info.flag?.emoji)
        assertEquals(15169L, info.connection?.asn)
        assertEquals("Google LLC", info.connection?.org)
        assertEquals("Google LLC", info.connection?.isp)
        assertEquals("America/Los_Angeles", info.timezone?.id)
        assertEquals("PDT", info.timezone?.abbr)
        assertEquals("-07:00", info.timezone?.utc)
    }

    @Test
    fun `parses failure response`() {
        val info = lookup.parseResponse("""{"success":false,"message":"Invalid IP address"}""")
        assertFalse(info.success)
        assertEquals("Invalid IP address", info.message)
    }

    @Test
    fun `tolerates missing optional fields`() {
        val info = lookup.parseResponse("""{"ip":"1.1.1.1","success":true}""")
        assertTrue(info.success)
        assertEquals("1.1.1.1", info.ip)
        assertEquals("", info.country)
        assertNull(info.latitude)
        assertNull(info.connection)
        assertNull(info.timezone)
    }

    @Test
    fun `parses ip-api quality response`() {
        val body = """{"status":"success","query":"8.8.8.8","isp":"Google LLC","org":"Google Public DNS","as":"AS15169 Google LLC","mobile":false,"proxy":true,"hosting":true}"""
        val q = lookup.parseQuality(body)
        assertTrue(q.hosting)
        assertTrue(q.proxy)
        assertFalse(q.mobile)
        assertEquals(NetworkType.DATACENTER, q.networkType())
        assertFalse(q.isNative())
        assertEquals(20, q.purityScore())
    }

    @Test
    fun `residential ip scores high`() {
        val q = IpQuality(proxy = false, hosting = false, mobile = false)
        assertEquals(NetworkType.RESIDENTIAL, q.networkType())
        assertTrue(q.isNative())
        assertEquals(100, q.purityScore())
    }

    @Test
    fun `mobile ip is native but slightly less pure`() {
        val q = IpQuality(proxy = false, hosting = false, mobile = true)
        assertEquals(NetworkType.MOBILE, q.networkType())
        assertTrue(q.isNative())
        assertEquals(90, q.purityScore())
    }

    @Test
    fun `quality failure response throws`() {
        try {
            lookup.parseQuality("""{"status":"fail","message":"invalid query"}""")
            fail("expected IOException")
        } catch (e: java.io.IOException) {
            assertEquals("invalid query", e.message)
        }
    }

    @Test
    fun `detects IPv4 and IPv6 literals and extracts host from URLs`() {
        assertTrue(IpLookup.isIpLiteral("8.8.8.8"))
        assertTrue(IpLookup.isIpLiteral("2001:4860:4860::8888"))
        assertTrue(IpLookup.isIpLiteral("[2001:4860:4860::8888]"))
        assertFalse(IpLookup.isIpLiteral("999.1.1.1"))
        assertFalse(IpLookup.isIpLiteral("github.com"))

        assertEquals("github.com", IpLookup.extractHostOrIp("https://github.com/huimao28/ghosttrack-android"))
        assertEquals("example.com", IpLookup.extractHostOrIp("example.com:443/path"))
        assertEquals("8.8.8.8", IpLookup.extractHostOrIp(" 8.8.8.8 "))
        assertEquals("2001:4860:4860::8888", IpLookup.extractHostOrIp("[2001:4860:4860::8888]"))
    }

    @Test
    fun `formats shareable ip text report`() {
        val info = lookup.parseResponse(SAMPLE_JSON)
        val report = ipTextReport(info, IpQuality(proxy = false, hosting = true, mobile = false), "dns.google")
        assertTrue(report.contains("Host: dns.google"))
        assertTrue(report.contains("IP: 8.8.8.8"))
        assertTrue(report.contains("ASN: AS15169"))
        assertTrue(report.contains("Purity (est.): 50/100"))
    }

    companion object {
        // 真实抓取的 https://ipwho.is/8.8.8.8 返回（已精简空白）
        private const val SAMPLE_JSON = """{"ip":"8.8.8.8","success":true,"type":"IPv4","continent":"North America","continent_code":"NA","country":"United States","country_code":"US","region":"California","region_code":"CA","city":"San Jose","latitude":37.3393939,"longitude":-121.8949553,"is_eu":false,"postal":"95025","calling_code":"1","capital":"Washington D.C.","borders":"CA,MX","flag":{"img":"https://cdn.ipwhois.io/flags/us.svg","emoji":"🇺🇸","emoji_unicode":"U+1F1FA U+1F1F8"},"connection":{"asn":15169,"org":"Google LLC","isp":"Google LLC","domain":"google.com"},"timezone":{"id":"America/Los_Angeles","abbr":"PDT","is_dst":true,"offset":-25200,"utc":"-07:00"},"readme":"https://ipwhois.io/docs"}"""
    }
}
