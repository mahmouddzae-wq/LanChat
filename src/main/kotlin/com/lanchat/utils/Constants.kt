package com.lanchat.utils

/**
 * Central configuration hub for all LanChat constants.
 * Separating constants into logical groups for maintainability.
 */
object Constants {

    // ─────────────────────────────────────────────────────────────
    // Network Configuration
    // ─────────────────────────────────────────────────────────────

    const val TCP_PORT = 9000
    const val UDP_PORT = 9001
    const val FILE_TRANSFER_PORT = 9002

    const val UDP_BROADCAST_INTERVAL_MS = 3000L
    const val UDP_DISCOVERY_TIMEOUT_MS = 5000L
    const val CONNECTION_TIMEOUT_MS = 10000
    const val SOCKET_READ_TIMEOUT_MS = 30000
    const val PING_INTERVAL_MS = 15000L
    const val RECONNECT_DELAY_MS = 3000L

    const val MAX_RECONNECT_ATTEMPTS = 5
    const val BUFFER_SIZE = 8192
    const val FILE_CHUNK_SIZE = 65536 // 64KB chunks
    const val MAX_FILE_SIZE_BYTES = 100L * 1024 * 1024 // 100MB

    // ─────────────────────────────────────────────────────────────
    // Chat Protocol Commands
    // ─────────────────────────────────────────────────────────────

    const val CMD_JOIN         = "JOIN"          // JOIN:<username>
    const val CMD_MSG          = "MSG"           // MSG:<sender>:<room>:<content>
    const val CMD_PRIVATE      = "PRIVATE"       // PRIVATE:<from>:<to>:<content>
    const val CMD_LEAVE        = "LEAVE"         // LEAVE:<username>
    const val CMD_USERLIST     = "USERLIST"      // USERLIST:<u1,u2,...>
    const val CMD_SERVER_MSG   = "SERVER_MSG"    // SERVER_MSG:<content>
    const val CMD_TYPING       = "TYPING"        // TYPING:<username>:<room>
    const val CMD_STOP_TYPING  = "STOP_TYPING"   // STOP_TYPING:<username>
    const val CMD_PING         = "PING"          // PING
    const val CMD_PONG         = "PONG"          // PONG
    const val CMD_FILE_OFFER   = "FILE_OFFER"    // FILE_OFFER:<from>:<to>:<name>:<size>:<id>
    const val CMD_FILE_ACCEPT  = "FILE_ACCEPT"   // FILE_ACCEPT:<id>:<port>
    const val CMD_FILE_REJECT  = "FILE_REJECT"   // FILE_REJECT:<id>
    const val CMD_FILE_DONE    = "FILE_DONE"     // FILE_DONE:<id>
    const val CMD_HISTORY      = "HISTORY"       // HISTORY:<json_array>
    const val CMD_ROOM_JOIN    = "ROOM_JOIN"     // ROOM_JOIN:<username>:<room>
    const val CMD_ROOM_LEAVE   = "ROOM_LEAVE"    // ROOM_LEAVE:<username>:<room>
    const val CMD_ROOM_LIST    = "ROOM_LIST"     // ROOM_LIST:<r1,r2,...>
    const val CMD_REACT        = "REACT"         // REACT:<msgId>:<emoji>:<username>
    const val CMD_ENCRYPT      = "ENCRYPT"       // ENCRYPT:<payload> — wraps any command

    // ─────────────────────────────────────────────────────────────
    // Protocol Separators
    // ─────────────────────────────────────────────────────────────

    const val SEP = ":"
    const val LIST_SEP = ","
    const val MSG_TERMINATOR = "\n"

    // ─────────────────────────────────────────────────────────────
    // UDP Discovery
    // ─────────────────────────────────────────────────────────────

    const val DISCOVERY_PING   = "LANCHAT_DISCOVERY_PING"
    const val DISCOVERY_PONG   = "LANCHAT_DISCOVERY_PONG"

    // ─────────────────────────────────────────────────────────────
    // File System
    // ─────────────────────────────────────────────────────────────

    const val DOWNLOADS_DIR    = "LanChat/downloads"
    const val HISTORY_DIR      = "LanChat/history"
    const val LOGS_DIR         = "LanChat/logs"
    const val MAX_HISTORY_MSGS = 500

    // ─────────────────────────────────────────────────────────────
    // Encryption
    // ─────────────────────────────────────────────────────────────

    const val AES_KEY_BASE     = "LanChatAES128Key" // 16 chars = 128-bit AES
    const val ENCRYPT_PREFIX   = "[ENC]"

    // ─────────────────────────────────────────────────────────────
    // Rooms
    // ─────────────────────────────────────────────────────────────

    const val ROOM_GENERAL     = "general"
    const val ROOM_RANDOM      = "random"
    const val ROOM_TECH        = "tech"
    val DEFAULT_ROOMS          = listOf(ROOM_GENERAL, ROOM_RANDOM, ROOM_TECH)

    // ─────────────────────────────────────────────────────────────
    // Application Meta
    // ─────────────────────────────────────────────────────────────

    const val APP_NAME         = "LanChat"
    const val VERSION          = "1.0.0"
    const val WINDOW_WIDTH     = 1150.0
    const val WINDOW_HEIGHT    = 720.0
    const val SIDEBAR_WIDTH    = 230.0
    const val MIN_USERNAME_LEN = 2
    const val MAX_USERNAME_LEN = 20

    // ─────────────────────────────────────────────────────────────
    // Server Settings
    // ─────────────────────────────────────────────────────────────

    const val MAX_CLIENTS      = 50
    const val SERVER_NAME      = "LanChat-Server"
    const val SERVER_VERSION_HEADER = "X-LanChat-Version: $VERSION"
}
