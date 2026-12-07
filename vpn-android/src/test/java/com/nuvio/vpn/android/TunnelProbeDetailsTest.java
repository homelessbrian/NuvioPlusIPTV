package com.nuvio.vpn.android;

import static org.junit.Assert.*;
import org.junit.Test;

public class TunnelProbeDetailsTest {
    private static final String CHECKS = "gstatic:dial_timeout,cloudflare:tls_timeout,trace:headers_timeout";

    @Test public void nativeFailureKeepsSummaryAndSafeChecksSeparate() {
        TunnelProbeDetails result = TunnelProbeDetails.parse("timeout|" + CHECKS);
        assertEquals("timeout", result.summary);
        assertEquals(CHECKS, result.checks);
        assertEquals("ok", TunnelProbeDetails.parse("ok").summary);
        assertNull(TunnelProbeDetails.parse("ok").checks);
    }

    @Test public void malformedOrIdentifyingNativeDetailsFailClosedWithoutEcho() {
        for (String wire : new String[]{null, "", "ok|" + CHECKS, "timeout|" + CHECKS + "|token",
                "timeout|https://private.example/profile-token", "http_099", "timeout+private-key",
                "timeout|" + CHECKS.replace("gstatic", "192.0.2.3"),
                "timeout|" + CHECKS.replace("tls_timeout", "tls_password"),
                "timeout|" + CHECKS.replace("cloudflare", "gstatic"),
                "timeout|" + CHECKS + ",trace:done_ok", new String(new char[257]).replace('\0', 'x')}) {
            TunnelProbeDetails result = TunnelProbeDetails.parse(wire);
            assertEquals("unavailable", result.summary);
            assertNull(result.checks);
        }
    }

    @Test public void existingSummaryAndBoundedStatusesRemainSupported() {
        for (String summary : new String[]{"connect+dns+invalid_body", "http_100", "http_403", "http_999", "handshake_unverified"})
            assertEquals(summary, TunnelProbeDetails.parse(summary).summary);
        assertEquals("cancelled", TunnelProbeDetails.parse("cancelled|gstatic:pending_cancelled,cloudflare:pending_cancelled,trace:pending_cancelled").summary);
        assertNull(TunnelProbeDetails.safeChecks(CHECKS.replace("dial_timeout", "dns_timeout")));
    }
}
