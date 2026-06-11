package com.lanchat.networking

import com.lanchat.utils.Constants
import com.lanchat.utils.Logger
import java.net.*
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * UDP-based LAN server discovery.
 *
 * SERVER MODE: Listens for LANCHAT_DISCOVERY_PING broadcasts, responds with
 *              LANCHAT_DISCOVERY_PONG:<tcp_port>.
 *
 * CLIENT MODE: Broadcasts LANCHAT_DISCOVERY_PING, collects responses with
 *              server IPs + ports for the user to pick from.
 */
class UdpDiscovery(private val tcpPort: Int = Constants.TCP_PORT) {

    private val TAG = "UdpDiscovery"

    // ─── Server side ─────────────────────────────────────────────

    @Volatile private var serverRunning = false
    private var serverSocket: DatagramSocket? = null

    /**
     * Start the discovery listener (server side).
     * Runs in a daemon thread.
     */
    fun startServer() {
        serverRunning = true
        thread(isDaemon = true, name = "UDP-Discovery-Server") {
            try {
                serverSocket = DatagramSocket(null).apply {
                    reuseAddress = true
                    bind(InetSocketAddress(Constants.UDP_PORT))
                    soTimeout = 2000
                }
                Logger.info(TAG, "Discovery server listening on UDP:${Constants.UDP_PORT}")

                val buffer = ByteArray(512)
                val packet = DatagramPacket(buffer, buffer.size)

                while (serverRunning) {
                    try {
                        serverSocket!!.receive(packet)
                        val msg = String(packet.data, 0, packet.length).trim()
                        if (msg == Constants.DISCOVERY_PING) {
                            val response = "${Constants.DISCOVERY_PONG}:$tcpPort"
                            val respBytes = response.toByteArray()
                            serverSocket!!.send(
                                DatagramPacket(respBytes, respBytes.size, packet.address, packet.port)
                            )
                            Logger.debug(TAG, "Responded to discovery from ${packet.address.hostAddress}")
                        }
                    } catch (_: SocketTimeoutException) { /* normal — keep looping */ }
                }
            } catch (e: Exception) {
                if (serverRunning) Logger.error(TAG, "Discovery server error", e)
            } finally {
                serverSocket?.close()
            }
        }
    }

    fun stopServer() {
        serverRunning = false
        serverSocket?.close()
        Logger.info(TAG, "Discovery server stopped")
    }

    // ─── Client side ─────────────────────────────────────────────

    data class ServerInfo(val ip: String, val port: Int) {
        override fun toString() = "$ip:$port"
    }

    /**
     * Scans the LAN via UDP broadcast and returns discovered servers.
     * Blocking call — runs for [timeoutMs] ms.
     */
    fun discoverServers(timeoutMs: Long = Constants.UDP_DISCOVERY_TIMEOUT_MS): List<ServerInfo> {
        val discovered = CopyOnWriteArrayList<ServerInfo>()
        Logger.info(TAG, "Starting server discovery (${timeoutMs}ms)...")

        try {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                socket.soTimeout = 1500

                val pingBytes = Constants.DISCOVERY_PING.toByteArray()
                val broadcast = InetAddress.getByName("255.255.255.255")
                socket.send(DatagramPacket(pingBytes, pingBytes.size, broadcast, Constants.UDP_PORT))
                Logger.debug(TAG, "Broadcast sent to 255.255.255.255:${Constants.UDP_PORT}")

                val deadline = java.lang.System.currentTimeMillis() + timeoutMs
                val respBuffer = ByteArray(512)
                val respPacket = DatagramPacket(respBuffer, respBuffer.size)

                while (java.lang.System.currentTimeMillis() < deadline) {
                    try {
                        socket.receive(respPacket)
                        val msg = String(respPacket.data, 0, respPacket.length).trim()
                        if (msg.startsWith("${Constants.DISCOVERY_PONG}:")) {
                            val port = msg.removePrefix("${Constants.DISCOVERY_PONG}:").toIntOrNull()
                                ?: Constants.TCP_PORT
                            val server = ServerInfo(respPacket.address.hostAddress ?: "unknown", port)
                            if (!discovered.contains(server)) {
                                discovered.add(server)
                                Logger.info(TAG, "Found server: $server")
                            }
                        }
                    } catch (_: SocketTimeoutException) { /* keep scanning */ }
                }
            }
        } catch (e: Exception) {
            Logger.error(TAG, "Discovery scan failed", e)
        }

        Logger.info(TAG, "Discovery complete: found ${discovered.size} server(s)")
        return discovered.toList()
    }

    /**
     * Async discovery — calls [onFound] for each server as it's discovered.
     */
    fun discoverAsync(
        timeoutMs: Long = Constants.UDP_DISCOVERY_TIMEOUT_MS,
        onFound: (ServerInfo) -> Unit,
        onDone: (List<ServerInfo>) -> Unit = {}
    ) {
        thread(isDaemon = true, name = "UDP-Discovery-Client") {
            val results = discoverServers(timeoutMs)
            results.forEach(onFound)
            onDone(results)
        }
    }
}
