package com.nuvio.tv.livetv.data

import android.net.VpnService
import com.nuvio.tv.core.network.NoDelaySocketFactory
import com.nuvio.vpn.android.VpnOutsideLookup
import com.nuvio.vpn.android.VpnStartupGate
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.net.InetAddress
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.Socket
import java.net.SocketAddress
import java.net.URI
import javax.net.SocketFactory

/**
 * Connections that skip the app's own VPN (Full app mode), for things that aren't private and that
 * VPN addresses get turned away from: Sports scores (ESPN refuses many VPN addresses with HTTP 403)
 * and our own sports files.
 *
 * Android lets the app that owns the VPN mark single connections as outside it, whichever kind of
 * VPN it is (OpenVPN or WireGuard): nothing about the tunnel changes, and everything else (streams,
 * playlists, add-ons) stays inside. With no VPN of ours running the mark is simply refused and the
 * connection goes out as it always did.
 */
internal object OutsideVpn {

    /** Only its protect() is used, which needs nothing from a running service. */
    private val marker: VpnService? by lazy { runCatching { VpnService() }.getOrNull() }

    /**
     * Sends [builder]'s client around the app's VPN: its sockets, its address lookups and past the
     * Full app startup gate. Call it after any lookup of the client's own has been set.
     */
    fun skipVpn(builder: OkHttpClient.Builder): OkHttpClient.Builder = builder
        .socketFactory(socketFactory)
        .proxySelector(selector)
        .dns(lookup(builder.build().dns, ::underTheVpn))

    /** Under the VPN first ([VpnOutsideLookup]), else the [normal] way the client already had. */
    fun lookup(normal: Dns, outside: (String) -> List<InetAddress>? = VpnOutsideLookup::lookup): Dns =
        object : Dns {
            override fun lookup(hostname: String): List<InetAddress> =
                outside(hostname)?.takeIf { it.isNotEmpty() } ?: normal.lookup(hostname)
        }

    /** "Never" in the settings keeps these inside too, without a restart. */
    private val selector = object : ProxySelector() {
        private fun current(): ProxySelector =
            if (AroundVpn.whenItFails()) VpnStartupGate.deviceSelector() else getDefault()

        override fun select(uri: URI?): List<Proxy> = current().select(uri)

        override fun connectFailed(uri: URI?, address: SocketAddress?, failure: IOException?) =
            current().connectFailed(uri, address, failure)
    }

    private fun underTheVpn(hostname: String): List<InetAddress>? =
        if (AroundVpn.whenItFails()) VpnOutsideLookup.lookup(hostname) else null

    private val socketFactory: SocketFactory = object : SocketFactory() {
        override fun createSocket(): Socket = outside(NoDelaySocketFactory.createSocket())

        override fun createSocket(host: String?, port: Int): Socket =
            outside(NoDelaySocketFactory.createSocket()).apply { connect(InetSocketAddress(host, port)) }

        override fun createSocket(host: String?, port: Int, localHost: InetAddress?, localPort: Int): Socket =
            outside(NoDelaySocketFactory.createSocket(), InetSocketAddress(localHost, localPort))
                .apply { connect(InetSocketAddress(host, port)) }

        override fun createSocket(host: InetAddress?, port: Int): Socket =
            outside(NoDelaySocketFactory.createSocket()).apply { connect(InetSocketAddress(host, port)) }

        override fun createSocket(address: InetAddress?, port: Int, localAddress: InetAddress?, localPort: Int): Socket =
            outside(NoDelaySocketFactory.createSocket(), InetSocketAddress(localAddress, localPort))
                .apply { connect(InetSocketAddress(address, port)) }
    }

    /**
     * Marks [socket] as outside the VPN before it connects. The socket needs to exist on the system
     * side first, so it is bound to any local address (what connecting would do anyway).
     */
    private fun outside(socket: Socket, local: InetSocketAddress? = null): Socket {
        runCatching {
            socket.bind(local)
            if (AroundVpn.whenItFails()) marker?.protect(socket)
        }
        return socket
    }
}
