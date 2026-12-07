package com.nuvio.vpn.android;

/** Accept only fixed diagnostic labels/tokens from the native probe, never error text. */
final class TunnelProbeDetails {
    private static final String[] LABELS = {"gstatic", "cloudflare", "trace"};
    private static final String[] PHASES = {"pending", "dial", "tls", "headers", "body", "done"};
    final String summary, checks;

    private TunnelProbeDetails(String summary, String checks) {
        this.summary = summary;
        this.checks = checks;
    }

    static TunnelProbeDetails parse(String wire) {
        if (wire == null || wire.length() > 256) return unavailable();
        int separator = wire.indexOf('|');
        String summary = separator < 0 ? wire : wire.substring(0, separator);
        if (!summaryAllowed(summary)) return unavailable();
        if (separator < 0) return new TunnelProbeDetails(summary, null);
        // Successful readiness is the exact native string "ok", never a diagnostic prefix.
        if ("ok".equals(summary) || wire.indexOf('|', separator + 1) >= 0) return unavailable();
        String checks = wire.substring(separator + 1);
        return checksAllowed(checks) ? new TunnelProbeDetails(summary, checks) : unavailable();
    }

    static String safeSummary(String summary) { return summaryAllowed(summary) ? summary : null; }
    static String safeChecks(String checks) { return checksAllowed(checks) ? checks : null; }

    private static boolean summaryAllowed(String summary) {
        if (summary == null || summary.isEmpty() || summary.length() > 96) return false;
        String[] parts = summary.split("\\+", -1);
        if (parts.length > LABELS.length) return false;
        for (String part : parts) if (!outcomeAllowed(part)) return false;
        return true;
    }

    private static boolean checksAllowed(String checks) {
        if (checks == null || checks.length() > 224) return false;
        String[] parts = checks.split(",", -1);
        if (parts.length != LABELS.length) return false;
        for (int index = 0; index < parts.length; index++) {
            String prefix = LABELS[index] + ":";
            if (!parts[index].startsWith(prefix)) return false;
            String detail = parts[index].substring(prefix.length());
            boolean allowed = false;
            for (String phase : PHASES) {
                String phasePrefix = phase + "_";
                if (detail.startsWith(phasePrefix) && outcomeAllowed(detail.substring(phasePrefix.length()))) {
                    allowed = true;
                    break;
                }
            }
            if (!allowed) return false;
        }
        return true;
    }

    private static boolean outcomeAllowed(String outcome) {
        switch (outcome) {
            case "ok": case "timeout": case "cancelled": case "dns": case "connect":
            case "tls": case "io": case "invalid_body": case "http_status": case "unavailable": case "handshake_unverified":
                return true;
            default:
                return outcome.matches("http_[1-9][0-9]{2}");
        }
    }

    private static TunnelProbeDetails unavailable() { return new TunnelProbeDetails("unavailable", null); }
}
