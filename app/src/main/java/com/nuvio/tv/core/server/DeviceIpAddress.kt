package com.nuvio.tv.core.server

import android.content.Context
import android.net.wifi.WifiManager
import java.net.Inet4Address
import java.net.NetworkInterface

object DeviceIpAddress {

    fun get(context: Context): String? {
        // Try WifiManager first
        val wifiManager = context.applicationContext
            .getSystemService(Context.WIFI_SERVICE) as WifiManager
        val wifiIp = wifiManager.connectionInfo.ipAddress
        if (wifiIp != 0) {
            return formatIp(wifiIp)
        }

        // Fallback: Ethernet or another connection. Never a VPN's own address, which a phone on the
        // home network can't open.
        return try {
            val found = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { it.isUp && !it.isLoopback && !isVpn(it) }
                .flatMap { nif -> nif.inetAddresses.toList().filterIsInstance<Inet4Address>().map { nif.name to it } }
            (found.firstOrNull { (name, _) -> name.startsWith("eth") || name.startsWith("wlan") }
                ?: found.firstOrNull { (_, address) -> address.isSiteLocalAddress }
                ?: found.firstOrNull())
                ?.second?.hostAddress
        } catch (e: Exception) {
            null
        }
    }

    private fun isVpn(nif: NetworkInterface): Boolean =
        nif.isPointToPoint || VPN_NAMES.any { nif.name.startsWith(it) }

    private val VPN_NAMES = listOf("tun", "tap", "wg", "ppp", "ipsec")

    private fun formatIp(ip: Int): String {
        return "${ip and 0xFF}.${ip shr 8 and 0xFF}.${ip shr 16 and 0xFF}.${ip shr 24 and 0xFF}"
    }
}
