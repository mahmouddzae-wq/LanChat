package com.lanchat.server

import com.lanchat.models.Message
import com.lanchat.models.User
import com.lanchat.networking.TcpManager
import com.lanchat.utils.Constants
import com.lanchat.utils.Logger
import java.net.Socket
import java.util.UUID
import kotlin.concurrent.thread

/**
 * Handles a single connected client on the server side.
 * Each instance runs in its own thread and acts as the bridge
 * between the client's TCP stream and the [ChatServer] broadcast hub.
 */
class ClientHandler(
    socket: Socket,
    private val server: ChatServer
) : Runnable {

    private val TAG = "ClientHandler"
    val id: String = UUID.randomUUID().toString().take(8)

    private val tcp = TcpManager(socket, encryptionEnabled = true)
    private var user: User? = null

    val username: String get() = user?.username ?: "[unknown-$id]"
    val isConnected: Boolean get() = tcp.isConnected()

    // ─────────────────────────────────────────────────────────────
    // Main loop
    // ─────────────────────────────────────────────────────────────

    override fun run() {
        Logger.info(TAG, "Client connected from ${tcp.remoteAddress}")
        try {
            handshake()
            if (user == null) {
                Logger.warn(TAG, "Handshake failed — dropping ${tcp.remoteAddress}")
                tcp.close()
                return
            }
            messageLoop()
        } finally {
            handleDisconnect()
        }
    }

    // ─────────────────────────────────────────────────────────────
    // Handshake — wait for JOIN command
    // ─────────────────────────────────────────────────────────────

    private fun handshake() {
        val deadline = java.lang.System.currentTimeMillis() + 10_000L
        while (java.lang.System.currentTimeMillis() < deadline) {
            val line = tcp.readLine() ?: break
            Logger.debug(TAG, "Handshake recv: $line")
            if (line.startsWith("${Constants.CMD_JOIN}:")) {
                val proposedName = line.removePrefix("${Constants.CMD_JOIN}:").trim()
                val error = User.validate(proposedName)
                if (error != null) {
                    send("${Constants.CMD_SERVER_MSG}:Error: $error")
                    continue
                }
                if (server.isUsernameTaken(proposedName)) {
                    send("${Constants.CMD_SERVER_MSG}:Error: Username '$proposedName' is already taken")
                    continue
                }
                user = User(username = proposedName, address = tcp.remoteAddress)
                Logger.info(TAG, "User joined: $proposedName from ${tcp.remoteAddress}")
                return
            }
        }
    }

    // ─────────────────────────────────────────────────────────────
    // Main message dispatch loop
    // ─────────────────────────────────────────────────────────────

    private fun messageLoop() {
        // Announce arrival to everyone else first
        server.broadcast("${Constants.CMD_JOIN}:$username", excludeId = id)
        server.sendUserList(this)
        server.sendRoomList(this)
        server.broadcastUserList()
        sendSystemMsg("Welcome to LanChat ${Constants.VERSION}, $username! Type /help for commands.")

        while (tcp.isConnected()) {
            val line = tcp.readLine() ?: break
            if (line.isBlank()) continue
            Logger.debug(TAG, "← [$username] $line")
            dispatch(line)
        }
    }

    private fun dispatch(line: String) {
        when {
            line == Constants.CMD_PING -> {
                send(Constants.CMD_PONG)
            }

            line.startsWith("${Constants.CMD_MSG}:") -> {
                // MSG:<sender>:<room>:<content>
                server.broadcast(line)
                server.appendHistory(line)
            }

            line.startsWith("${Constants.CMD_PRIVATE}:") -> {
                // PRIVATE:<from>:<to>:<content>
                val parts = line.removePrefix("${Constants.CMD_PRIVATE}:").split(":", limit = 3)
                if (parts.size >= 3) {
                    val to = parts[1]
                    server.sendPrivate(from = this, toUsername = to, rawLine = line)
                }
            }

            line.startsWith("${Constants.CMD_TYPING}:") -> {
                server.broadcast(line, excludeId = id)
            }

            line.startsWith("${Constants.CMD_STOP_TYPING}:") -> {
                server.broadcast(line, excludeId = id)
            }

            line.startsWith("${Constants.CMD_FILE_OFFER}:") -> {
                // FILE_OFFER:<from>:<to>:<name>:<size>:<id>
                val parts = line.removePrefix("${Constants.CMD_FILE_OFFER}:").split(":", limit = 5)
                if (parts.size >= 5) {
                    val to = parts[1]
                    if (to == "ALL") server.broadcast(line, excludeId = id)
                    else server.sendToUser(to, line)
                }
            }

            line.startsWith("${Constants.CMD_FILE_ACCEPT}:") ||
            line.startsWith("${Constants.CMD_FILE_REJECT}:") ||
            line.startsWith("${Constants.CMD_FILE_DONE}:") -> {
                // Route file transfer signals back to the original sender
                val offerParts = line.split(":", limit = 3)
                if (offerParts.size >= 2) {
                    server.broadcastToAll(line) // simplest: broadcast; clients ignore if not for them
                }
            }

            line.startsWith("${Constants.CMD_ROOM_JOIN}:") -> {
                val parts = line.removePrefix("${Constants.CMD_ROOM_JOIN}:").split(":", limit = 2)
                if (parts.size >= 2) {
                    user?.currentRoom = parts[1]
                    server.broadcast(line)
                }
            }

            line.startsWith("${Constants.CMD_REACT}:") -> {
                server.broadcast(line)
            }

            line.startsWith("${Constants.CMD_LEAVE}:") -> {
                // Will be handled in finally via handleDisconnect
            }

            else -> Logger.warn(TAG, "Unknown command from $username: $line")
        }
    }

    // ─────────────────────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────────────────────

    fun send(line: String): Boolean {
        val ok = tcp.send(line)
        if (!ok) Logger.warn(TAG, "Send failed to $username")
        return ok
    }

    private fun sendSystemMsg(msg: String) = send("${Constants.CMD_SERVER_MSG}:$msg")

    private fun handleDisconnect() {
        tcp.close()
        val u = user ?: return
        Logger.info(TAG, "User disconnected: ${u.username}")
        server.removeClient(this)
        server.broadcast("${Constants.CMD_LEAVE}:${u.username}")
        server.broadcastUserList()
    }
}
