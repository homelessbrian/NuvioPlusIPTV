package com.nuvio.tv.livetv.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportRedactionTest {
    @Test fun removesSignedUrlsAndCredentialsFromErrors() {
        val safe = redactReportText(
            "HTTP 403 https://user:pass@example.test/live/user/password/123?sig=secret " +
                "token=private password=hidden"
        )
        listOf("user:pass", "example.test", "secret", "private", "hidden").forEach {
            assertFalse(safe.contains(it))
        }
        assertTrue(safe.contains("HTTP 403"))
    }

    @Test fun removesAuthorizationAndCookies() {
        val safe = redactReportText("Authorization: Bearer abc123\nCookie: sid=xyz456")
        assertFalse(safe.contains("abc123"))
        assertFalse(safe.contains("xyz456"))
    }

    @Test fun removesQuotedJsonCredentials() {
        val safe = redactReportText("""{"token":"abc123","password":"xyz456"}""")
        assertFalse(safe.contains("abc123"))
        assertFalse(safe.contains("xyz456"))
    }
}
