package com.nuvio.vpn.android;

import android.content.Context;
import com.wireguard.android.backend.GoBackend;
import com.wireguard.android.backend.Statistics;
import com.wireguard.android.backend.Tunnel;
import com.wireguard.config.Config;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Android UID routing; HTTPS and all other app sockets use the same VPN interface. */
final class AppWideWireGuardEngine implements TunnelEngine {
    // Android's two Go libraries share a thread-local runtime slot. Keep SDK calls off
    // the VPN control worker, which also starts and stops the HTTP Go engine.
    private static final ExecutorService backendWorker = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "vpn-app-wide-wireguard");
        thread.setDaemon(true);
        return thread;
    });

    private final Context context;
    private final GoBackend backend;
    private final Tunnel tunnel;
    private volatile boolean closed;
    private volatile boolean up;
    private final HandshakeHealth health = new HandshakeHealth();

    AppWideWireGuardEngine(Context context, Config config, java.util.function.Consumer<AppWideWireGuardEngine> down) throws Exception {
        this.context = context.getApplicationContext();
        tunnel = new Tunnel() {
            @Override public String getName() { return "NuvioVPN"; }
            @Override public void onStateChange(State state) {
                up = state == State.UP;
                if (state == State.DOWN && !closed) down.accept(AppWideWireGuardEngine.this);
            }
        };
        backend = onBackendThread(() -> {
            GoBackend candidate = new GoBackend(this.context);
            try { candidate.setState(tunnel, Tunnel.State.UP, config); }
            catch (Exception | LinkageError failure) {
                closed = true;
                try { candidate.setState(tunnel, Tunnel.State.DOWN, null); } catch (Exception | LinkageError ignored) { }
                throw failure;
            }
            return candidate;
        });
    }
    @Override public boolean isUp() { return !closed && up; }
    @Override public TunnelTraffic statistics() throws Exception {
        Statistics stats = onBackendThread(() -> backend.getStatistics(tunnel));
        long handshake = 0;
        for (com.wireguard.crypto.Key peer : stats.peers()) {
            Statistics.PeerStats value = stats.peer(peer);
            if (value != null) handshake = Math.max(handshake, value.latestHandshakeEpochMillis());
        }
        return new TunnelTraffic(stats.totalRx(), stats.totalTx(), handshake, health);
    }
    @Override public boolean probe() { return AppVpnProbe.verify(context); }
    @Override public String egress() { return AppVpnProbe.egress(context); }
    @Override public void close() throws Exception {
        closed = true;
        onBackendThread(() -> backend.setState(tunnel, Tunnel.State.DOWN, null));
    }

    /** Called off main, which Android needs to bring up the SDK's VpnService. */
    static <T> T onBackendThread(Callable<T> operation) throws Exception {
        Future<T> result = backendWorker.submit(operation);
        boolean interrupted = false;
        try {
            while (true) {
                try { return result.get(); }
                catch (InterruptedException interruption) { interrupted = true; }
            }
        } catch (ExecutionException wrapper) {
            Throwable failure = wrapper.getCause();
            if (failure instanceof Exception) throw (Exception) failure;
            if (failure instanceof Error) throw (Error) failure;
            throw new IllegalStateException(failure);
        } finally {
            // A native start or stop has to finish before the service moves on to another engine.
            if (interrupted) Thread.currentThread().interrupt();
        }
    }
}
