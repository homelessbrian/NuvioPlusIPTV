package com.nuvio.vpn.android;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.IBinder;
import android.os.Process;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class VpnGoRuntimeIsolationDeviceTest {
    @Test public void nativeRuntimesStayInSeparateProcessesAcrossCalls() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertEquals("com.nuvio.vpn.android.test", context.getPackageName());

        // No VPN profile is configured. Standby still exercises the HTTP Go library's JNI.
        try (HttpStreamTunnel proxy = new HttpStreamTunnel(null, false)) {
            assertTrue(proxy.port > 0);
        }

        // The production Binder path calls the real WireGuard JNI without starting Android's VPN.
        String version = AppWideWireGuardEngine.remoteVersion(context);
        assertNotNull(version);
        assertFalse(version.trim().isEmpty());

        // Starting the HTTP proxy again after the WireGuard JNI call reproduces the order that crashed.
        try (HttpStreamTunnel proxy = new HttpStreamTunnel(null, false)) {
            assertTrue(proxy.port > 0);
            assertRemoteBackendService(context);
            assertEquals(version, AppWideWireGuardEngine.remoteVersion(context));
        }
        assertEquals(version, AppWideWireGuardEngine.remoteVersion(context));
    }

    private static void assertRemoteBackendService(Context context) throws Exception {
        ComponentName service = new ComponentName(context, WireGuardBackendService.class);
        String processName = context.getPackageName() + ":wireguard_sdk";
        assertEquals(processName, context.getPackageManager().getServiceInfo(service, 0).processName);
        CountDownLatch connected = new CountDownLatch(1);
        AtomicReference<IBinder> binder = new AtomicReference<>();
        ServiceConnection connection = new ServiceConnection() {
            @Override public void onServiceConnected(ComponentName name, IBinder remote) {
                binder.set(remote);
                connected.countDown();
            }
            @Override public void onServiceDisconnected(ComponentName name) { }
        };
        assertTrue(context.bindService(new Intent().setComponent(service), connection, Context.BIND_AUTO_CREATE));
        try {
            assertTrue("WireGuard backend did not bind", connected.await(5, TimeUnit.SECONDS));
            assertNotNull(binder.get());
            assertFalse("WireGuard backend Binder must be remote", binder.get() instanceof Binder);
            ActivityManager manager = context.getSystemService(ActivityManager.class);
            List<ActivityManager.RunningAppProcessInfo> processes = manager == null ? null : manager.getRunningAppProcesses();
            if (processes != null) {
                for (ActivityManager.RunningAppProcessInfo process : processes) {
                    if (processName.equals(process.processName)) assertNotEquals(Process.myPid(), process.pid);
                }
            }
        } finally {
            context.unbindService(connection);
        }
    }
}
