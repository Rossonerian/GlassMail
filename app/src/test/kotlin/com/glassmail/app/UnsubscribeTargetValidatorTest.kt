package com.glassmail.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UnsubscribeTargetValidatorTest {
    @Test
    fun acceptsPublicHttpsWithOneClickPost() {
        val target = UnsubscribeTargetValidator.parse(
            header = "<https://lists.example.com/unsubscribe?id=42>",
            postHeader = "List-Unsubscribe=One-Click",
        )
        assertEquals(
            UnsubscribeTarget.Https(
                url = "https://lists.example.com/unsubscribe?id=42",
                host = "lists.example.com",
            ),
            target,
        )
    }

    @Test
    fun rejectsUnsafeHttpsTargets() {
        val invalid = listOf(
            "http://example.com/unsub",
            "ftp://example.com/unsub",
            "javascript:alert(1)",
            "file:///etc/passwd",
            "https://user:pass@example.com/unsub",
            "https://user@example.com/unsub",
            "https://127.0.0.1/unsub",
            "https://192.168.1.10/unsub",
            "https://[::1]/unsub",
            "https://[2001:db8::1]/unsub",
            "https://2130706433/unsub",
            "https://0x7f000001/unsub",
            "https://0x7f.0.0.1/unsub",
            "https://0177.0.0.1/unsub",
            "https://017700000001/unsub",
            "https://127.1/unsub",
            "https://localhost/unsub",
            "https://sub.localhost/unsub",
            "https://printer.local/unsub",
            "https://api.internal/unsub",
            "https://intranet/unsub",
            "https://example.com/unsub\nX-Injected: true",
            "https://example.com/unsub\u0000",
            "https://example.com/unsub\u007F",
        )

        invalid.forEach { url ->
            assertNull("Expected rejection for $url", UnsubscribeTargetValidator.validateHttps(url))
        }
    }

    @Test
    fun mailtoReturnsOnlyAddressAndSubject() {
        val target = UnsubscribeTargetValidator.parse(
            header = "<mailto:unsub@news.example.com?subject=Leave%20List&body=Ignore&cc=other@example.com>",
            postHeader = null,
        )
        assertEquals(
            UnsubscribeTarget.Mailto(
                address = "unsub@news.example.com",
                subject = "Leave List",
            ),
            target,
        )
    }

    @Test
    fun rejectsMalformedOrControlCharMailto() {
        assertNull(UnsubscribeTargetValidator.parseMailto("mailto:bad@localhost?subject=hi"))
        assertNull(UnsubscribeTargetValidator.parseMailto("mailto:bad@example.local?subject=hi"))
        assertNull(UnsubscribeTargetValidator.parseMailto("mailto:bad@example.com\n?subject=hi"))
        assertNull(UnsubscribeTargetValidator.parseMailto("mailto:not-an-email"))
    }

    @Test
    fun mailtoKeepsPlusInAddress() {
        val target = UnsubscribeTargetValidator.parseMailto("mailto:list+id42@example.com?subject=stop+now")
        assertEquals(UnsubscribeTarget.Mailto("list+id42@example.com", "stop+now"), target)
    }
}
