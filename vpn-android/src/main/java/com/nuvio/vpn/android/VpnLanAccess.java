package com.nuvio.vpn.android;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.IpPrefix;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.RouteInfo;
import android.os.Build;
import android.os.Process;
import com.nuvio.vpn.core.ProtectionMode;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Per-device permission to reach numeric private addresses on the current physical LAN. */
public final class VpnLanAccess {
    private static final String PREFS = "nuvio_vpn_home_bypass";
    private static final String ENABLED = "allow_connected_lan";

    private VpnLanAccess() { }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static synchronized boolean enabled(Context context) {
        try { return prefs(context).getBoolean(ENABLED, false); }
        catch (RuntimeException unavailable) { return false; }
    }

    /** Called on a worker. Persist before changing routing or notifying any clients. */
    public static boolean setEnabled(Context context, boolean value) {
        Context app = context.getApplicationContext();
        synchronized (VpnLanAccess.class) {
            try {
                SharedPreferences prefs = prefs(app);
                boolean previous = prefs.getBoolean(ENABLED, false);
                if (previous == value) return true;
                if (!prefs.edit().putBoolean(ENABLED, value).commit()) {
                    // SharedPreferences can expose a new in-memory value even after a failed disk write.
                    prefs.edit().putBoolean(ENABLED, previous).commit();
                    return false;
                }
            } catch (RuntimeException unavailable) { return false; }
        }
        VpnHttpClient.invalidate();
        VpnPlaybackProtection.publishSelectionChange();
        VpnHomeBypass.lanAccessChanged(app);
        return true;
    }

    public static boolean isLocalDestination(Context context, URI destination) {
        long address = privateHttpAddress(destination);
        if (address < 0) return false;
        for (HomeBypassRoutes.Cidr prefix : connectedPrefixes(context)) {
            if (prefix.contains(address)) return true;
        }
        return false;
    }

    static long privateHttpAddress(URI destination) {
        if (destination == null || !("http".equalsIgnoreCase(destination.getScheme())
                || "https".equalsIgnoreCase(destination.getScheme()))) return -1;
        String host = destination.getHost();
        long address = HomeBypassRoutes.parse(host);
        // Reject alternative/ambiguous textual encodings, and never resolve a name for this check.
        if (!isPrivate(address) || !HomeBypassRoutes.format(address).equals(host)) return -1;
        return address;
    }

    private static boolean isPrivate(long address) {
        return (address >>> 24) == 10 || (address >>> 20) == 0xac1 || (address >>> 16) == 0xc0a8;
    }

    static List<HomeBypassRoutes.Cidr> connectedPrefixes(Context context) {
        if (!enabled(context)) return Collections.emptyList();
        try {
            ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
            if (manager == null) return Collections.emptyList();
            Network active = manager.getActiveNetwork();
            if (active == null) return Collections.emptyList();
            Network physical = physicalDefault(manager, active);
            if (physical == null) return Collections.emptyList();
            List<HomeBypassRoutes.Cidr> prefixes = onLinkPrefixes(manager.getLinkProperties(physical));
            // A handoff can occur between the individual connectivity queries.
            return active.equals(manager.getActiveNetwork()) ? prefixes : Collections.emptyList();
        } catch (RuntimeException unavailable) { return Collections.emptyList(); }
    }

    @SuppressWarnings("deprecation")
    private static Network physicalDefault(ConnectivityManager manager, Network active) {
        NetworkCapabilities caps = manager.getNetworkCapabilities(active);
        if (isLan(caps)) return active;
        if (caps == null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return null;
        // Under a Full app VPN Android returns the VPN as the app default. Only consider the
        // underlay of our own VPN. Android exposes its owner to that VPN app starting at API 30.
        if (Build.VERSION.SDK_INT >= 30) {
            if (caps.getOwnerUid() != Process.myUid()) return null;
        } else if (!VpnConnectionService.isRunning()
                || VpnConnectionService.snapshot().mode != ProtectionMode.APP_WIDE) return null;

        // This legacy API specifically reports the active VPN's underlying network type.
        // Multiple networks of that type are ambiguous, regardless of enumeration order.
        NetworkInfo underlying = manager.getActiveNetworkInfo();
        if (underlying == null || !underlying.isConnected()) return null;
        int transport;
        if (underlying.getType() == ConnectivityManager.TYPE_WIFI) transport = NetworkCapabilities.TRANSPORT_WIFI;
        else if (underlying.getType() == ConnectivityManager.TYPE_ETHERNET) transport = NetworkCapabilities.TRANSPORT_ETHERNET;
        else return null;
        Network match = null;
        for (Network network : manager.getAllNetworks()) {
            NetworkCapabilities candidate = manager.getNetworkCapabilities(network);
            if (!isLan(candidate) || !candidate.hasTransport(transport)) continue;
            NetworkInfo info = manager.getNetworkInfo(network);
            if (info == null || !info.isConnected()) continue;
            if (match != null) return null;
            match = network;
        }
        return match;
    }

    private static boolean isLan(NetworkCapabilities caps) {
        return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                && !caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
                && (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET));
    }

    static List<HomeBypassRoutes.Cidr> onLinkPrefixes(LinkProperties link) {
        if (link == null || link.getInterfaceName() == null) return Collections.emptyList();
        List<HomeBypassRoutes.Cidr> prefixes = new ArrayList<>();
        List<RouteInfo> routes = link.getRoutes();
        for (RouteInfo route : routes) {
            if (!directRoute(link, route)) continue;
            IpPrefix destination = route.getDestination();
            if (!(destination.getAddress() instanceof Inet4Address)) continue;
            HomeBypassRoutes.Cidr subnet = new HomeBypassRoutes.Cidr(
                    ipv4(destination.getAddress()), destination.getPrefixLength());
            if (!isPrivate(subnet.first()) || !isPrivate(subnet.last())
                    || hasRoutedException(link, routes, subnet)) continue;
            // A route alone can describe a static route. Require the interface itself to have
            // an IPv4 address and netmask for the same subnet.
            for (LinkAddress address : link.getLinkAddresses()) {
                if (address.getAddress() instanceof Inet4Address && address.getPrefixLength() == subnet.prefix
                        && subnet.contains(ipv4(address.getAddress()))) {
                    prefixes.add(subnet);
                    break;
                }
            }
        }
        prefixes.sort((a, b) -> {
            int byNetwork = Long.compare(a.network, b.network);
            return byNetwork != 0 ? byNetwork : Integer.compare(a.prefix, b.prefix);
        });
        return prefixes;
    }

    private static boolean directRoute(LinkProperties link, RouteInfo route) {
        if (!link.getInterfaceName().equals(route.getInterface())) return false;
        if (Build.VERSION.SDK_INT >= 33 && route.getType() != RouteInfo.RTN_UNICAST) return false;
        InetAddress gateway = route.getGateway();
        return gateway == null || gateway.isAnyLocalAddress();
    }

    // A more-specific gateway or unreachable route overrides the ordinary on-link route. Do not
    // exclude this subnet from the VPN when the exclusion would include those destinations.
    private static boolean hasRoutedException(LinkProperties link, List<RouteInfo> routes, HomeBypassRoutes.Cidr subnet) {
        for (RouteInfo route : routes) {
            IpPrefix destination = route.getDestination();
            if (destination.getPrefixLength() >= subnet.prefix && destination.getAddress() instanceof Inet4Address
                    && subnet.contains(ipv4(destination.getAddress())) && !directRoute(link, route)) return true;
        }
        return false;
    }

    private static long ipv4(InetAddress ip) {
        long result = 0;
        for (byte b : ip.getAddress()) result = (result << 8) | (b & 0xff);
        return result;
    }
}
