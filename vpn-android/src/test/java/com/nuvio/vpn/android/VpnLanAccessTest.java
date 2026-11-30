package com.nuvio.vpn.android;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.IpPrefix;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.RouteInfo;
import java.net.InetAddress;
import java.net.URI;
import java.util.Collections;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowConnectivityManager;
import org.robolectric.shadows.ShadowNetworkCapabilities;
import org.robolectric.shadows.ShadowNetworkInfo;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class VpnLanAccessTest {
    private Context context;
    private ShadowConnectivityManager connectivity;
    private Network active;
    private LinkProperties wifi;
    private static final URI LOCAL = URI.create("https://192.168.1.10:3000/stremio/manifest.json");

    @Before public void connectWifi() throws Exception {
        context = RuntimeEnvironment.getApplication();
        ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
        connectivity = shadowOf(manager);
        NetworkInfo info = ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED,
                ConnectivityManager.TYPE_WIFI, 0, true, true);
        connectivity.setActiveNetworkInfo(info);
        active = manager.getActiveNetwork();
        setTransport(NetworkCapabilities.TRANSPORT_WIFI);
        wifi = link("192.168.1.20", 24);
        addRoute(wifi, "192.168.1.0", 24, null, RouteInfo.RTN_UNICAST);
        connectivity.setLinkProperties(active, wifi);
    }

    @Test public void requiresOptInAndAnOnLinkAddressAtRequestTime() throws Exception {
        assertFalse(VpnLanAccess.enabled(context));
        assertFalse(VpnLanAccess.isLocalDestination(context, LOCAL));
        assertTrue(VpnLanAccess.setEnabled(context, true));
        assertTrue(VpnLanAccess.isLocalDestination(context, LOCAL));
        assertFalse(VpnLanAccess.isLocalDestination(context, URI.create("http://192.168.2.10")));
        connectivity.setLinkProperties(active, link("192.168.2.20", 24));
        assertFalse(VpnLanAccess.isLocalDestination(context, LOCAL));
        connectivity.setLinkProperties(active, wifi);
        assertTrue(VpnLanAccess.setEnabled(context, false));
        assertFalse(VpnLanAccess.isLocalDestination(context, LOCAL));
    }

    @Test public void acceptsOnlyCanonicalPrivateHttpAddresses() {
        for (String uri : new String[]{
                "http://localhost", "https://aio.local", "http://192.168.1.10.example.com",
                "http://192.168.1.10@public.example", "http://010.000.000.001",
                "http://0xC0A8010A", "http://3232235786", "http://127.0.0.1",
                "http://169.254.169.254", "http://100.64.0.1", "http://172.32.0.1",
                "http://8.8.8.8", "http://[::ffff:192.168.1.10]", "file://192.168.1.10/file"
        }) assertEquals(uri, -1, VpnLanAccess.privateHttpAddress(URI.create(uri)));
        for (String host : new String[]{"10.0.0.1", "172.16.0.1", "172.31.255.254", "192.168.255.254"}) {
            assertEquals(HomeBypassRoutes.parse(host), VpnLanAccess.privateHttpAddress(URI.create("HtTp://" + host)));
        }
    }

    @Test public void routedPrivateAndDefaultAndUnreachablePrefixesNeverQualify() throws Exception {
        LinkProperties link = link("192.168.1.20", 24);
        addRoute(link, "192.168.1.0", 24, "192.168.1.254", RouteInfo.RTN_UNICAST);
        addRoute(link, "10.1.1.0", 24, null, RouteInfo.RTN_UNICAST);
        addRoute(link, "0.0.0.0", 0, null, RouteInfo.RTN_UNICAST);
        assertTrue(VpnLanAccess.onLinkPrefixes(link).isEmpty());
        addRoute(wifi, "192.168.1.10", 32, "192.168.1.254", RouteInfo.RTN_UNICAST);
        assertTrue(VpnLanAccess.onLinkPrefixes(wifi).isEmpty());
        LinkProperties unreachable = link("192.168.1.20", 24);
        addRoute(unreachable, "192.168.1.0", 24, null, RouteInfo.RTN_UNREACHABLE);
        assertTrue(VpnLanAccess.onLinkPrefixes(unreachable).isEmpty());
        LinkProperties tooBroad = link("192.168.1.20", 15);
        addRoute(tooBroad, "192.168.0.0", 15, null, RouteInfo.RTN_UNICAST);
        assertTrue(VpnLanAccess.onLinkPrefixes(tooBroad).isEmpty());
    }

    @Test public void onlyPhysicalWifiAndEthernetQualify() {
        assertTrue(VpnLanAccess.setEnabled(context, true));
        setTransport(NetworkCapabilities.TRANSPORT_ETHERNET);
        assertTrue(VpnLanAccess.isLocalDestination(context, LOCAL));
        setTransport(NetworkCapabilities.TRANSPORT_CELLULAR);
        assertFalse(VpnLanAccess.isLocalDestination(context, LOCAL));
        setTransport(NetworkCapabilities.TRANSPORT_WIFI, NetworkCapabilities.TRANSPORT_VPN);
        assertFalse(VpnLanAccess.isLocalDestination(context, LOCAL));
        connectivity.setActiveNetworkInfo(null);
        assertFalse(VpnLanAccess.isLocalDestination(context, LOCAL));
    }

    private void setTransport(int... transports) {
        NetworkCapabilities caps = ShadowNetworkCapabilities.newInstance();
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN);
        for (int transport : transports) shadowOf(caps).addTransportType(transport);
        connectivity.setNetworkCapabilities(active, caps);
    }

    @Test public void sessionIdentityUsesTheInstalledVpnRoutesIncludingDnsHolesAndFullCaptureFallback() throws Exception {
        InetAddress server = InetAddress.getByName("192.168.1.42");
        InetAddress dns = InetAddress.getByName("192.168.1.53");
        LinkProperties vpn = link("10.5.0.2", 24);
        addRoute(vpn, "192.168.1.53", 32, null, RouteInfo.RTN_UNICAST);
        assertEquals(com.nuvio.vpn.core.StreamRoutePolicy.Route.DIRECT, VpnHomeBypass.installedRoute(vpn, server));
        assertEquals(com.nuvio.vpn.core.StreamRoutePolicy.Route.TUNNEL, VpnHomeBypass.installedRoute(vpn, dns));
        addRoute(vpn, "0.0.0.0", 0, null, RouteInfo.RTN_UNICAST);
        assertEquals(com.nuvio.vpn.core.StreamRoutePolicy.Route.TUNNEL, VpnHomeBypass.installedRoute(vpn, server));
        assertEquals(com.nuvio.vpn.core.StreamRoutePolicy.Route.BLOCK, VpnHomeBypass.installedRoute(null, server));
    }

    private LinkProperties link(String address, int prefix) throws Exception {
        LinkProperties link = new LinkProperties();
        link.setInterfaceName("wlan0");
        LinkAddress local = LinkAddress.class.getConstructor(InetAddress.class, int.class)
                .newInstance(InetAddress.getByName(address), prefix);
        link.setLinkAddresses(Collections.singletonList(local));
        return link;
    }

    private void addRoute(LinkProperties link, String net, int prefix, String gateway, int type) throws Exception {
        IpPrefix destination = new IpPrefix(InetAddress.getByName(net), prefix);
        RouteInfo route = RouteInfo.class.getConstructor(IpPrefix.class, InetAddress.class, String.class, int.class)
                .newInstance(destination, gateway == null ? null : InetAddress.getByName(gateway), "wlan0", type);
        link.addRoute(route);
    }
}
