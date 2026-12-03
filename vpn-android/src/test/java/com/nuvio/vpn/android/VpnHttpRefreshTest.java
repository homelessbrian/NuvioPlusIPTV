package com.nuvio.vpn.android;

import static org.junit.Assert.*;

import com.nuvio.vpn.core.StreamRoutePolicy.Route;
import com.nuvio.vpn.core.VpnPreferences;
import java.io.IOException;
import java.lang.reflect.Field;
import java.util.concurrent.TimeUnit;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public final class VpnHttpRefreshTest {
    private static final String MARKER = "X-Nuvio-Vpn-Refresh";

    @Test public void markerIsPrivateToPlainHttpProxyExchanges() {
        Request original = new Request.Builder().url("http://fixture.invalid/guide")
                .header("If-None-Match", "fixture-etag").build();
        Request marked = VpnHttpClient.refreshRequest(original, Route.TUNNEL);
        assertEquals("1", marked.header(MARKER));
        assertEquals("fixture-etag", marked.header("If-None-Match"));
        assertNull(original.header(MARKER));
        Request https = marked.newBuilder().url("https://fixture.invalid/guide").build();
        assertNull(VpnHttpClient.refreshRequest(https, Route.TUNNEL).header(MARKER));
        assertNull(VpnHttpClient.refreshRequest(marked, Route.DIRECT).header(MARKER));
        assertSame(original, VpnHttpClient.refreshRequest(original, Route.DIRECT));
    }

    @Test public void refreshWaitsForKnownProfileAndRetainsTheConfiguredTimeouts() throws Exception {
        android.content.Context context = RuntimeEnvironment.getApplication();
        VpnPlaybackProtection.initialize(context);
        VpnPlaybackProtection.setActiveUserProfile(1);
        new AndroidVpnSettings(context).save(VpnPreferences.defaults());
        VpnPlaybackProtection.settings();

        OkHttpClient baseline = new OkHttpClient.Builder()
                .readTimeout(4, TimeUnit.MINUTES).callTimeout(10, TimeUnit.MINUTES).build();
        VpnHttpClient refresh = VpnHttpClient.wrapForRefresh(baseline);
        Field active = VpnPlaybackProtection.class.getDeclaredField("activeUserProfile");
        active.setAccessible(true);
        active.setInt(null, 0);
        try {
            assertThrows(IOException.class, refresh::routedClient);
        } finally {
            VpnPlaybackProtection.setActiveUserProfile(1);
            VpnPlaybackProtection.settings();
        }

        OkHttpClient routed = refresh.routedClient();
        assertSame(routed, refresh.routedClient());
        assertEquals(baseline.readTimeoutMillis(), routed.readTimeoutMillis());
        assertEquals(baseline.callTimeoutMillis(), routed.callTimeoutMillis());
    }
}
