package com.lanchat.utils

import java.net.*

/**
 * Network utility helpers for LanChat.
 * Covers local IP detection, reachability checks, and subnet info.
 */
object NetworkUtils {

    private val TAG = "NetworkUtils"

    /**
     * Returns the best local IPv4 address for LAN communication.
     * Prefers addresses in private ranges (192.168.x.x, 10.x.x.x, 172.16-31.x.x).
     * Falls back to loopback (127.0.0.1) if no suitable interface is found.
     */
    fun getLocalIp(): String {
        return try {
            val candidates = mutableListOf<InetAddress>()

            NetworkInterface.getNetworkInterfaces()?.toList()
                ?.filter { !it.isLoopback && it.isUp && !it.isVirtual }
                ?.forEach { iface ->
                    iface.inetAddresses.toList()
                        .filterIsInstance<Inet4Address>()
                        .filter { isPrivateRange(it) }
                        .forEach { candidates.add(it) }
                }

            candidates.firstOrNull()?.hostAddress ?: run {
                // Fallback: connect to a known external address (doesn't actually send data)
                DatagramSocket().use { socket ->
                    socket.connect(InetAddress.getByName("8.8.8.8"), 53)
                    socket.localAddress.hostAddress
                } ?: "127.0.0.1"
            }
        } catch (e: Exception) {
            Logger.warn(TAG, "Could not determine local IP: ${e.message}")
            "127.0.0.1"
        }
    }

    /**
     * Returns all available local IPv4 addresses (non-loopback).
     */
    fun getAllLocalAddresses(): List<String> {
        return try {
            NetworkInterface.getNetworkInterfaces()?.toList()
                ?.filter { !it.isLoopback && it.isUp }
                ?.flatMap { iface ->
                    iface.inetAddresses.toList()
                        .filterIsInstance<Inet4Address>()
                        .map { it.hostAddress }
                } ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * Returns the subnet broadcast address for the given local IP.
     * e.g. 192.168.1.5 → 192.168.1.255 (for /24 subnet)
     */
    fun getBroadcastAddress(localIp: String): String {
        return try {
            val inetAddr = InetAddress.getByName(localIp)
            NetworkInterface.getByInetAddress(inetAddr)
                ?.interfaceAddresses
                ?.firstOrNull { it.address is Inet4Address }
                ?.broadcast
                ?.hostAddress
                ?: "255.255.255.255"
        } catch (e: Exception) {
            "255.255.255.255"
        }
    }

    /**
     * Checks if a given host:port is reachable within [timeoutMs].
     */
    fun isReachable(host: String, port: Int, timeoutMs: Int = 2000): Boolean {
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), timeoutMs)
                true
            }
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Checks if a TCP port is available (not already bound) on the local machine.
     */
    fun isPortAvailable(port: Int): Boolean {
        return try {
            ServerSocket(port).use { true }
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Returns the hostname of the local machine.
     */
    fun getHostname(): String {
        return try {
            InetAddress.getLocalHost().hostName
        } catch (e: Exception) {
            "unknown-host"
        }
    }

    // ─── Private range detection ──────────────────────────────────

    private fun isPrivateRange(addr: Inet4Address): Boolean {
        val bytes = addr.address
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF

        return when {
            b0 == 10                           -> true  // 10.0.0.0/8
            b0 == 172 && b1 in 16..31          -> true  // 172.16.0.0/12
            b0 == 192 && b1 == 168             -> true  // 192.168.0.0/16
            else                               -> false
        }
    }

    /**
     * Formats an IP+port as a clean string.
     */
    fun format(ip: String, port: Int) = "$ip:$port"

    /**
     * Returns a human-readable summary of current network state.
     */
    fun networkSummary(): String = buildString {
        append("Local IP:   ${getLocalIp()}" + "\n")
        append("Hostname:   ${getHostname()}" + "\n")
        append("All IPs:    ${getAllLocalAddresses().joinToString()}" + "\n")
        append("Broadcast:  ${getBroadcastAddress(getLocalIp())}" + "\n")
    }
}
