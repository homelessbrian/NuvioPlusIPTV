package com.nuvio.vpn.android;

import com.nuvio.vpn.core.ProtectionMode;
import com.nuvio.vpn.core.StreamRoutePolicy;
import com.nuvio.vpn.core.VpnPreferences;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import okhttp3.Call;
import okhttp3.ConnectionPool;
import okhttp3.Dispatcher;
import okhttp3.OkHttpClient;
import okhttp3.Request;

/** Protected HTTP calls retain the baseline client's TLS, headers, timeouts and interceptors. */
public final class VpnHttpClient implements Call.Factory {
    private static final String REFRESH_HEADER = "X-Nuvio-Vpn-Refresh";
    private static final List<ClientRef> liveClients = new ArrayList<>();
    private static final java.util.concurrent.atomic.AtomicLong poolRevision = new java.util.concurrent.atomic.AtomicLong();
    private static final ThreadLocal<Call> activeCall = new ThreadLocal<>();
    private static final List<Proxy> BLOCKED = Collections.singletonList(
            new Proxy(Proxy.Type.HTTP, new InetSocketAddress("127.0.0.1", 1)));
    private final OkHttpClient baseline;
    private final boolean refresh;
    private final okhttp3.Interceptor requestRouting;
    private OkHttpClient current;
    private String currentKey;

    public VpnHttpClient(OkHttpClient baseline) { this(baseline, false); }

    private VpnHttpClient(OkHttpClient baseline, boolean refresh) {
        this(baseline, refresh, null);
    }

    private VpnHttpClient(OkHttpClient baseline, boolean refresh, okhttp3.Interceptor requestRouting) {
        this.baseline = baseline;
        this.refresh = refresh;
        this.requestRouting = requestRouting;
    }

    /** Retain this factory with the playlist or guide client. Allows slow plaintext refresh responses. */
    public static VpnHttpClient wrapForRefresh(OkHttpClient baseline) {
        return new VpnHttpClient(baseline, true);
    }

    /** Route before the VPN guard so every alternate destination is checked independently. */
    public static VpnHttpClient wrapForRefresh(OkHttpClient baseline, okhttp3.Interceptor requestRouting) {
        return new VpnHttpClient(baseline, true, requestRouting);
    }

    // Small shared cache keeps range/subtitle/probe callers from creating a pool per request.
    private static final java.util.LinkedHashMap<OkHttpClient, VpnHttpClient> factories =
            new java.util.LinkedHashMap<>(16, 0.75f, true);
    public static synchronized VpnHttpClient wrap(OkHttpClient baseline) {
        VpnHttpClient factory = factories.get(baseline);
        if (factory != null) return factory;
        factory = new VpnHttpClient(baseline);
        factories.put(baseline, factory);
        if (factories.size() > 32) {
            java.util.Iterator<VpnHttpClient> oldest = factories.values().iterator();
            VpnHttpClient retired = oldest.next(); oldest.remove();
            synchronized (retired) { if (retired.current != null) retired.current.connectionPool().evictAll(); }
        }
        return factory;
    }

    public OkHttpClient routedClient() throws IOException {
        if (refresh && VpnPlaybackProtection.activeUserProfile() <= 0)
            throw new IOException("The Nuvio profile is not ready. Retry the update.");
        return client(VpnPlaybackProtection.settingsForCall());
    }

    @Override public Call newCall(Request request) {
        try { return routedClient().newCall(request); }
        catch (IOException unavailable) {
            OkHttpClient.Builder blocked = baseline.newBuilder();
            blocked.interceptors().add(0, chain -> {
                throw refresh ? unavailable : new IOException("VPN settings are unavailable. Playback was not started.");
            });
            return blocked.build().newCall(request);
        }
    }

    private synchronized OkHttpClient client(VpnPreferences settings) {
        ProtectionMode mode = settings.getMode();
        String profile = mode == ProtectionMode.OFF ? null : settings.getSelectedProfileId();
        String key = mode.name() + ":" + profile + ":" + VpnConnectionService.epoch() + ":" + poolRevision.get();
        if (current != null && key.equals(currentKey)) return current;
        if (current != null) current.connectionPool().evictAll();
        Dispatcher dispatcher = new Dispatcher(baseline.dispatcher().executorService());
        dispatcher.setMaxRequests(baseline.dispatcher().getMaxRequests());
        dispatcher.setMaxRequestsPerHost(baseline.dispatcher().getMaxRequestsPerHost());
        OkHttpClient.Builder builder = baseline.newBuilder().dispatcher(dispatcher).connectionPool(new ConnectionPool());
        builder.interceptors().add(0, chain -> {
            VpnPlaybackProtection.beforeRequest(chain.request().url().toString(), () -> chain.call().isCanceled(), !refresh);
            VpnPreferences latest = VpnPlaybackProtection.settings();
            if (latest.getMode() != mode || (mode != ProtectionMode.OFF && !Objects.equals(profile, latest.getSelectedProfileId())))
                throw new IOException(refresh ? "VPN settings changed. Retry the update." : "VPN settings changed. Retry playback.");
            Call previous = activeCall.get();
            activeCall.set(chain.call());
            try { return chain.proceed(chain.request()); }
            finally { if (previous == null) activeCall.remove(); else activeCall.set(previous); }
        });
        if (mode.isPlaybackScoped()) {
            builder.proxy(null).proxySelector(new HttpOnlySelector(baseline, profile, mode));
            // A pooled connection can be reused without asking ProxySelector again. Recheck the
            // actual socket for every exchange, including redirects, before it sends request data.
            builder.networkInterceptors().add(0, chain -> {
                URI uri = chain.request().url().uri();
                Proxy actual = chain.connection().route().proxy();
                StreamRoutePolicy.Route route = VpnPlaybackProtection.playbackRoute(uri, mode);
                if (route == StreamRoutePolicy.Route.BLOCK
                        || (route == StreamRoutePolicy.Route.TUNNEL
                            && !usesPlaybackProxy(actual, VpnConnectionService.httpProxy(profile)))
                        || (route == StreamRoutePolicy.Route.DIRECT && actual.type() != Proxy.Type.DIRECT
                            && VpnPlaybackProtection.isLanDestination(uri))) {
                    poolRevision.incrementAndGet();
                    throw new java.net.ProtocolException("The playback network route changed. Retry playback.");
                }
                return chain.proceed(refresh ? refreshRequest(chain.request(), route) : chain.request());
            });
            builder.proxyAuthenticator((route, response) -> {
                HttpStreamTunnel proxy = VpnConnectionService.httpProxy(profile);
                if (route != null && usesPlaybackProxy(route.proxy(), proxy)) {
                    if (response.request().header("Proxy-Authorization") != null) return null;
                    return response.request().newBuilder().header("Proxy-Authorization", okhttp3.Credentials.basic("nuvio", proxy.token)).build();
                }
                return baseline.proxyAuthenticator().authenticate(route, response);
            });
        }
        if (requestRouting != null) builder.interceptors().add(0, requestRouting);
        current = builder.build();
        currentKey = key;
        synchronized (liveClients) {
            liveClients.removeIf(reference -> reference.get() == null);
            liveClients.add(new ClientRef(current, mode));
        }
        return current;
    }

    private static final class ClientRef extends WeakReference<OkHttpClient> {
        final ProtectionMode mode;
        ClientRef(OkHttpClient client, ProtectionMode mode) { super(client); this.mode = mode; }
    }
    static void invalidate() {
        boolean off;
        try { off = VpnPlaybackProtection.settings().getMode() == ProtectionMode.OFF; }
        catch (IOException failure) { off = false; }
        poolRevision.incrementAndGet();
        List<OkHttpClient> active = new ArrayList<>();
        synchronized (liveClients) {
            liveClients.removeIf(reference -> reference.get() == null);
            for (ClientRef reference : liveClients) {
                OkHttpClient client = reference.get();
                if (client != null && !(off && reference.mode == ProtectionMode.OFF)) active.add(client);
            }
        }
        for (OkHttpClient client : active) { client.dispatcher().cancelAll(); client.connectionPool().evictAll(); }
    }

    /** Use the original URLConnection except where HTTP-only routing needs an explicit proxy. */
    public static HttpURLConnection openConnection(URL address) throws IOException {
        return openConnection(address, Connections.baseline);
    }
    public static HttpURLConnection openConnection(URL address, OkHttpClient baseline) throws IOException {
        VpnPlaybackProtection.beforeRequest(address.toString());
        VpnPreferences settings = VpnPlaybackProtection.settings();
        if (!settings.getMode().isPlaybackScoped())
            return (HttpURLConnection) address.openConnection();
        if ("https".equalsIgnoreCase(address.getProtocol()))
            return new PlaybackHttpsURLConnection(address, wrap(baseline).client(settings));
        return new PlaybackHttpURLConnection(address, wrap(baseline).client(settings));
    }
    /**
     * Like {@link #openConnection(URL)}, but {@code client} carries the request in every VPN mode,
     * so its own settings (e.g. its address lookup) apply with the VPN off too.
     */
    public static HttpURLConnection openConnectionWith(URL address, OkHttpClient client) throws IOException {
        VpnPlaybackProtection.beforeRequest(address.toString());
        OkHttpClient routed = wrap(client).client(VpnPlaybackProtection.settings());
        if ("https".equalsIgnoreCase(address.getProtocol()))
            return new PlaybackHttpsURLConnection(address, routed);
        return new PlaybackHttpURLConnection(address, routed);
    }
    private static final class Connections {
        static final OkHttpClient baseline = new OkHttpClient();
    }

    /** Only the authenticated local proxy needs the marker, including after a redirect. */
    static Request refreshRequest(Request request, StreamRoutePolicy.Route route) {
        if (route == StreamRoutePolicy.Route.TUNNEL && !request.url().isHttps())
            return request.newBuilder().header(REFRESH_HEADER, "1").build();
        if (request.header(REFRESH_HEADER) != null)
            return request.newBuilder().removeHeader(REFRESH_HEADER).build();
        return request;
    }

    private static boolean usesPlaybackProxy(Proxy route, HttpStreamTunnel proxy) {
        if (proxy == null || route.type() != Proxy.Type.HTTP || !(route.address() instanceof InetSocketAddress)) return false;
        InetSocketAddress address = (InetSocketAddress) route.address();
        return address.getPort() == proxy.port && address.getAddress() != null && address.getAddress().isLoopbackAddress();
    }

    private static final class HttpOnlySelector extends ProxySelector {
        private final OkHttpClient baseline;
        private final String profile;
        private final ProtectionMode mode;
        HttpOnlySelector(OkHttpClient baseline, String profile, ProtectionMode mode) { this.baseline = baseline; this.profile = profile; this.mode = mode; }
        @Override public List<Proxy> select(URI uri) {
            StreamRoutePolicy.Route route = StreamRoutePolicy.decide(uri, mode, true);
            if (route == StreamRoutePolicy.Route.BLOCK) return BLOCKED;
            if (StreamRoutePolicy.decide(uri, ProtectionMode.APP_WIDE, true) == StreamRoutePolicy.Route.DIRECT
                    || VpnPlaybackProtection.isLanDestination(uri))
                return Collections.singletonList(Proxy.NO_PROXY);
            if (route == StreamRoutePolicy.Route.DIRECT) {
                if (baseline.proxy() != null) return Collections.singletonList(baseline.proxy());
                ProxySelector selector = baseline.proxySelector();
                return selector == null ? Collections.singletonList(Proxy.NO_PROXY) : selector.select(uri);
            }
            try {
                Call call = activeCall.get();
                VpnPlaybackProtection.beforeRequest(uri.toString(), () -> call != null && call.isCanceled());
                VpnPreferences latest = VpnPlaybackProtection.settings();
                HttpStreamTunnel proxy = VpnConnectionService.httpProxy(profile);
                if (latest.getMode() == mode && Objects.equals(profile, latest.getSelectedProfileId()) && proxy != null)
                    return Collections.singletonList(new Proxy(Proxy.Type.HTTP, new InetSocketAddress("127.0.0.1", proxy.port)));
            } catch (IOException failure) { /* A required tunnel must never select a direct fallback. */ }
            return BLOCKED;
        }
        @Override public void connectFailed(URI uri, SocketAddress address, IOException failure) {
            if (VpnPlaybackProtection.playbackRoute(uri, mode) == StreamRoutePolicy.Route.DIRECT && baseline.proxySelector() != null)
                baseline.proxySelector().connectFailed(uri, address, failure);
        }
    }
}
