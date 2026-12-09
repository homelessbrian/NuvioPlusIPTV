package com.nuvio.vpn.android;

import static com.nuvio.vpn.android.WireGuardBackendProtocol.*;

import android.app.Service;
import android.content.Intent;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.os.RemoteException;
import com.nuvio.vpn.core.ProfileImport;
import com.wireguard.android.backend.GoBackend;
import com.wireguard.android.backend.Statistics;
import com.wireguard.android.backend.Tunnel;
import com.wireguard.config.Config;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/** Runs the SDK and its VPN service in a process that never loads the HTTP Go runtime. */
public final class WireGuardBackendService extends Service {
    // Normalizing routes for this device can make the serialized profile bigger than its input.
    private static final int MAX_CONFIGURATION_BYTES = 2 * ProfileImport.MAX_BYTES;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(task ->
            new Thread(task, "vpn-wireguard-sdk"));
    private volatile boolean destroyed;
    private volatile Session active;

    private final class Session implements Tunnel, IBinder.DeathRecipient {
        final GoBackend backend = new GoBackend(getApplicationContext());
        final IBinder callback;
        volatile boolean up;

        Session(IBinder callback) { this.callback = callback; }

        @Override public String getName() { return "NuvioVPN"; }
        @Override public void onStateChange(State state) {
            boolean wasUp = up;
            up = state == State.UP;
            // Only a real disconnect of the current session needs to invalidate the host.
            if (wasUp && !up && this == active && !destroyed) sendDown(callback);
        }
        @Override public void binderDied() {
            try {
                worker.execute(() -> {
                    if (active == this) stopAfterDisconnect();
                });
            } catch (RejectedExecutionException ignored) {
                // Service destruction has already queued cleanup.
            }
        }
    }

    private final Binder control = new Binder() {
        { attachInterface(null, DESCRIPTOR); }

        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            if (code < START || code > VERSION) return super.onTransact(code, data, reply, flags);
            if (reply == null) return false;
            data.enforceInterface(DESCRIPTOR);
            if (Binder.getCallingUid() != Process.myUid()) throw new SecurityException("Private WireGuard service.");
            Object result;
            try {
                final Config configuration;
                final IBinder callback;
                if (code == START) {
                    ParcelFileDescriptor fd = ParcelFileDescriptor.CREATOR.createFromParcel(data);
                    try (DataInputStream pipe = new DataInputStream(new ParcelFileDescriptor.AutoCloseInputStream(fd))) {
                        callback = data.readStrongBinder();
                        int count = pipe.readInt();
                        if (count <= 0 || count > MAX_CONFIGURATION_BYTES) throw new IOException("Invalid profile size.");
                        byte[] encoded = new byte[count];
                        try {
                            pipe.readFully(encoded);
                            configuration = Config.parse(new BufferedReader(new InputStreamReader(
                                    new ByteArrayInputStream(encoded), StandardCharsets.UTF_8)));
                        } finally { Arrays.fill(encoded, (byte) 0); }
                    }
                } else {
                    configuration = null;
                    callback = null;
                }
                result = worker.submit(() -> execute(code, configuration, callback)).get();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                reply.writeException(new IllegalStateException("The WireGuard operation was interrupted."));
                return true;
            } catch (Exception failure) {
                // Parser and backend exceptions may include parts of the supplied profile.
                reply.writeException(new IllegalStateException("The WireGuard operation failed."));
                return true;
            }
            reply.writeNoException();
            switch (code) {
                case IS_UP: reply.writeInt((Boolean) result ? 1 : 0); break;
                case STATISTICS: reply.writeLongArray((long[]) result); break;
                case VERSION: reply.writeString((String) result); break;
                default: break;
            }
            return true;
        }
    };

    @Override public IBinder onBind(Intent intent) { return control; }

    @Override public void onDestroy() {
        destroyed = true;
        // The SDK may be waiting for Android's main thread to start its VpnService. Don't join here.
        worker.execute(this::stopAfterDisconnect);
        worker.shutdown();
        super.onDestroy();
    }

    private Object execute(int code, Config configuration, IBinder callback) throws Exception {
        if (destroyed) throw new IllegalStateException();
        switch (code) {
            case START: startTunnel(configuration, callback); return null;
            case STOP: stopTunnel(); return null;
            case IS_UP: return active != null && active.up;
            case STATISTICS: return statistics();
            case VERSION: return (active != null ? active.backend : new GoBackend(getApplicationContext())).getVersion();
            default: throw new IllegalArgumentException();
        }
    }

    private void startTunnel(Config configuration, IBinder callback) throws Exception {
        if (callback == null || !callback.isBinderAlive()) throw new IllegalStateException();
        stopTunnel();
        Session opening = new Session(callback);
        callback.linkToDeath(opening, 0);
        active = opening;
        try {
            if (opening.backend.setState(opening, Tunnel.State.UP, configuration) != Tunnel.State.UP
                    || destroyed || !callback.isBinderAlive())
                throw new IllegalStateException();
        } catch (Exception | LinkageError failure) {
            try { stopTunnel(); } catch (Exception | LinkageError ignored) { }
            throw failure;
        }
    }

    private void stopTunnel() throws Exception {
        Session closing = active;
        active = null;
        if (closing == null) return;
        closing.callback.unlinkToDeath(closing, 0);
        try { closing.backend.setState(closing, Tunnel.State.DOWN, null); }
        catch (Exception | LinkageError failure) {
            stopService(new Intent(this, GoBackend.VpnService.class));
            throw failure;
        }
    }

    private void stopAfterDisconnect() {
        try { stopTunnel(); } catch (Exception | LinkageError ignored) { }
    }

    private long[] statistics() {
        Session current = active;
        if (current == null || !current.up) return new long[3];
        Statistics stats = current.backend.getStatistics(current);
        long handshake = 0;
        for (com.wireguard.crypto.Key peer : stats.peers()) {
            Statistics.PeerStats peerStats = stats.peer(peer);
            if (peerStats != null) handshake = Math.max(handshake, peerStats.latestHandshakeEpochMillis());
        }
        return new long[] {stats.totalRx(), stats.totalTx(), handshake};
    }

    private static void sendDown(IBinder callback) {
        Parcel event = Parcel.obtain();
        try {
            event.writeInterfaceToken(DESCRIPTOR);
            callback.transact(ON_DOWN, event, null, IBinder.FLAG_ONEWAY);
        } catch (RemoteException | RuntimeException ignored) {
            // The host unbinds or closes the tunnel if its Binder is gone.
        } finally { event.recycle(); }
    }

}
