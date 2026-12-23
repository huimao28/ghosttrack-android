package com.huimao.ghosttrack.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IntentTargetParserTest {

    @Test
    fun `routes IPv4, IPv6 and domains to IP lookup`() {
        assertEquals(IncomingLookup(LookupKind.IP, "8.8.8.8"), IntentTargetParser.parse("8.8.8.8"))
        assertEquals(
            IncomingLookup(LookupKind.IP, "2001:4860:4860::8888"),
            IntentTargetParser.parse("2001:4860:4860::8888"),
        )
        assertEquals(
            IncomingLookup(LookupKind.IP, "github.com"),
            IntentTargetParser.parse("https://github.com/huimao28"),
        )
    }

    @Test
    fun `routes phone numbers to phone lookup`() {
        assertEquals(
            IncomingLookup(LookupKind.PHONE, "+86 138-0013-8000"),
            IntentTargetParser.parse("+86 138-0013-8000"),
        )
        assertEquals(
            IncomingLookup(LookupKind.PHONE, "13800138000"),
            IntentTargetParser.parse("13800138000"),
        )
    }

    @Test
    fun `routes handles and plain text to username search`() {
        assertEquals(
            IncomingLookup(LookupKind.USERNAME, "octocat"),
            IntentTargetParser.parse("@octocat"),
        )
        assertEquals(
            IncomingLookup(LookupKind.USERNAME, "johndoe_123"),
            IntentTargetParser.parse("  johndoe_123\nsecond line"),
        )
    }

    @Test
    fun `ignores empty or blank input`() {
        assertNull(IntentTargetParser.parse(null))
        assertNull(IntentTargetParser.parse("   \n  "))
    }
}
