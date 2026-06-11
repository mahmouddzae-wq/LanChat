package com.lanchat.server

import com.lanchat.networking.UdpDiscovery
import com.lanchat.utils.Constants
import com.lanchat.utils.FileUtils
import com.lanchat.utils.Logger
import java.net.ServerSocket
import java.net.SocketException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/**
 * LanChat TCP Server.
 *
 * Responsibilities:
 *  - Accept incoming TCP client connections
 *  - Maintain a thread-safe registry of connected clients
 *  - Broadcast messages to all / subsets of clients
 *  - Route private messages
 *  - Persist chat history per room
 *  - Coordinate with [UdpDiscovery] for auto-discovery
 *
 * Architecture: one thread per client (ClientHandler), shared threadpool for I/O.
 */
class ChatServer(private val port: Int = Constants.TCP_PORT) {

    private val TAG = "ChatServer"

    private val clients     = ConcurrentHashMap<String, ClientHandler>() // id → handler
    private val history     = ConcurrentHashMap<String, CopyOnWriteArrayList<String>>() // room → lines
    private val rooms       = CopyOnWriteArrayList(Constants.DEFAULT_ROOMS)
    private val executor    = Executors.newCachedThreadPool { r -> Thread(r).also { it.isDaemon = true } }
    private val udpDiscovery = UdpDiscovery(port)

    @Volatile private var running = false
    private var serverSocket: ServerSocket? = null

    // ─────────────────────────────────────────────────────────────
    // Lifecycle
    // ─────────────────────────────────────────────────────────────

    fun start() {
        FileUtils.ensureDirectories()
        loadPersistedHistory()

        running = true
        udpDiscovery.startServer()

        thread(isDaemon = true, name = "TCP-Accept") {
            try {
                serverSocket = ServerSocket(port).apply { reuseAddress = true }
                Logger.info(TAG, "╔══════════════════════════════════════╗")
                Logger.info(TAG, "║  LanChat Server v${Constants.VERSION} started      ║")
                Logger.info(TAG, "║  Listening on TCP port $port          ║")
                Logger.info(TAG, "╚══════════════════════════════════════╝")

                while (running) {
                    val clientSocket = serverSocket!!.accept()
                    if (clients.size >= Constants.MAX_CLIENTS) {
                        Logger.warn(TAG, "Max clients reached — rejecting ${clientSocket.inetAddress}")
                        clientSocket.close()
                        continue
                    }
                    val handler = ClientHandler(clientSocket, this)
                    clients[handler.id] = handler
                    executor.submit(handler)
                    Logger.info(TAG, "Accepted client #${handler.id} — total: ${clients.size}")
                }
            } catch (e: SocketException) {
                if (running) Logger.error(TAG, "ServerSocket error", e)
            } finally {
                Logger.info(TAG, "Accept loop ended")
            }
        }

        startPingLoop()
    }

    fun stop() {
        running = false
        udpDiscovery.stopServer()
        broadcast("${Constants.CMD_SERVER_MSG}:Server is shutting down…")
        clients.values.forEach { it.send(Constants.CMD_LEAVE + ":server") }
        serverSocket?.close()
        executor.shutdownNow()
        Logger.info(TAG, "Server stopped")
    }

    // ─────────────────────────────────────────────────────────────
    // Client registry
    // ─────────────────────────────────────────────────────────────

    fun removeClient(handler: ClientHandler) {
        clients.remove(handler.id)
        Logger.debug(TAG, "Removed client ${handler.username} — remaining: ${clients.size}")
    }

    fun isUsernameTaken(username: String): Boolean =
        clients.values.any { it.username.equals(username, ignoreCase = true) }

    fun onlineUsernames(): List<String> = clients.values.map { it.username }

    // ─────────────────────────────────────────────────────────────
    // Message routing
    // ─────────────────────────────────────────────────────────────

    /** Broadcasts [line] to all connected clients, optionally excluding one. */
    fun broadcast(line: String, excludeId: String? = null) {
        Logger.debug(TAG, "→ BROADCAST: $line")
        clients.values.forEach { client ->
            if (client.id != excludeId && client.isConnected) {
                client.send(line)
            }
        }
    }

    /** Broadcasts to every client including the originator. */
    fun broadcastToAll(line: String) = broadcast(line, excludeId = null)

    /** Sends a message only to [toUsername], and echoes back to [from]. */
    fun sendPrivate(from: ClientHandler, toUsername: String, rawLine: String) {
        val target = clients.values.find { it.username == toUsername }
        if (target != null) {
            target.send(rawLine)
            from.send(rawLine) // echo so sender sees their own DM
        } else {
            from.send("${Constants.CMD_SERVER_MSG}:User '$toUsername' is not online")
        }
    }

    fun sendToUser(username: String, line: String): Boolean {
        val client = clients.values.find { it.username == username } ?: return false
        return client.send(line)
    }

    /** Sends the current USERLIST to a specific client. */
    fun sendUserList(client: ClientHandler) {
        val userList = onlineUsernames().joinToString(Constants.LIST_SEP)
        client.send("${Constants.CMD_USERLIST}:$userList")
    }

    /** Broadcasts an updated USERLIST to all clients. */
    fun broadcastUserList() {
        val userList = onlineUsernames().joinToString(Constants.LIST_SEP)
        broadcast("${Constants.CMD_USERLIST}:$userList")
    }

    /** Sends available room list to a specific client. */
    fun sendRoomList(client: ClientHandler) {
        val roomList = rooms.joinToString(Constants.LIST_SEP)
        client.send("${Constants.CMD_ROOM_LIST}:$roomList")
    }

    // ─────────────────────────────────────────────────────────────
    // Chat history
    // ─────────────────────────────────────────────────────────────

    fun appendHistory(line: String) {
        val parts = line.split(":", limit = 4)
        val room = parts.getOrElse(2) { Constants.ROOM_GENERAL }
        history.getOrPut(room) { CopyOnWriteArrayList() }.apply {
            add(line)
            if (size > Constants.MAX_HISTORY_MSGS) removeAt(0)
        }
        FileUtils.appendHistory(room, line)
    }

    private fun loadPersistedHistory() {
        Constants.DEFAULT_ROOMS.forEach { room ->
            val lines = FileUtils.readHistory(room)
            history[room] = CopyOnWriteArrayList(lines)
            if (lines.isNotEmpty()) Logger.info(TAG, "Loaded ${lines.size} history lines for #$room")
        }
    }

    // ─────────────────────────────────────────────────────────────
    // Health — periodic PING to detect dead connections
    // ─────────────────────────────────────────────────────────────

    private fun startPingLoop() {
        thread(isDaemon = true, name = "Server-Ping") {
            while (running) {
                Thread.sleep(Constants.PING_INTERVAL_MS)
                val dead = mutableListOf<ClientHandler>()
                clients.values.forEach { client ->
                    if (!client.send(Constants.CMD_PING)) dead.add(client)
                }
                dead.forEach { handler ->
                    Logger.warn(TAG, "Dead client detected: ${handler.username}")
                    removeClient(handler)
                    broadcast("${Constants.CMD_LEAVE}:${handler.username}")
                    broadcastUserList()
                }
            }
        }
    }

    // ─────────────────────────────────────────────────────────────
    // Info
    // ─────────────────────────────────────────────────────────────

    fun getClientCount(): Int = clients.size
    fun isRunning(): Boolean  = running
    fun getPort(): Int        = port
}
