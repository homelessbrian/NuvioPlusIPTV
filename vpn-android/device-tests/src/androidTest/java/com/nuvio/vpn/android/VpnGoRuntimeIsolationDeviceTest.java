package com.nuvio.vpn.android;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.wireguard.android.backend.GoBackend;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class VpnGoRuntimeIsolationDeviceTest {
    @Test public void nativeRuntimesStayOnSeparateThreadsAcrossCalls() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertEquals("com.nuvio.vpn.android.test", context.getPackageName());
        Thread controlThread = Thread.currentThread();

        // No VPN profile is configured. Standby still exercises the HTTP Go library's JNI.
        try (HttpStreamTunnel proxy = new HttpStreamTunnel(null, false)) {
            assertTrue(proxy.port > 0);
        }

        // Construct the backend and call a real SDK JNI entry without starting Android's VPN.
        Thread backendThread = AppWideWireGuardEngine.onBackendThread(Thread::currentThread);
        assertNotSame(controlThread, backendThread);
        GoBackend backend = AppWideWireGuardEngine.onBackendThread(() -> new GoBackend(context));
        String version = AppWideWireGuardEngine.onBackendThread(backend::getVersion);
        assertNotNull(version);
        assertFalse(version.isEmpty());

        // GoSDK -> HTTP Go -> GoSDK, after both libraries have initialized in this process.
        try (HttpStreamTunnel proxy = new HttpStreamTunnel(null, false)) {
            assertTrue(proxy.port > 0);
        }
        AppWideWireGuardEngine.onBackendThread(() -> {
            assertSame(backendThread, Thread.currentThread());
            assertEquals(version, backend.getVersion());
            return null;
        });
    }
}
