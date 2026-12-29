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

        // Fallback: iterate NetworkInterface for Ethernet / Wi-Fi, skipping VPN tunnels (tun/tap/wg/ppp)
        return try {
            val candidates = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { nif ->
                    nif.isUp && !nif.isLoopback &&
                        !nif.name.startsWith("tun") &&
                        !nif.name.startsWith("tap") &&
                        !nif.name.startsWith("wg") &&
                        !nif.name.startsWith("ppp")
                }
                .flatMap { nif ->
                    nif.inetAddresses.toList()
                        .filter { !it.isLoopbackAddress && it is Inet4Address && it.isSiteLocalAddress }
                        .map { nif.name to it.hostAddress }
                }
            (candidates.firstOrNull { it.first.startsWith("wlan") || it.first.startsWith("eth") }
                ?: candidates.firstOrNull())
                ?.second
        } catch (e: Exception) {
            null
        }
    }

    private fun formatIp(ip: Int): String {
        return "${ip and 0xFF}.${ip shr 8 and 0xFF}.${ip shr 16 and 0xFF}.${ip shr 24 and 0xFF}"
    }
}
