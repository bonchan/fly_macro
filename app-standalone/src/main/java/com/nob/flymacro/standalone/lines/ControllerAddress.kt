package com.nob.flymacro.standalone.lines

import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketException

/** Wi-Fi, the controller's own hotspot, and a cable. Never mobile data, where strangers could reach it. */
private val LOCAL_NETWORKS = listOf("wlan", "swlan", "ap", "eth")

/** The address of this controller on its local network, or null without one. */
fun controllerAddress(): InetAddress? = try {
    NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        .filter { it.isUp && rankOf(it) >= 0 }
        .sortedBy(::rankOf)
        .flatMap { it.inetAddresses.toList() }
        .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
} catch (_: SocketException) {
    null
}

private fun rankOf(network: NetworkInterface) = LOCAL_NETWORKS.indexOfFirst { network.name.startsWith(it) }
