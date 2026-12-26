package com.nuvio.vpn.android;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import java.io.IOException;
import java.net.InetAddress;
import java.util.Arrays;
import java.util.List;

/**
 * Address lookups under the VPN, for the few clients that skip it on purpose. Marking their sockets
 * is not enough: the lookup still goes into the tunnel, and with the VPN's server out of reach it is
 * never answered, so no request is ever made. Nothing else asks here.
 */
public final class VpnOutsideLookup {
    private VpnOutsideLookup() {}

    /** Null when no VPN is carrying the app, or nothing under it answers: use the normal lookup. */
    public static List<InetAddress> lookup(String host) {
        Context app = VpnPlaybackProtection.application;
        if (app == null) return null;
        try {
            ConnectivityManager manager = app.getSystemService(ConnectivityManager.class);
            NetworkCapabilities active = manager.getNetworkCapabilities(manager.getActiveNetwork());
            if (active == null || !active.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return null;
            for (Network network : manager.getAllNetworks()) {
                NetworkCapabilities caps = manager.getNetworkCapabilities(network);
                if (caps == null || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                        || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue;
                try {
                    return Arrays.asList(network.getAllByName(host));
                } catch (IOException unanswered) {
                    // Another network may answer.
                }
            }
        } catch (RuntimeException unavailable) {
            return null;
        }
        return null;
    }
}
