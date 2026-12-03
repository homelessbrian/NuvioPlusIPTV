package com.nuvio.vpn.android;

import android.content.Context;
import android.content.Intent;
import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import com.nuvio.vpn.core.ProtectionMode;
import com.nuvio.vpn.core.VpnPreferences;
import com.nuvio.vpn.core.StreamRoutePolicy;
import java.io.IOException;
import java.net.URI;
import java.lang.ref.WeakReference;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Playback must await this gate before it opens a remote source. Never logs stream URLs. */
public final class VpnPlaybackProtection {
    private static final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor();
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static volatile Pending pending;
    private static volatile Context application;
    private static volatile WeakReference<Activity> foregroundHost = new WeakReference<>(null);
    private static Application observedApplication;
    private static final Application.ActivityLifecycleCallbacks foregroundObserver = new Application.ActivityLifecycleCallbacks() {
        @Override public void onActivityResumed(Activity activity) {
            if (activity instanceof VpnPlaybackConsentActivity) return;
            foregroundHost = new WeakReference<>(activity);
            requestAutomaticAppWide(false);
        }
        @Override public void onActivityPaused(Activity activity) { clear(activity); }
        @Override public void onActivityDestroyed(Activity activity) { clear(activity); }
        private void clear(Activity activity) {
            if (foregroundHost.get() == activity) foregroundHost = new WeakReference<>(null);
        }
        @Override public void onActivityCreated(Activity activity, Bundle state) { }
        @Override public void onActivityStarted(Activity activity) { }
        @Override public void onActivityStopped(Activity activity) { }
        @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) { }
    };
    /** Lets the host app collect short, non-secret VPN progress lines (for its start-up report). */
    public static volatile java.util.function.Consumer<String> diagnostics;
    static void report(String line) {
        java.util.function.Consumer<String> sink = diagnostics;
        if (sink == null) return;
        try { sink.accept("VPN: " + line); } catch (RuntimeException ignored) { }
    }
    /**
     * One line for the host's start-up report: whether VPN protection is on, which kind, and the
     * chosen profile's name (never its contents). Reads from disk: call it off the main thread.
     */
    public static String reportLine() {
        try {
            VpnPreferences value = settings();
            ProtectionMode mode = value.getMode();
            if (mode == ProtectionMode.OFF) return "VPN: off";
            String label;
            switch (mode) {
                case HTTP_ONLY: label = "HTTP only"; break;
                case HTTP_HTTPS: label = "HTTP + HTTPS"; break;
                default: label = "Full app"; break;
            }
            String id = value.getSelectedProfileId();
            String profile;
            if (id == null || id.isEmpty()) profile = "no profile chosen";
            else {
                profile = "profile missing";
                Context app = application;
                if (app != null) {
                    for (AndroidProfileStore.Entry entry : new AndroidProfileStore(app).list()) {
                        if (!entry.id.equals(id)) continue;
                        profile = entry.readable ? "profile \"" + entry.name + "\"" + (entry.protocol != null ? " (" + entry.protocol.name() + ")" : "")
                                : "profile can't be read";
                        break;
                    }
                }
            }
            return "VPN: on (" + label + "), " + profile;
        } catch (Exception | LinkageError failure) {
            String message = failure.getMessage();
            return "VPN: settings couldn't be read (" + (message == null ? failure.getClass().getSimpleName() : message) + ")";
        }
    }
    /** Keeps the real reason a preparation step failed (shown to the person, and written to the report). */
    private static IOException prepareFailure(Throwable failure, String generic) {
        String message = failure instanceof IOException ? failure.getMessage() : null;
        report("prepare failed: " + failure.getClass().getSimpleName() + (message == null ? "" : " - " + message));
        return new IOException(message != null && !message.isEmpty() ? message : generic);
    }
    /** The generic message plus, when the connection noted one, the actual reason. */
    static String withReason(String base) {
        String reason = VpnConnectionService.failureReason();
        return reason == null || reason.isEmpty() ? base : base + " " + reason;
    }
    private static volatile int activeUserProfile;
    private static volatile VpnPreferences cachedSettings;
    private static volatile boolean profilesRestoring;
    private static final java.util.concurrent.atomic.AtomicLong settingsRevision = new java.util.concurrent.atomic.AtomicLong();
    private static final java.util.concurrent.atomic.AtomicLong networkRecoveryRevision = new java.util.concurrent.atomic.AtomicLong();
    private static final java.util.concurrent.CopyOnWriteArrayList<Runnable> networkRecoveryListeners = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static final java.util.concurrent.CopyOnWriteArrayList<Runnable> settingsListeners = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static final java.util.concurrent.CopyOnWriteArrayList<Runnable> backupListeners = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static final java.util.Map<String, Integer> nativeLeases = new java.util.HashMap<>();

    private VpnPlaybackProtection() { }
    static Context application() throws IOException {
        if (application == null) throw new IOException("VPN storage is unavailable.");
        return application;
    }
    static boolean isLanDestination(URI destination) {
        Context app = application;
        return app != null && VpnLanAccess.isLocalDestination(app, destination);
    }

    /** Classify a single HTTP request with the device's current LAN exception. */
    public static StreamRoutePolicy.Route playbackRoute(URI uri, ProtectionMode mode) {
        StreamRoutePolicy.Route route = StreamRoutePolicy.decide(uri, mode, true);
        if (route == StreamRoutePolicy.Route.TUNNEL && mode.isPlaybackScoped() && isLanDestination(uri))
            return StreamRoutePolicy.Route.DIRECT;
        if (route == StreamRoutePolicy.Route.TUNNEL && mode == ProtectionMode.APP_WIDE && application != null)
            return VpnHomeBypass.fullAppRoute(application, uri);
        return route;
    }
    static void beginProfileRestore(Context app) {
        profilesRestoring = true;
        VpnConnectionService.disconnect(app);
        settingsChanged();
        VpnHttpClient.invalidate();
        fail("VPN profiles are being restored. Retry playback.");
    }
    static void endProfileRestore(Context app) throws Exception {
        // Finish on the playback actor so a new request cannot race the final service generation.
        worker.submit(() -> {
            profilesRestoring = false;
            VpnConnectionService.settingsChanged(app);
        }).get(5, TimeUnit.SECONDS);
    }

    static synchronized void initialize(Context context) {
        application = context.getApplicationContext();
        if (application instanceof Application && observedApplication != application) {
            if (observedApplication != null) observedApplication.unregisterActivityLifecycleCallbacks(foregroundObserver);
            foregroundHost = new WeakReference<>(null);
            observedApplication = (Application) application;
            observedApplication.registerActivityLifecycleCallbacks(foregroundObserver);
        }
        worker.execute(() -> { try { settings(); } catch (IOException ignored) { } });
    }

    private static boolean hasForegroundHost() {
        Activity activity = foregroundHost.get();
        return activity != null && !activity.isFinishing() && !activity.isDestroyed();
    }

    /** Full app starts when the host is visible, rather than waiting for media.
     * Passive startup/resume never reopens consent after an Android denial or revocation.
     * Only an explicit VPN settings action may request new consent here. */
    static void requestAutomaticAppWide(boolean mayRequestConsent) {
        worker.execute(() -> {
            CompletableFuture<Void> result = new CompletableFuture<>();
            try {
                if (profilesRestoring || activeUserProfile <= 0 || !hasForegroundHost()) return;
                VpnPreferences preferences = settings();
                if (preferences.getMode() != ProtectionMode.APP_WIDE || preferences.getSelectedProfileId() == null) return;
                Context app = application();
                if (!mayRequestConsent && android.net.VpnService.prepare(app) != null) return;
                requestTunnel(app, preferences, result, mayRequestConsent, true);
            } catch (Exception | LinkageError failure) {
                result.completeExceptionally(prepareFailure(failure, "Full app VPN protection could not start. Check VPN settings."));
            }
        });
    }

    public static int activeUserProfile() { return activeUserProfile; }

    /** Hosts publish the Nuvio profile before its players and settings start using it. */
    public static synchronized void setActiveUserProfile(int id) {
        synchronized (AndroidVpnSettings.LOCK) {
            if (id <= 0 || activeUserProfile == id) return;
            activeUserProfile = id;
            cachedSettings = null;
        }
        Context app = application;
        if (app != null) {
            VpnConnectionService.userProfileChanged(app);
        }
    }

    public static void removeUserProfile(int id) throws IOException {
        Context app = application;
        if (app != null && new AndroidVpnSettings(app).removeUser(id)) {
            if (id == activeUserProfile) VpnConnectionService.settingsChanged(app);
            else backupChanged();
        }
    }

    static synchronized VpnPreferences settings() throws IOException {
        if (application == null) throw new IOException("VPN settings are unavailable.");
        VpnPreferences value = new AndroidVpnSettings(application).read();
        cachedSettings = value;
        return value;
    }
    static VpnPreferences settingsForCall() throws IOException {
        if (Looper.myLooper() != Looper.getMainLooper()) return settings();
        VpnPreferences value = cachedSettings;
        if (value == null) throw new IOException("VPN settings are not ready.");
        return value;
    }
    // Observability must never make a main-thread settings-file read or start a VPN request.
    static VpnPreferences cachedSettingsForDiagnostics() { return cachedSettings; }
    public static long settingsRevision() { return settingsRevision.get(); }
    /**
     * Whether VPN protection is switched on (any mode), for callers that must leave address
     * lookups to the VPN. Not proof a tunnel is connected. Reads from disk: call it off the main
     * thread. Unreadable settings count as on, so callers keep the normal lookup.
     */
    public static boolean isOn() {
        try { return settings().getMode() != ProtectionMode.OFF; }
        catch (IOException unavailable) { return true; }
    }
    /**
     * Session-based portals need one network identity for their control and media requests.
     * The returned value is an in-memory cache key, not evidence that a tunnel is connected;
     * each request must still pass beforeRequest and use VpnHttpClient.
     */
    public static String requireUniformHttpRouting() throws IOException {
        if (activeUserProfile <= 0)
            throw new IOException("VPN user profile is not ready. Reopen the app before using a Stalker portal.");
        VpnPreferences value = settings();
        if (value.getMode() == ProtectionMode.HTTP_ONLY)
            throw new IOException("Stalker portals require HTTP + HTTPS or Full app VPN protection. Change the VPN protection mode and retry.");
        return value.getMode().name() + ":" + value.getSelectedProfileId() + ":" + settingsRevision.get();
    }
    /** A cold background host may restore its saved profile without overriding an active selection. */
    public static synchronized void initializeActiveUserProfile(int id) {
        if (activeUserProfile <= 0) setActiveUserProfile(id);
    }
    public static AutoCloseable observeSettings(Runnable listener) {
        settingsListeners.add(listener);
        return () -> settingsListeners.remove(listener);
    }
    /** Metadata searches can retry failed sources after a Full app tunnel becomes usable.
     * This is separate from settings changes: it never invalidates players or tunnel clients. */
    public static long networkRecoveryRevision() { return networkRecoveryRevision.get(); }
    public static AutoCloseable observeNetworkRecovery(Runnable listener) {
        networkRecoveryListeners.add(listener);
        return () -> networkRecoveryListeners.remove(listener);
    }
    static void networkRecovered() {
        networkRecoveryRevision.incrementAndGet();
        for (Runnable listener : networkRecoveryListeners) main.post(() -> {
            if (networkRecoveryListeners.contains(listener)) {
                try { listener.run(); } catch (RuntimeException ignored) { }
            }
        });
    }
    private static final java.util.concurrent.CopyOnWriteArrayList<Runnable> recoveryListeners = new java.util.concurrent.CopyOnWriteArrayList<>();
    /**
     * Runs on the main thread when the VPN works again after it stopped carrying traffic (or
     * dropped), so streams that gave up meanwhile can start again.
     */
    public static AutoCloseable observeConnectionRecovered(Runnable listener) {
        recoveryListeners.add(listener);
        return () -> recoveryListeners.remove(listener);
    }
    static void connectionRecovered() {
        for (Runnable listener : recoveryListeners) main.post(() -> { if (recoveryListeners.contains(listener)) listener.run(); });
    }
    private static volatile boolean playbackActive;
    /**
     * The host says whether video is playing (player, full-screen Live TV, Multiview). The VPN only
     * checks a quiet connection for a stall while something plays; quiet menus are normal.
     */
    public static void setPlaybackActive(boolean active) { playbackActive = active; }
    static boolean playbackActive() { return playbackActive; }
    public static AutoCloseable observeBackupChanges(Runnable listener) {
        backupListeners.add(listener);
        return () -> backupListeners.remove(listener);
    }
    static void backupChanged() {
        for (Runnable listener : backupListeners) main.post(() -> { if (backupListeners.contains(listener)) listener.run(); });
    }
    static void settingsChanged() {
        backupChanged();
        publishSelectionChange();
    }
    static void publishSelectionChange() {
        settingsRevision.incrementAndGet();
        for (Runnable listener : settingsListeners) main.post(() -> { if (settingsListeners.contains(listener)) listener.run(); });
    }

    /** Network-worker boundary, including preload and range requests. */
    public static void beforeRequest(String source) throws IOException {
        beforeRequest(source, () -> Thread.currentThread().isInterrupted());
    }

    public static void beforeRequest(String source, java.util.function.BooleanSupplier cancelled) throws IOException {
        beforeRequest(source, cancelled, true);
    }

    static void beforeRequest(String source, java.util.function.BooleanSupplier cancelled, boolean mayRequestConsent) throws IOException {
        Context app = application;
        if (app == null) throw new IOException("VPN settings are unavailable. Playback was not started.");
        if (Looper.myLooper() == Looper.getMainLooper()) throw new IOException("Playback network requests require a worker thread.");
        CompletableFuture<Void> request = prepare(app, source, mayRequestConsent);
        long deadline = SystemClock.elapsedRealtime() + 65000;
        try {
            while (true) {
                if (cancelled.getAsBoolean()) { request.cancel(false); throw new IOException("Playback request was cancelled."); }
                if (SystemClock.elapsedRealtime() >= deadline) throw new java.util.concurrent.TimeoutException();
                try { request.get(250, TimeUnit.MILLISECONDS); return; }
                catch (java.util.concurrent.TimeoutException waiting) { }
            }
        }
        catch (InterruptedException interrupted) {
            request.cancel(false);
            Thread.currentThread().interrupt();
            throw new IOException("Playback request was cancelled.");
        } catch (java.util.concurrent.ExecutionException failure) {
            // The reason worked out when the request failed, instead of one message for every cause.
            Throwable cause = failure.getCause();
            String message = cause == null ? null : cause.getMessage();
            throw new IOException(message != null && !message.isEmpty()
                    ? message : "VPN protection could not be verified. Playback was not started.");
        } catch (java.util.concurrent.TimeoutException failure) {
            request.cancel(false);
            throw new IOException("VPN connection timed out. Playback was not started.");
        }
    }

    static boolean hasRequest(String token) {
        Pending request = pending;
        return request != null && request.token.equals(token);
    }

    /** Native HTTP/HTTPS players use a local proxy; its WireGuard side stays idle until HTTP arrives. */
    public static CompletableFuture<NativeProxy> proxyForNativePlayer(Context context) {
        CompletableFuture<NativeProxy> result = new CompletableFuture<>();
        Context app = context.getApplicationContext();
        worker.execute(() -> {
            if (result.isDone()) return;
            try {
                if (profilesRestoring) throw new IOException("VPN profiles are being restored.");
                VpnPreferences settings = settings();
                if (!settings.getMode().isPlaybackScoped()) { result.complete(null); return; }
                proxyReady(new ProxyRequest(app, settings.getSelectedProfileId(), settings.getMode(), result));
            } catch (Exception failure) { result.completeExceptionally(prepareFailure(failure, "HTTP playback protection could not be prepared.")); }
        });
        return result;
    }

    public static final class NativeProxy implements AutoCloseable {
        private final Context app;
        private final HttpStreamTunnel proxy;
        private final java.util.concurrent.atomic.AtomicBoolean closed = new java.util.concurrent.atomic.AtomicBoolean();
        private NativeProxy(Context app, HttpStreamTunnel proxy) { this.app = app; this.proxy = proxy; }
        public String address() { return "http://nuvio:" + proxy.token + "@127.0.0.1:" + proxy.port; }
        @Override public void close() {
            if (!closed.compareAndSet(false, true)) return;
            worker.execute(() -> {
                synchronized (nativeLeases) {
                    int remaining = nativeLeases.getOrDefault(proxy.token, 1) - 1;
                    if (remaining <= 0) nativeLeases.remove(proxy.token); else nativeLeases.put(proxy.token, remaining);
                }
                // A short handoff grace period avoids tearing down a proxy between channel changes.
                worker.schedule(() -> VpnConnectionService.releaseProxy(app, proxy.token), 2, TimeUnit.SECONDS);
            });
        }
    }

    static boolean retireUnusedProxy(HttpStreamTunnel proxy) {
        synchronized (nativeLeases) {
            if (nativeLeases.getOrDefault(proxy.token, 0) != 0
                    || (pending != null && pending.mode.isPlaybackScoped())) return false;
            proxy.retiring = true;
            return true;
        }
    }

    private static void proxyReady(ProxyRequest request) {
        try {
            if (profilesRestoring) throw new IOException("VPN profiles are being restored.");
            VpnPreferences settings = new AndroidVpnSettings(request.app).read();
            if (settings.getMode() != request.mode || !java.util.Objects.equals(request.profile, settings.getSelectedProfileId()))
                throw new IOException("VPN settings changed before playback started.");
            synchronized (nativeLeases) {
                HttpStreamTunnel proxy = VpnConnectionService.readyProxy(request.profile);
                if (proxy != null) {
                    if (request.result.isDone()) VpnConnectionService.releaseProxy(request.app, proxy.token);
                    else {
                        nativeLeases.put(proxy.token, nativeLeases.getOrDefault(proxy.token, 0) + 1);
                        NativeProxy lease = new NativeProxy(request.app, proxy);
                        if (!request.result.complete(lease)) lease.close();
                    }
                    return;
                }
            }
            if (SystemClock.elapsedRealtime() - request.since > 30000) throw new IOException("HTTP playback protection timed out.");
            if (!VpnConnectionService.isRunning()) {
                if (request.result.isDone()) return;
                VpnConnectionService.standby(request.app, request.profile, request.mode);
            } else if (VpnConnectionService.snapshot().phase == VpnConnectionService.Phase.ERROR) {
                VpnConnectionService.disconnect(request.app);
            }
            worker.schedule(() -> proxyReady(request), 250, TimeUnit.MILLISECONDS);
        } catch (Exception failure) { request.result.completeExceptionally(prepareFailure(failure, "HTTP playback protection could not be prepared.")); }
    }

    private static final class ProxyRequest {
        final Context app;
        final String profile;
        final ProtectionMode mode;
        final CompletableFuture<NativeProxy> result;
        final long since = SystemClock.elapsedRealtime();
        ProxyRequest(Context app, String profile, ProtectionMode mode, CompletableFuture<NativeProxy> result) {
            this.app = app; this.profile = profile; this.mode = mode; this.result = result;
        }
    }

    public static CompletableFuture<Void> prepare(Context context, String source) {
        return prepare(context, source, true);
    }

    private static CompletableFuture<Void> prepare(Context context, String source, boolean mayRequestConsent) {
        CompletableFuture<Void> result = new CompletableFuture<>();
        Context app = context.getApplicationContext();
        worker.execute(() -> {
            try {
                if (profilesRestoring) throw new IOException("VPN profiles are being restored.");
                VpnPreferences settings = settings();
                if (settings.getMode() == ProtectionMode.OFF) { result.complete(null); return; }
                URI uri = source == null ? null : new URI(source);
                String scheme = uri == null ? null : uri.getScheme();
                boolean remote = scheme != null && !"file".equalsIgnoreCase(scheme)
                        && !"content".equalsIgnoreCase(scheme) && !"asset".equalsIgnoreCase(scheme);
                if (!remote
                        || (settings.getMode() == ProtectionMode.HTTP_ONLY && !"http".equalsIgnoreCase(scheme))) {
                    result.complete(null);
                    return;
                }
                if (settings.getMode().isPlaybackScoped()) {
                    StreamRoutePolicy.Route route = playbackRoute(uri, settings.getMode());
                    if (route == StreamRoutePolicy.Route.DIRECT) { result.complete(null); return; }
                    if (route == StreamRoutePolicy.Route.BLOCK) throw new IOException("Unsupported protected stream address.");
                }
                requestTunnel(app, settings, result, mayRequestConsent, false);
            } catch (Exception | LinkageError failure) {
                result.completeExceptionally(prepareFailure(failure, "VPN protection could not be prepared. Check your selected profile and scope."));
            }
        });
        return result;
    }

    /** Runs on the playback actor for both media demand and foreground Full app startup. */
    private static void requestTunnel(Context app, VpnPreferences settings, CompletableFuture<Void> result,
                                      boolean mayRequestConsent, boolean automatic) throws Exception {
        String profile = settings.getSelectedProfileId();
        if (profile == null) throw new IOException("Select a VPN profile in Settings before playing.");
        if (VpnConnectionService.verifiedFor(profile, settings.getMode())) { result.complete(null); return; }
        // Not verified right now: have the connection checked on its next tick rather than at its next scheduled check.
        VpnConnectionService.checkSoon();
        if (pending != null && (!pending.profile.equals(profile) || pending.mode != settings.getMode()
                || !pending.currentAutomaticIntent())) {
            Pending obsolete = pending;
            pending = null;
            obsolete.result.completeExceptionally(new IOException("VPN settings changed before the connection started."));
        }
        if (pending == null) {
            int user = activeUserProfile;
            long revision = settingsRevision.get();
            // Validate the selected protocol and routes before consent or service creation.
            try (com.nuvio.vpn.core.ProfileEnvelope.Opened opened = new AndroidProfileStore(app).open(profile)) {
                if (opened.getProtocol() == com.nuvio.vpn.core.ProfileImport.Protocol.OPENVPN) OpenVpnSession.requireReady(opened.copyContents());
                else WireGuardProfiles.prepareSelected(app, settings.getMode());
            }
            if (automatic && (!hasForegroundHost() || activeUserProfile != user || revision != settingsRevision.get())) {
                result.complete(null);
                return;
            }
            Intent consent = settings.getMode().isPlaybackScoped() ? null : android.net.VpnService.prepare(app);
            if (consent != null && !mayRequestConsent) {
                result.completeExceptionally(new IOException("Android VPN permission is required for Full app protection."));
                return;
            }
            Pending request = new Pending(app, profile, settings.getMode(), automatic);
            synchronized (nativeLeases) { pending = request; }
            if ((app.getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0)
                android.util.Log.i("NuvioVpn", (automatic ? "foreground_requested_vpn; scope=" : "stream_requested_vpn; scope=") + request.mode.name());
            if (consent == null) start(request);
            else main.post(() -> {
                if (pending != request) return;
                boolean valid;
                try {
                    VpnPreferences current = new AndroidVpnSettings(request.app).read();
                    valid = !profilesRestoring && request.currentAutomaticIntent()
                            && current.getMode() == request.mode && request.profile.equals(current.getSelectedProfileId());
                } catch (IOException failure) { valid = false; }
                if (!valid || (request.automatic && !hasForegroundHost())) {
                    fail(request, "VPN settings changed before permission was requested.");
                    return;
                }
                try {
                    app.startActivity(new Intent(app, VpnPlaybackConsentActivity.class)
                            .putExtra("request", request.token)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (RuntimeException failure) {
                    fail(request, "Open VPN settings to grant Android VPN permission.");
                }
            });
            worker.schedule(() -> check(request), 250, TimeUnit.MILLISECONDS);
        }
        Pending request = pending;
        if (request != null && !automatic) request.playbackDemand = true;
        // start() can schedule a failure on this actor; that exact pending future remains the gate.
        if (request != null) request.result.whenComplete((value, error) -> {
            if (error == null) result.complete(null); else result.completeExceptionally(error);
        });
    }

    private static void start(Pending request) {
        try {
            if (pending != request || request.started) return;
            if (!request.currentAutomaticIntent()) throw new IOException("VPN settings changed.");
            VpnPreferences settings = new AndroidVpnSettings(request.app).read();
            if (settings.getMode() != request.mode || !request.profile.equals(settings.getSelectedProfileId()))
                throw new IOException("VPN settings changed.");
            if (VpnConnectionService.isRunning()) {
                VpnConnectionService.Phase phase = VpnConnectionService.snapshot().phase;
                HttpStreamTunnel proxy = VpnConnectionService.readyProxy(request.profile);
                if (request.mode.isPlaybackScoped() && proxy != null && !proxy.isConfigured()) {
                    request.started = true;
                    VpnConnectionService.demandHttp(request.app, request.profile);
                    return;
                }
                if (VpnConnectionService.ownsProfile(request.profile, request.mode)
                        && phase != VpnConnectionService.Phase.ERROR
                        && phase != VpnConnectionService.Phase.STANDBY
                        && phase != VpnConnectionService.Phase.IDLE) {
                    request.started = true;
                    return;
                }
                VpnConnectionService.disconnect(request.app);
                worker.schedule(() -> start(request), 250, TimeUnit.MILLISECONDS);
                return;
            }
            if (request.automatic && !request.playbackDemand && !request.consentGranted && !hasForegroundHost()) {
                fail(request, "Nuvio left the foreground before Full app protection could start.");
                return;
            }
            request.started = true;
            VpnConnectionService.connect(request.app, request.profile, request.mode);
        } catch (Exception failure) { fail(request, "VPN connection could not start. Check VPN settings."); }
    }

    private static void check(Pending request) {
        if (pending != request) return;
        try {
            VpnPreferences settings = new AndroidVpnSettings(request.app).read();
            if (!request.currentAutomaticIntent()
                    || settings.getMode() != request.mode || !request.profile.equals(settings.getSelectedProfileId())) {
                fail(request, "VPN settings changed before the connection started."); return;
            }
            if (VpnConnectionService.verifiedFor(request.profile, request.mode)) {
                pending = null;
                request.result.complete(null);
                return;
            }
            if (request.started && VpnConnectionService.snapshot().phase == VpnConnectionService.Phase.ERROR) {
                fail(request, VpnConnectionService.snapshot().authRejected ? request.app.getString(R.string.vpn_auth_rejected)
                        : withReason("VPN could not be verified. Playback was not started.")); return;
            }
            if (SystemClock.elapsedRealtime() - request.since > 60000) {
                fail(request, withReason("VPN connection timed out. Playback was not started.")); return;
            }
            worker.schedule(() -> check(request), 250, TimeUnit.MILLISECONDS);
        } catch (Exception failure) { fail(request, "VPN settings could not be read. Playback was not started."); }
    }

    static void consentResult(String token, boolean granted) {
        worker.execute(() -> {
            if (pending == null || !pending.token.equals(token)) return;
            Pending request = pending;
            if (granted) {
                request.consentGranted = true;
                start(request);
            } else fail(request, "VPN permission was declined. Playback was not started.");
        });
    }

    private static void fail(Pending expected, String message) {
        worker.execute(() -> {
            if (pending != expected) return;
            pending = null;
            report("VPN connection blocked: " + message);
            expected.result.completeExceptionally(new IOException(message));
        });
    }

    private static void fail(String message) {
        report("playback blocked: " + message);
        // All pending state belongs to this actor, including UI-originated failures.
        worker.execute(() -> {
            Pending request = pending;
            pending = null;
            if (request != null) request.result.completeExceptionally(new IOException(message));
        });
    }

    private static final class Pending {
        final Context app;
        final String token = java.util.UUID.randomUUID().toString();
        final String profile;
        final ProtectionMode mode;
        final long since = SystemClock.elapsedRealtime();
        final CompletableFuture<Void> result = new CompletableFuture<>();
        final boolean automatic;
        final int automaticUser;
        final long automaticRevision;
        boolean started, playbackDemand, consentGranted;
        Pending(Context app, String profile, ProtectionMode mode, boolean automatic) {
            this.app = app; this.profile = profile; this.mode = mode;
            this.automatic = automatic;
            automaticUser = activeUserProfile;
            automaticRevision = settingsRevision.get();
        }
        boolean currentAutomaticIntent() {
            return !automatic || (automaticUser == activeUserProfile && automaticRevision == settingsRevision.get());
        }
    }
}
