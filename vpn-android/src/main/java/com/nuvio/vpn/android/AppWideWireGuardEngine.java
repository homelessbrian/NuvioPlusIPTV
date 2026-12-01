package com.nuvio.vpn.android;

import static com.nuvio.vpn.android.WireGuardBackendProtocol.*;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;
import com.wireguard.config.Config;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;

/** App-wide WireGuard runs out of process because Go's signal handlers are process-wide. */
final class AppWideWireGuardEngine implements TunnelEngine {
    private final Context context;
    private final BackendConnection backend;
    private final HandshakeHealth health = new HandshakeHealth();
    private volatile boolean closed;

    AppWideWireGuardEngine(Context context, Config config, Consumer<AppWideWireGuardEngine> down) throws Exception {
        this.context = context.getApplicationContext();
        Runnable notifyDown = () -> { if (!closed) down.accept(this); };
        backend = new BackendConnection(this.context, notifyDown);
        try {
            backend.start(config, notifyDown);
        } catch (Exception | LinkageError failure) {
            closed = true;
            backend.close();
            throw failure;
        }
    }

    @Override public boolean isUp() {
        if (closed) return false;
        try { return backend.request(IS_UP, null, reply -> reply.readInt() != 0); }
        catch (IOException unavailable) { return false; }
    }

    @Override public TunnelTraffic statistics() throws IOException {
        long[] stats = backend.request(STATISTICS, null, Parcel::createLongArray);
        if (stats == null || stats.length != 3) throw new IOException("WireGuard statistics are unavailable.");
        return new TunnelTraffic(stats[0], stats[1], stats[2], health);
    }

    @Override public boolean probe() { return AppVpnProbe.verify(context); }
    @Override public String egress() { return AppVpnProbe.egress(context); }

    @Override public void close() throws IOException {
        closed = true;
        try { backend.request(STOP, null, reply -> null); }
        finally { backend.close(); }
    }

    static String remoteVersion(Context context) throws IOException, InterruptedException {
        try (BackendConnection connection = new BackendConnection(context.getApplicationContext(), () -> { })) {
            return connection.request(VERSION, null, Parcel::readString);
        }
    }

    private static final class BackendConnection implements ServiceConnection, AutoCloseable {
        private final Context context;
        private final Runnable down;
        private final CountDownLatch ready = new CountDownLatch(1);
        private final IBinder.DeathRecipient death = this::lost;
        private volatile IBinder remote;
        private boolean released;
        private boolean disconnected;

        // This constructor runs on the VPN control worker. The binding callback runs on main.
        BackendConnection(Context context, Runnable down) throws IOException, InterruptedException {
            this.context = context;
            this.down = down;
            if (!context.bindService(new Intent(context, WireGuardBackendService.class), this, Context.BIND_AUTO_CREATE))
                throw new IOException("The WireGuard service could not start.");
            boolean connected = false;
            try {
                connected = ready.await(8, TimeUnit.SECONDS) && remote != null;
                if (!connected) throw new IOException("The WireGuard service did not respond.");
            } finally {
                if (!connected) close();
            }
        }

        @Override public synchronized void onServiceConnected(ComponentName name, IBinder service) {
            if (released || disconnected || service instanceof Binder) {
                ready.countDown();
                return;
            }
            try {
                service.linkToDeath(death, 0);
                remote = service;
            } catch (RemoteException ignored) {
                // Binding a service that already died must leave the VPN unverified.
            } finally {
                ready.countDown();
            }
        }

        @Override public void onServiceDisconnected(ComponentName name) { lost(); }
        @Override public void onBindingDied(ComponentName name) { lost(); }
        @Override public void onNullBinding(ComponentName name) { lost(); }

        private void lost() {
            IBinder previous;
            synchronized (this) {
                disconnected = true;
                previous = releaseBinder();
            }
            ready.countDown();
            if (previous != null) down.run();
        }

        private synchronized IBinder releaseBinder() {
            IBinder previous = remote;
            remote = null;
            if (previous != null) previous.unlinkToDeath(death, 0);
            return previous;
        }

        void start(Config config, Runnable notifyDown) throws IOException {
            Binder callback = new Binder() {
                @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                        throws RemoteException {
                    if (code != ON_DOWN) return super.onTransact(code, data, reply, flags);
                    data.enforceInterface(DESCRIPTOR);
                    notifyDown.run();
                    return true;
                }
            };
            // Profiles can be larger than a Binder transaction. Stream the config in memory
            // and keep private keys out of files, logs, and exception messages.
            ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
            byte[] encoded = config.toWgQuickString().getBytes(StandardCharsets.UTF_8);
            Thread writer = new Thread(() -> {
                try (DataOutputStream output = new DataOutputStream(new ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]))) {
                    output.writeInt(encoded.length);
                    output.write(encoded);
                } catch (IOException ignored) {
                    // A short or unreadable profile fails the service's length-checked read.
                } finally {
                    Arrays.fill(encoded, (byte) 0);
                }
            }, "vpn-wireguard-profile");
            writer.setDaemon(true);
            try (ParcelFileDescriptor input = pipe[0]) {
                writer.start();
                request(START, data -> {
                    input.writeToParcel(data, 0);
                    data.writeStrongBinder(callback);
                }, reply -> null);
            }
        }

        <T> T request(int action, Consumer<Parcel> write, Function<Parcel, T> read) throws IOException {
            IBinder service = remote;
            if (service == null) throw new IOException("The WireGuard service is unavailable.");
            Parcel data = Parcel.obtain();
            Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(DESCRIPTOR);
                if (write != null) write.accept(data);
                if (!service.transact(action, data, reply, 0)) throw new IOException("The WireGuard service rejected the operation.");
                reply.readException();
                return read.apply(reply);
            } catch (RemoteException | RuntimeException failure) {
                throw new IOException("The WireGuard service could not complete the operation.");
            } finally {
                reply.recycle();
                data.recycle();
            }
        }

        @Override public synchronized void close() {
            if (released) return;
            released = true;
            releaseBinder();
            context.unbindService(this);
        }
    }
}
