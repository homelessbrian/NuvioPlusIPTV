package com.nuvio.vpn.android;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Looper;
import android.os.SystemClock;
import java.io.IOException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/**
 * Keeps torrents inside the Full app VPN.
 *
 * <p>The torrent engine is a native library with its own sockets, so {@link VpnStartupGate} and
 * {@link VpnHttpClient} never see its traffic: only Android's tunnel carries it, and only while that
 * tunnel is up. So the engine may not run without it. It waits here before it is started, and it is
 * stopped when the tunnel goes, also when nothing plays, because it keeps talking to other peers.
 * In the other modes (off, HTTP, HTTP + HTTPS) torrents don't use the VPN and nothing changes.
 */
public final class VpnTorrentGate {
    /** The app's torrent engine. */
    public interface Engine {
        /** Cheap: asked on every network change. */
        boolean isRunning();
        /** Stops everything it sends and only then returns, within a few seconds. */
        void stop();
    }

    private static final long PROFILE_WAIT_MS = 10_000;
    /** Android can name the tunnel as the app's network a moment after it is verified. */
    private static final long NETWORK_WAIT_MS = 5_000;
    /** getActiveNetwork can still name the old network inside a network callback. */
    private static final long SECOND_LOOK_MS = 500;
    /** Never asked for: in Full app mode only its scheme is read, to ask for the tunnel. */
    private static final String REQUEST = "https://torrent.invalid/";

    private static final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "vpn-torrents");
        thread.setDaemon(true);
        return thread;
    });
    private static volatile Engine engine;

    private VpnTorrentGate() { }

    static boolean allows(VpnStartupGate.Tunnel tunnel) {
        return tunnel == VpnStartupGate.Tunnel.NOT_NEEDED || tunnel == VpnStartupGate.Tunnel.UP;
    }

    /** Whether torrents may send right now. Reads saved settings: not for the main thread. */
    public static boolean isOpen() { return allows(VpnStartupGate.tunnel()); }

    /** Once, when the app's torrent engine is set up. */
    public static synchronized void watch(Context context, Engine value) {
        boolean first = engine == null;
        engine = value;
        if (!first) return;
        VpnPlaybackProtection.observeSettings(VpnTorrentGate::look);
        ConnectivityManager manager = context.getApplicationContext().getSystemService(ConnectivityManager.class);
        if (manager == null) return;
        manager.registerDefaultNetworkCallback(new ConnectivityManager.NetworkCallback() {
            @Override public void onAvailable(Network network) { look(); }
            @Override public void onLost(Network network) { look(); }
            @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities capabilities) {
                if (!capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) look();
            }
        });
    }

    private static void look() {
        Engine current = engine;
        if (current == null || !current.isRunning()) return;
        worker.execute(VpnTorrentGate::stopIfClosed);
        worker.schedule(VpnTorrentGate::stopIfClosed, SECOND_LOOK_MS, TimeUnit.MILLISECONDS);
    }

    private static void stopIfClosed() {
        Engine current = engine;
        if (current == null || !current.isRunning() || isOpen()) return;
        VpnPlaybackProtection.report("torrents stopped: the Full app VPN is not up");
        stop(current);
    }

    /** The Full app tunnel is about to be taken down: torrents end while it still carries them. */
    static void tunnelClosing() {
        Engine current = engine;
        if (current == null || !current.isRunning()) return;
        VpnPlaybackProtection.report("torrents stopped: the Full app VPN is closing");
        stop(current);
    }

    private static void stop(Engine current) {
        try { current.stop(); }
        catch (RuntimeException | LinkageError failure) {
            VpnPlaybackProtection.report("torrents could not be stopped: " + failure.getClass().getSimpleName());
        }
    }

    /**
     * Returns once torrents may send. In Full app mode that starts the tunnel if needed and waits for
     * it; throws, with a reason to show, when it can't be had.
     */
    public static void await(BooleanSupplier cancelled) throws IOException {
        if (Looper.myLooper() == Looper.getMainLooper()) throw new IOException("Torrents need a worker thread.");
        long profileBy = SystemClock.elapsedRealtime() + PROFILE_WAIT_MS;
        while (VpnStartupGate.tunnel() == VpnStartupGate.Tunnel.UNKNOWN && SystemClock.elapsedRealtime() < profileBy)
            pause(cancelled);
        if (isOpen()) return;
        VpnPlaybackProtection.beforeRequest(REQUEST, cancelled);
        long networkBy = SystemClock.elapsedRealtime() + NETWORK_WAIT_MS;
        while (!isOpen()) {
            if (SystemClock.elapsedRealtime() >= networkBy) {
                VpnPlaybackProtection.report("torrent blocked: the Full app VPN is not up");
                throw new IOException(blockedMessage());
            }
            pause(cancelled);
        }
    }

    /** Why a torrent stopped or didn't start, in the app's language. */
    public static String blockedMessage() {
        try { return VpnPlaybackProtection.application().getString(R.string.vpn_connection_error_detail); }
        catch (IOException unavailable) { return "The VPN is not connected."; }
    }

    private static void pause(BooleanSupplier cancelled) throws IOException {
        if (cancelled.getAsBoolean()) throw new IOException("Playback request was cancelled.");
        try { Thread.sleep(100); }
        catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Playback request was cancelled.");
        }
    }
}
