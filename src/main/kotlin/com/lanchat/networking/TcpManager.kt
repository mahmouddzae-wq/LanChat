package com.lanchat.networking

import com.lanchat.utils.Constants
import com.lanchat.utils.EncryptionUtils
import com.lanchat.utils.Logger
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.Socket

/**
 * Wraps a raw TCP [Socket] with:
 *  - Buffered line-based I/O
 *  - Optional transparent AES encryption (per-line)
 *  - Safe send / close helpers
 *  - Connection-state tracking
 */
class TcpManager(private val socket: Socket, private val encryptionEnabled: Boolean = true) {

    private val TAG = "TcpManager[${socket.remoteSocketAddress}]"

    private val reader: BufferedReader = BufferedReader(
        InputStreamReader(socket.getInputStream(), Charsets.UTF_8),
        Constants.BUFFER_SIZE
    )
    private val writer: PrintWriter = PrintWriter(
        socket.getOutputStream().bufferedWriter(Charsets.UTF_8),
        true  // auto-flush
    )

    @Volatile var connected: Boolean = true
        private set

    val remoteAddress: String get() = socket.inetAddress?.hostAddress ?: "unknown"
    val remotePort: Int       get() = socket.port

    init {
        try {
            socket.soTimeout = Constants.SOCKET_READ_TIMEOUT_MS
            socket.tcpNoDelay = true      // minimize latency for chat
            socket.keepAlive = true
        } catch (e: Exception) {
            Logger.warn(TAG, "Socket config warning: ${e.message}")
        }
    }

    // ─── Send ─────────────────────────────────────────────────────

    /**
     * Sends a raw protocol line to the remote peer.
     * If encryption is enabled, wraps the line with AES before sending.
     */
    fun send(line: String): Boolean {
        if (!connected) return false
        return try {
            val wire = if (encryptionEnabled) EncryptionUtils.wrapEncrypted(line) else line
            writer.println(wire)
            !writer.checkError()
        } catch (e: Exception) {
            Logger.error(TAG, "Send failed: ${e.message}")
            markDisconnected()
            false
        }
    }

    // ─── Receive ──────────────────────────────────────────────────

    /**
     * Blocking read of next line from remote peer.
     * Returns null if the connection is closed or an error occurs.
     * Decrypts the line if encryption is enabled.
     */
    fun readLine(): String? {
        if (!connected) return null
        return try {
            val wire = reader.readLine() ?: run {
                markDisconnected()
                return null
            }
            // Handle PING/PONG without decryption (sent in plain for health checks)
            if (wire == Constants.CMD_PING || wire == Constants.CMD_PONG) return wire

            if (encryptionEnabled && EncryptionUtils.isEncrypted(wire)) {
                EncryptionUtils.unwrapEncrypted(wire) ?: wire
            } else {
                wire
            }
        } catch (e: java.net.SocketTimeoutException) {
            // Timeout on read — connection still alive, just idle
            null
        } catch (e: Exception) {
            if (connected) Logger.error(TAG, "Read failed: ${e.message}")
            markDisconnected()
            null
        }
    }

    // ─── Lifecycle ────────────────────────────────────────────────

    fun close() {
        if (!connected) return
        markDisconnected()
        try {
            writer.close()
            reader.close()
            socket.close()
            Logger.debug(TAG, "Connection closed")
        } catch (e: Exception) {
            Logger.warn(TAG, "Close warning: ${e.message}")
        }
    }

    private fun markDisconnected() {
        connected = false
    }

    fun isConnected() = connected && !socket.isClosed && socket.isConnected
}
