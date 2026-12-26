package com.nuvio.vpn.android;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import com.nuvio.vpn.core.ProtectionMode;
import com.nuvio.vpn.core.VpnPreferences;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.util.Collections;
import java.util.List;

/**
 * Full app VPN only covers the app once Android has the tunnel up. Until then (app start, a
 * reconnect, a VPN that cannot connect) an ordinary request would leave over the normal connection.
 *
 * <p>This is the process's default proxy selector, so it is asked by every HTTP client that was not
 * given a route of its own: add-ons, posters, sync and the rest, without a change to any of them.
 * In Full app mode it holds a request on its network thread until the tunnel is there, and sends it
 * nowhere if it cannot be. In every other mode it answers as the device's own selector would.
 * Native libraries and web views do not ask it.
 */
public final class VpnStartupGate extends ProxySelector {
    /** Nothing listens here, so a request sent this way fails without leaving the device. */
    private static final List<Proxy> BLOCKED = Collections.singletonList(
            new Proxy(Proxy.Type.HTTP, new InetSocketAddress("127.0.0.1", 1)));
    private static final long PROFILE_WAIT_MS = 10_000;

    private final Context app;
    private final ProxySelector device;

    private VpnStartupGate(Context app, ProxySelector device) {
        this.app = app;
        this.device = device;
    }

    /** Before the first client is built: a client keeps the selector it was built with. */
    static synchronized void install(Context context) {
        ProxySelector current = ProxySelector.getDefault();
        if (current instanceof VpnStartupGate) return;
        ProxySelector.setDefault(new VpnStartupGate(context.getApplicationContext(), current));
    }

    /**
     * The device's own selector, for the few clients that skip the VPN on purpose (they mark their
     * sockets as outside it): the gate is not for them, as they are meant to work without the tunnel.
     */
    public static ProxySelector deviceSelector() {
        ProxySelector current = ProxySelector.getDefault();
        if (current instanceof VpnStartupGate) current = ((VpnStartupGate) current).device;
        return current != null ? current : DIRECT;
    }

    /** What Full app mode means for a request made now. */
    public enum Tunnel {
        /** No Full app VPN for this profile: there is nothing to go around. */
        NOT_NEEDED,
        /** The Nuvio profile, and so its VPN choice, is not known yet. */
        UNKNOWN,
        UP,
        /** Full app is chosen and the tunnel does not carry the app (yet). */
        DOWN
    }

    /** Reads saved settings, so not for the main thread. Never waits and never starts anything. */
    public static Tunnel tunnel() {
        ProxySelector current = ProxySelector.getDefault();
        if (!(current instanceof VpnStartupGate)) return Tunnel.NOT_NEEDED;
        VpnStartupGate gate = (VpnStartupGate) current;
        try {
            if (!gate.anyProfileUsesFullApp()) return Tunnel.NOT_NEEDED;
            if (VpnPlaybackProtection.activeUserProfile() <= 0) return Tunnel.UNKNOWN;
            if (VpnPlaybackProtection.settings().getMode() != ProtectionMode.APP_WIDE) return Tunnel.NOT_NEEDED;
            return gate.tunnelUp() ? Tunnel.UP : Tunnel.DOWN;
        } catch (IOException | RuntimeException unreadable) {
            return Tunnel.UNKNOWN;
        }
    }

    private static final java.util.concurrent.atomic.AtomicBoolean starting =
            new java.util.concurrent.atomic.AtomicBoolean();

    /** Asks for the tunnel in the background, as a request that waits at the gate would have. */
    public static void startTunnel(String url) {
        if (!starting.compareAndSet(false, true)) return;
        Thread thread = new Thread(() -> {
            try {
                VpnPlaybackProtection.beforeRequest(url, () -> false, false);
            } catch (IOException | RuntimeException unavailable) {
                // The next request that needs the tunnel tries again.
            } finally {
                starting.set(false);
            }
        }, "vpn-start");
        thread.setDaemon(true);
        thread.start();
    }

    private static final ProxySelector DIRECT = new ProxySelector() {
        @Override public List<Proxy> select(URI uri) { return Collections.singletonList(Proxy.NO_PROXY); }
        @Override public void connectFailed(URI uri, SocketAddress address, IOException failure) {}
    };

    @Override public List<Proxy> select(URI uri) {
        if (needsTunnel(uri) && !waitForTunnel(uri)) return BLOCKED;
        return device == null ? Collections.singletonList(Proxy.NO_PROXY) : device.select(uri);
    }

    @Override public void connectFailed(URI uri, SocketAddress address, IOException failure) {
        if (device != null) device.connectFailed(uri, address, failure);
    }

    private boolean needsTunnel(URI uri) {
        String scheme = uri == null ? null : uri.getScheme();
        if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) return false;
        String host = uri.getHost();
        if (host != null && (host.equalsIgnoreCase("localhost") || host.startsWith("127.")
                || host.equals("::1") || host.equals("[::1]"))) return false;
        return true;
    }

    /** True when the request may go: the VPN is not in Full app mode, or its tunnel carries it. */
    private boolean waitForTunnel(URI uri) {
        try {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                // No reading of files or waiting here, and no request can be made from this thread.
                VpnPreferences cached = VpnPlaybackProtection.cachedSettingsForDiagnostics();
                return cached == null || cached.getMode() != ProtectionMode.APP_WIDE;
            }
            if (!anyProfileUsesFullApp()) return true;
            // At a cold start the Nuvio profile, and so its VPN choice, is published a moment later.
            long deadline = SystemClock.elapsedRealtime() + PROFILE_WAIT_MS;
            while (VpnPlaybackProtection.activeUserProfile() <= 0 && SystemClock.elapsedRealtime() < deadline)
                Thread.sleep(50);
            if (VpnPlaybackProtection.settings().getMode() != ProtectionMode.APP_WIDE) return true;
            // The home network, where the settings leave it outside the VPN.
            if (VpnPlaybackProtection.isLanDestination(uri) || tunnelUp()) return true;
            // Starts the tunnel if nothing has yet, and throws if it cannot be had.
            VpnPlaybackProtection.beforeRequest(uri.toString(),
                    () -> Thread.currentThread().isInterrupted(), false);
            return true;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        } catch (IOException | RuntimeException unavailable) {
            return false;
        }
    }

    private boolean anyProfileUsesFullApp() throws IOException {
        ProfileSelections all = new AndroidVpnSettings(app).snapshot();
        if (all.shared.getMode() == ProtectionMode.APP_WIDE) return true;
        for (VpnPreferences one : all.overrides.values())
            if (one.getMode() == ProtectionMode.APP_WIDE) return true;
        return false;
    }

    /** Android has made this app's Full app tunnel its network, so traffic goes into it. */
    private boolean tunnelUp() {
        if (!VpnConnectionService.isRunning()
                || VpnConnectionService.snapshot().mode != ProtectionMode.APP_WIDE) return false;
        ConnectivityManager manager = app.getSystemService(ConnectivityManager.class);
        Network active = manager == null ? null : manager.getActiveNetwork();
        NetworkCapabilities caps = active == null ? null : manager.getNetworkCapabilities(active);
        return caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                && (Build.VERSION.SDK_INT < 30 || caps.getOwnerUid() == Process.myUid());
    }
}
