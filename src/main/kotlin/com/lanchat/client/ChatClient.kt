package com.lanchat.client

import com.lanchat.models.Message
import com.lanchat.models.User
import com.lanchat.networking.TcpManager
import com.lanchat.networking.UdpDiscovery
import com.lanchat.utils.Constants
import com.lanchat.utils.FileUtils
import com.lanchat.utils.Logger
import java.io.File
import java.net.Socket
import java.util.UUID
import kotlin.concurrent.thread

/**
 * Client-side connection manager for LanChat.
 *
 * Handles:
 *  - TCP connection + reconnection with exponential backoff
 *  - The server-discovery workflow via [UdpDiscovery]
 *  - Inbound message parsing and event dispatch
 *  - Outbound message helpers (chat, private, file offer, typing, etc.)
 *
 * All network I/O is off the UI thread. The [EventListener] callbacks
 * are invoked on the network thread; the UI must marshal to its own thread.
 */
class ChatClient(
    private val username: String,
    private val serverIp: String,
    private val serverPort: Int = Constants.TCP_PORT
) {

    private val TAG = "ChatClient[$username]"

    // Pluggable event listener — implemented by the UI
    interface EventListener {
        fun onConnected()
        fun onDisconnected(reason: String)
        fun onMessageReceived(message: Message)
        fun onUserListUpdated(users: List<String>)
        fun onRoomListUpdated(rooms: List<String>)
        fun onTyping(username: String, room: String, isTyping: Boolean)
        fun onFileOffer(offer: Message.FileOffer)
        fun onError(message: String)
    }

    var listener: EventListener? = null

    @Volatile private var tcp: TcpManager? = null
    @Volatile private var running = false
    @Volatile private var reconnectAttempts = 0

    val isConnected: Boolean get() = tcp?.isConnected() == true

    // ─────────────────────────────────────────────────────────────
    // Lifecycle
    // ─────────────────────────────────────────────────────────────

    fun connect() {
        running = true
        thread(isDaemon = true, name = "Client-IO") {
            connectWithRetry()
        }
    }

    private fun connectWithRetry() {
        while (running && reconnectAttempts <= Constants.MAX_RECONNECT_ATTEMPTS) {
            try {
                Logger.info(TAG, "Connecting to $serverIp:$serverPort (attempt ${reconnectAttempts + 1})")
                val socket = Socket(serverIp, serverPort)
                socket.soTimeout = Constants.SOCKET_READ_TIMEOUT_MS
                tcp = TcpManager(socket, encryptionEnabled = true)
                reconnectAttempts = 0

                handshake()
                listener?.onConnected()
                Logger.info(TAG, "Connected and joined as $username")

                receiveLoop()

            } catch (e: Exception) {
                Logger.error(TAG, "Connection error: ${e.message}")
                listener?.onError("Connection failed: ${e.message}")
            }

            if (!running) break
            reconnectAttempts++
            if (reconnectAttempts <= Constants.MAX_RECONNECT_ATTEMPTS) {
                val delay = Constants.RECONNECT_DELAY_MS * reconnectAttempts
                Logger.info(TAG, "Reconnecting in ${delay}ms… (attempt $reconnectAttempts)")
                listener?.onDisconnected("Reconnecting in ${delay / 1000}s…")
                Thread.sleep(delay)
            } else {
                Logger.warn(TAG, "Max reconnect attempts reached — giving up")
                listener?.onDisconnected("Connection lost. Max retries exceeded.")
            }
        }
    }

    private fun handshake() {
        tcp!!.send(Message.joinCommand(username))
        Logger.debug(TAG, "Sent JOIN:$username")
    }

    private fun receiveLoop() {
        while (running && tcp?.isConnected() == true) {
            val line = tcp?.readLine() ?: break
            if (line.isBlank()) continue
            Logger.debug(TAG, "→ $line")
            dispatch(line)
        }
        if (running) {
            Logger.warn(TAG, "Read loop ended unexpectedly")
        }
    }

    fun disconnect() {
        running = false
        sendRaw(Message.leaveCommand(username))
        tcp?.close()
        Logger.info(TAG, "Disconnected cleanly")
    }

    // ─────────────────────────────────────────────────────────────
    // Inbound message dispatch
    // ─────────────────────────────────────────────────────────────

    private fun dispatch(line: String) {
        when {
            line == Constants.CMD_PING -> {
                sendRaw(Constants.CMD_PONG)
                return
            }
            line == Constants.CMD_PONG -> return

            line.startsWith("${Constants.CMD_USERLIST}:") -> {
                val raw = line.removePrefix("${Constants.CMD_USERLIST}:")
                val users = if (raw.isBlank()) emptyList()
                            else raw.split(Constants.LIST_SEP).filter { it.isNotBlank() }
                listener?.onUserListUpdated(users)
                return
            }

            line.startsWith("${Constants.CMD_ROOM_LIST}:") -> {
                val raw = line.removePrefix("${Constants.CMD_ROOM_LIST}:")
                val rooms = raw.split(Constants.LIST_SEP).filter { it.isNotBlank() }
                listener?.onRoomListUpdated(rooms)
                return
            }

            line.startsWith("${Constants.CMD_TYPING}:") -> {
                val parts = line.removePrefix("${Constants.CMD_TYPING}:").split(":", limit = 2)
                val user  = parts[0]
                val room  = parts.getOrElse(1) { Constants.ROOM_GENERAL }
                if (user != username) listener?.onTyping(user, room, true)
                return
            }

            line.startsWith("${Constants.CMD_STOP_TYPING}:") -> {
                val user = line.removePrefix("${Constants.CMD_STOP_TYPING}:")
                if (user != username) listener?.onTyping(user, "", false)
                return
            }

            line.startsWith("${Constants.CMD_FILE_OFFER}:") -> {
                val msg = Message.parse(line)
                if (msg is Message.FileOffer) {
                    listener?.onFileOffer(msg)
                }
                return
            }
        }

        // Generic message parsing
        val msg = Message.parse(line)
        if (msg != null) {
            listener?.onMessageReceived(msg)
        }
    }

    // ─────────────────────────────────────────────────────────────
    // Outbound helpers
    // ─────────────────────────────────────────────────────────────

    fun sendChat(room: String, content: String) {
        sendRaw(Message.chatCommand(username, room, content))
    }

    fun sendPrivate(to: String, content: String) {
        sendRaw(Message.privateCommand(username, to, content))
    }

    fun sendTyping(room: String) = sendRaw(Message.typingCommand(username, room))
    fun sendStopTyping()         = sendRaw(Message.stopTypingCommand(username))

    fun offerFile(file: File, to: String = "ALL"): Message.FileOffer {
        val offer = Message.FileOffer(
            sender    = username,
            recipient = to,
            fileName  = file.name,
            fileSize  = file.length(),
            id        = UUID.randomUUID().toString().take(8)
        )
        sendRaw(Message.fileOfferCommand(offer))
        return offer
    }

    fun acceptFileOffer(offerId: String, port: Int = Constants.FILE_TRANSFER_PORT) {
        sendRaw("${Constants.CMD_FILE_ACCEPT}:$offerId:$port")
    }

    fun rejectFileOffer(offerId: String) {
        sendRaw("${Constants.CMD_FILE_REJECT}:$offerId")
    }

    private fun sendRaw(line: String) {
        val ok = tcp?.send(line) ?: false
        if (!ok) Logger.warn(TAG, "Failed to send: $line")
    }

    // ─────────────────────────────────────────────────────────────
    // Discovery
    // ─────────────────────────────────────────────────────────────

    companion object {
        private val discovery = UdpDiscovery()

        fun discoverServers(
            onFound: (UdpDiscovery.ServerInfo) -> Unit,
            onDone:  (List<UdpDiscovery.ServerInfo>) -> Unit
        ) = discovery.discoverAsync(onFound = onFound, onDone = onDone)
    }
}
