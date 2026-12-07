package com.nuvio.vpn.android;

import static org.junit.Assert.*;

import android.content.Context;
import android.net.Uri;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.HttpDataSource;
import androidx.media3.datasource.TransferListener;
import com.nuvio.vpn.core.ProtectionMode;
import com.nuvio.vpn.core.VpnPreferences;
import java.io.IOException;
import java.lang.reflect.Field;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;

/** The observer cannot become a second routing/settings gate or duplicate host delegation. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public final class VpnObservedDataSourceTest {
    private final VpnPreferences protectedMode = new VpnPreferences(ProtectionMode.HTTP_ONLY, "bb6c6284-1068-444a-a239-70090a64771b");
    private ExecutorService io;
    private Context context;

    @Before public void setup() throws Exception {
        context = RuntimeEnvironment.getApplication();
        io = Executors.newSingleThreadExecutor();
        VpnPlaybackProtection.initialize(context);
        Field worker = VpnPlaybackProtection.class.getDeclaredField("worker"); worker.setAccessible(true);
        ((ExecutorService) worker.get(null)).submit(() -> {}).get(2, TimeUnit.SECONDS);
        set("cachedSettings", protectedMode);
        VpnPlaybackDiagnostics.INSTANCE.resetConnection();
        assertNull(sample());
        ShadowSystemClock.advanceBy(Duration.ofMillis(1));
    }

    @After public void cleanup() throws Exception {
        set("application", context);
        io.shutdownNow();
    }

    @Test public void createsOneTransportAndDelegatesEachListenerAndPropertyCallOnce() {
        Fake data = new Fake();
        int[] creates = {0}, defaults = {0};
        Map<String, String> headers = Collections.singletonMap("X-Synthetic", "one");
        HttpDataSource.Factory upstream = new HttpDataSource.Factory() {
            @Override public HttpDataSource createDataSource() { creates[0]++; return data; }
            @Override public HttpDataSource.Factory setDefaultRequestProperties(Map<String, String> value) {
                assertSame(headers, value); defaults[0]++; return this;
            }
        };
        HttpDataSource.Factory observed = VpnDataSources.observe(upstream);
        assertSame(observed, observed.setDefaultRequestProperties(headers));
        HttpDataSource source = observed.createDataSource();
        source.addTransferListener(new TransferListener() {
            @Override public void onTransferInitializing(DataSource s, DataSpec d, boolean n) { }
            @Override public void onTransferStart(DataSource s, DataSpec d, boolean n) { }
            @Override public void onBytesTransferred(DataSource s, DataSpec d, boolean n, int b) { }
            @Override public void onTransferEnd(DataSource s, DataSpec d, boolean n) { }
        });
        source.setRequestProperty("X-Test", "value");
        source.clearRequestProperty("X-Test");
        source.clearAllRequestProperties();
        assertEquals(1, creates[0]); assertEquals(1, defaults[0]);
        assertEquals(1, data.listeners); assertEquals(1, data.properties);
        assertEquals(1, data.clears); assertEquals(1, data.clearAll);
        assertEquals(206, source.getResponseCode());
        assertSame(data.headers, source.getResponseHeaders());
    }

    @Test public void observesOneBodyWithoutReadingSettingsOrStartingAnExtraGate() throws Exception {
        // Settings/request gating would fail with no application. The host transport owns it.
        set("application", null);
        Fake data = new Fake();
        HttpDataSource source = VpnDataSources.observe(factory(data)).createDataSource();
        onIo(() -> {
            assertEquals(3, source.open(spec()));
            assertEquals(spec().uri, source.getUri());
            byte[] body = new byte[3];
            assertEquals(3, source.read(body, 0, body.length));
            assertArrayEquals(new byte[] {1, 2, 3}, body);
            assertEquals(-1, source.read(body, 0, body.length));
            assertEquals(-1, source.read(body, 0, body.length));
            source.close(); return null;
        });
        String line = nextSample();
        assertTrue(line, line.contains("media_opens=1"));
        assertTrue(line, line.contains("media_bytes=3"));
        assertTrue(line, line.contains("media_eof=1"));
        assertTrue(line, line.contains("media_sources=0"));
        assertTrue(line, line.contains("gate_max_ms=0"));
        assertEquals(1, data.opens); assertEquals(1, data.closes);
        assertFalse(line, line.contains("private.example"));
    }

    @Test public void upstreamOpenReadAndCloseFailuresRetainTheirIdentityAndRetireCounters() throws Exception {
        Fake denied = new Fake(); denied.openFailure = error(false);
        HttpDataSource first = VpnDataSources.observe(factory(denied)).createDataSource();
        onIo(() -> { assertSame(denied.openFailure, assertThrows(HttpDataSource.HttpDataSourceException.class, () -> first.open(spec()))); first.close(); return null; });
        Fake broken = new Fake(); broken.readFailure = error(true); broken.closeFailure = error(false);
        HttpDataSource second = VpnDataSources.observe(factory(broken)).createDataSource();
        onIo(() -> {
            second.open(spec());
            assertSame(broken.readFailure, assertThrows(HttpDataSource.HttpDataSourceException.class, () -> second.read(new byte[3], 0, 3)));
            assertSame(broken.closeFailure, assertThrows(HttpDataSource.HttpDataSourceException.class, second::close));
            return null;
        });
        String line = nextSample();
        assertTrue(line, line.contains("media_opens=2"));
        assertTrue(line, line.contains("media_open_fail=1"));
        assertTrue(line, line.contains("media_read_fail=1"));
        assertTrue(line, line.contains("media_timeouts=1"));
        assertTrue(line, line.contains("media_sources=0"));
        assertTrue(line, line.contains("media_opening=0"));
    }

    @Test public void upstreamCanInitializeUnknownSettingsWithoutAFalseRedirectOrExtraRequest() throws Exception {
        set("cachedSettings", null);
        Fake data = new Fake(); data.initializeSettings = true;
        HttpDataSource source = VpnDataSources.observe(factory(data)).createDataSource();
        onIo(() -> { source.open(spec()); source.read(new byte[3], 0, 3); source.close(); return null; });
        String line = nextSample();
        assertTrue(line, line.contains("media_opens=1"));
        assertTrue(line, line.contains("media_bytes=3"));
        assertTrue(line, line.contains("media_redirect_protected=0"));
        assertEquals(1, data.opens);
    }

    private String nextSample() { ShadowSystemClock.advanceBy(Duration.ofSeconds(10)); return sample(); }
    private static String sample() { return VpnPlaybackDiagnostics.INSTANCE.sample(100, 10, 1, "HTTP_ONLY", "wireguard", "WAITING", 10_000); }
    private static DataSpec spec() { return new DataSpec(Uri.parse("http://private.example/stream?token=never-log")); }
    private static HttpDataSource.HttpDataSourceException error(boolean timeout) {
        return HttpDataSource.HttpDataSourceException.createForIOException(timeout ? new SocketTimeoutException("synthetic") : new IOException("synthetic"), spec(), HttpDataSource.HttpDataSourceException.TYPE_OPEN);
    }
    private <T> T onIo(Callable<T> work) throws Exception { return io.submit(work).get(3, TimeUnit.SECONDS); }
    private static void set(String name, Object value) throws Exception {
        Field field = VpnPlaybackProtection.class.getDeclaredField(name); field.setAccessible(true); field.set(null, value);
    }
    private static HttpDataSource.Factory factory(Fake value) {
        return new HttpDataSource.Factory() {
            @Override public HttpDataSource createDataSource() { return value; }
            @Override public HttpDataSource.Factory setDefaultRequestProperties(Map<String, String> headers) { return this; }
        };
    }
    private final class Fake implements HttpDataSource {
        int opens, reads, closes, listeners, properties, clears, clearAll;
        boolean initializeSettings;
        final Map<String, List<String>> headers = Collections.singletonMap("X-Response", Collections.singletonList("synthetic"));
        HttpDataSourceException openFailure, readFailure, closeFailure;
        @Override public long open(DataSpec request) throws HttpDataSourceException {
            opens++;
            if (openFailure != null) throw openFailure;
            if (initializeSettings) try { set("cachedSettings", protectedMode); } catch (Exception failure) { throw new AssertionError(failure); }
            return 3;
        }
        @Override public int read(byte[] buffer, int offset, int length) throws HttpDataSourceException {
            if (readFailure != null) throw readFailure;
            if (reads++ > 0) return -1;
            buffer[offset] = 1; buffer[offset + 1] = 2; buffer[offset + 2] = 3; return 3;
        }
        @Override public void close() throws HttpDataSourceException { closes++; if (closeFailure != null) throw closeFailure; }
        @Override public Uri getUri() { return spec().uri; }
        @Override public int getResponseCode() { return 206; }
        @Override public Map<String, List<String>> getResponseHeaders() { return headers; }
        @Override public void addTransferListener(TransferListener listener) { listeners++; }
        @Override public void setRequestProperty(String name, String value) { assertEquals("X-Test", name); assertEquals("value", value); properties++; }
        @Override public void clearRequestProperty(String name) { assertEquals("X-Test", name); clears++; }
        @Override public void clearAllRequestProperties() { clearAll++; }
    }
}
