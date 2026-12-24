package com.bersihku.app.backup

import java.net.Inet4Address
import java.net.NetworkInterface

/** Alamat HP yang bisa dihubungi laptop (WiFi, kabel USB, atau hotspot). Data seluler & VPN tidak dipakai. */
object LanAddress {
    data class Addr(val ip: String, val label: String)

    fun list(): List<Addr> {
        val out = ArrayList<Pair<Int, Addr>>()
        try {
            for (n in NetworkInterface.getNetworkInterfaces()) {
                if (!n.isUp || n.isLoopback) continue
                val name = n.name.lowercase()
                val (rank, label) = when {
                    name == "wlan0" -> 0 to "WiFi"
                    name.startsWith("rndis") || name.startsWith("usb") || name.startsWith("ncm") -> 1 to "Kabel USB"
                    name.startsWith("wlan") || name.startsWith("swlan") || name.startsWith("ap") -> 2 to "Hotspot HP"
                    name.startsWith("eth") -> 3 to "Kabel LAN"
                    else -> continue
                }
                for (a in n.inetAddresses) {
                    if (a is Inet4Address && a.isSiteLocalAddress) out.add(rank to Addr(a.hostAddress ?: continue, label))
                }
            }
        } catch (_: Exception) {
        }
        return out.sortedBy { it.first }.map { it.second }
    }
}
