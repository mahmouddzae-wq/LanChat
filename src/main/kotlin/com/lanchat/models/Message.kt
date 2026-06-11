package com.lanchat.models


import com.lanchat.utils.Constants
import java.io.Serializable
import java.text.SimpleDateFormat
import java.util.Date
import java.util.UUID

/**
 * Sealed class hierarchy representing every message type in LanChat.
 * Each variant maps directly to a protocol command.
 */
sealed class Message : Serializable {

    abstract val id: String
    abstract val timestamp: Long
    abstract val sender: String

    fun formattedTime(): String = TIME_FMT.format(Date(timestamp))
    fun formattedDate(): String = DATE_FMT.format(Date(timestamp))

    // ── Public broadcast text message ───────────────────────────
    data class Chat(
        override val id: String      = UUID.randomUUID().toString(),
        override val timestamp: Long = java.lang.System.currentTimeMillis(),
        override val sender: String,
        val content: String,
        val room: String             = Constants.ROOM_GENERAL,
        val encrypted: Boolean       = false,
        val reactions: MutableMap<String, MutableSet<String>> = mutableMapOf()
    ) : Message()

    // ── Direct / private message ────────────────────────────────
    data class Private(
        override val id: String      = UUID.randomUUID().toString(),
        override val timestamp: Long = java.lang.System.currentTimeMillis(),
        override val sender: String,
        val recipient: String,
        val content: String,
        val encrypted: Boolean       = false
    ) : Message()

    // ── File transfer offer/notification ────────────────────────
    data class FileOffer(
        override val id: String      = UUID.randomUUID().toString(),
        override val timestamp: Long = java.lang.System.currentTimeMillis(),
        override val sender: String,
        val recipient: String,       // "ALL" = broadcast
        val fileName: String,
        val fileSize: Long,
        val transferPort: Int        = Constants.FILE_TRANSFER_PORT,
        var status: FileStatus       = FileStatus.PENDING
    ) : Message() {
        enum class FileStatus { PENDING, ACCEPTED, REJECTED, TRANSFERRING, DONE, FAILED }
    }

    // ── Server / system notification ────────────────────────────
    data class System(
        override val id: String      = UUID.randomUUID().toString(),
        override val timestamp: Long = java.lang.System.currentTimeMillis(),
        override val sender: String  = Constants.SERVER_NAME,
        val content: String,
        val kind: SystemKind         = SystemKind.INFO
    ) : Message() {
        enum class SystemKind { INFO, WARNING, ERROR, JOIN, LEAVE }
    }

    // ── Typing indicator (not persisted to history) ──────────────
    data class TypingIndicator(
        override val id: String      = UUID.randomUUID().toString(),
        override val timestamp: Long = java.lang.System.currentTimeMillis(),
        override val sender: String,
        val room: String,
        val isTyping: Boolean        = true
    ) : Message()

    // ─────────────────────────────────────────────────────────────
    // Protocol serialization helpers
    // ─────────────────────────────────────────────────────────────

    companion object {
        private val TIME_FMT = SimpleDateFormat("HH:mm")
        private val DATE_FMT = SimpleDateFormat("dd MMM yyyy")

        fun parse(line: String): Message? {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) return null

            return try {
                when {
                    trimmed.startsWith("${Constants.CMD_MSG}${Constants.SEP}") -> {
                        // MSG:<sender>:<room>:<content>
                        val parts = trimmed.removePrefix("${Constants.CMD_MSG}:").split(":", limit = 3)
                        if (parts.size < 3) return null
                        Chat(sender = parts[0], room = parts[1], content = parts[2])
                    }
                    trimmed.startsWith("${Constants.CMD_PRIVATE}${Constants.SEP}") -> {
                        // PRIVATE:<from>:<to>:<content>
                        val parts = trimmed.removePrefix("${Constants.CMD_PRIVATE}:").split(":", limit = 3)
                        if (parts.size < 3) return null
                        Private(sender = parts[0], recipient = parts[1], content = parts[2])
                    }
                    trimmed.startsWith("${Constants.CMD_SERVER_MSG}${Constants.SEP}") -> {
                        val content = trimmed.removePrefix("${Constants.CMD_SERVER_MSG}:")
                        System(content = content, kind = System.SystemKind.INFO)
                    }
                    trimmed.startsWith("${Constants.CMD_TYPING}${Constants.SEP}") -> {
                        val parts = trimmed.removePrefix("${Constants.CMD_TYPING}:").split(":", limit = 2)
                        TypingIndicator(sender = parts[0], room = parts.getOrElse(1) { Constants.ROOM_GENERAL })
                    }
                    trimmed.startsWith("${Constants.CMD_STOP_TYPING}${Constants.SEP}") -> {
                        val sender = trimmed.removePrefix("${Constants.CMD_STOP_TYPING}:")
                        TypingIndicator(sender = sender, room = "", isTyping = false)
                    }
                    trimmed.startsWith("${Constants.CMD_FILE_OFFER}${Constants.SEP}") -> {
                        // FILE_OFFER:<from>:<to>:<name>:<size>:<id>
                        val parts = trimmed.removePrefix("${Constants.CMD_FILE_OFFER}:").split(":", limit = 5)
                        if (parts.size < 5) return null
                        FileOffer(
                            id = parts[4], sender = parts[0], recipient = parts[1],
                            fileName = parts[2], fileSize = parts[3].toLongOrNull() ?: 0L
                        )
                    }
                    trimmed.startsWith("${Constants.CMD_JOIN}${Constants.SEP}") -> {
                        val user = trimmed.removePrefix("${Constants.CMD_JOIN}:")
                        System(content = "★ $user joined the chat", kind = System.SystemKind.JOIN)
                    }
                    trimmed.startsWith("${Constants.CMD_LEAVE}${Constants.SEP}") -> {
                        val user = trimmed.removePrefix("${Constants.CMD_LEAVE}:")
                        System(content = "✦ $user left the chat", kind = System.SystemKind.LEAVE)
                    }
                    else -> null
                }
            } catch (e: Exception) {
                null
            }
        }

        // Serialise outgoing commands

        fun chatCommand(sender: String, room: String, content: String): String =
            "${Constants.CMD_MSG}:$sender:$room:$content"

        fun privateCommand(from: String, to: String, content: String): String =
            "${Constants.CMD_PRIVATE}:$from:$to:$content"

        fun typingCommand(username: String, room: String): String =
            "${Constants.CMD_TYPING}:$username:$room"

        fun stopTypingCommand(username: String): String =
            "${Constants.CMD_STOP_TYPING}:$username"

        fun fileOfferCommand(offer: FileOffer): String =
            "${Constants.CMD_FILE_OFFER}:${offer.sender}:${offer.recipient}:${offer.fileName}:${offer.fileSize}:${offer.id}"

        fun joinCommand(username: String): String =
            "${Constants.CMD_JOIN}:$username"

        fun leaveCommand(username: String): String =
            "${Constants.CMD_LEAVE}:$username"

        fun pingCommand() = Constants.CMD_PING
        fun pongCommand() = Constants.CMD_PONG
    }
}
