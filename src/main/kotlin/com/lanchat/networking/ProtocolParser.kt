package com.lanchat.networking

import com.lanchat.utils.Constants

/**
 * Stateless parser for the LanChat wire protocol.
 *
 * Every incoming line has the form:
 *   COMMAND:arg1:arg2:...argN
 *
 * This object validates and deconstructs those lines safely,
 * returning a typed [ParsedCommand] or null on failure.
 */
object ProtocolParser {

    /** Represents a fully parsed and validated protocol command. */
    data class ParsedCommand(
        val cmd: String,
        val args: List<String>
    ) {
        fun arg(index: Int, default: String = ""): String = args.getOrElse(index) { default }
        fun hasArgs(count: Int): Boolean = args.size >= count
    }

    /**
     * Parses a raw protocol line.
     * Returns null for blank lines or lines without a recognisable command prefix.
     *
     * Handles commands with colons inside the last argument (e.g. MSG content that
     * contains colons) by using [limit] to cap splitting.
     */
    fun parse(line: String): ParsedCommand? {
        val trimmed = line.trim()
        if (trimmed.isBlank()) return null

        // Special single-word commands
        if (trimmed == Constants.CMD_PING) return ParsedCommand(Constants.CMD_PING, emptyList())
        if (trimmed == Constants.CMD_PONG) return ParsedCommand(Constants.CMD_PONG, emptyList())

        val colonIdx = trimmed.indexOf(':')
        if (colonIdx < 0) return null

        val cmd = trimmed.substring(0, colonIdx)
        val rest = trimmed.substring(colonIdx + 1)

        // Determine split limit based on command type (protect content fields)
        val splitLimit = when (cmd) {
            Constants.CMD_MSG        -> 3   // sender, room, content (content may have colons)
            Constants.CMD_PRIVATE    -> 3   // from, to, content
            Constants.CMD_FILE_OFFER -> 5   // from, to, name, size, id
            Constants.CMD_ENCRYPT    -> 1   // single base64 payload
            else                     -> -1  // unlimited
        }

        val args = if (splitLimit > 0) rest.split(":", limit = splitLimit)
                   else rest.split(":")

        return ParsedCommand(cmd, args)
    }

    // ─── Command builders (outbound) ─────────────────────────────

    fun buildJoin(username: String)      = "${Constants.CMD_JOIN}:$username"
    fun buildLeave(username: String)     = "${Constants.CMD_LEAVE}:$username"
    fun buildPing()                      = Constants.CMD_PING
    fun buildPong()                      = Constants.CMD_PONG

    fun buildMsg(sender: String, room: String, content: String) =
        "${Constants.CMD_MSG}:$sender:$room:$content"

    fun buildPrivate(from: String, to: String, content: String) =
        "${Constants.CMD_PRIVATE}:$from:$to:$content"

    fun buildTyping(username: String, room: String) =
        "${Constants.CMD_TYPING}:$username:$room"

    fun buildStopTyping(username: String) =
        "${Constants.CMD_STOP_TYPING}:$username"

    fun buildFileOffer(from: String, to: String, name: String, size: Long, id: String) =
        "${Constants.CMD_FILE_OFFER}:$from:$to:$name:$size:$id"

    fun buildFileAccept(offerId: String, port: Int) =
        "${Constants.CMD_FILE_ACCEPT}:$offerId:$port"

    fun buildFileReject(offerId: String) =
        "${Constants.CMD_FILE_REJECT}:$offerId"

    fun buildFileDone(offerId: String) =
        "${Constants.CMD_FILE_DONE}:$offerId"

    fun buildUserList(users: List<String>) =
        "${Constants.CMD_USERLIST}:${users.joinToString(Constants.LIST_SEP)}"

    fun buildRoomList(rooms: List<String>) =
        "${Constants.CMD_ROOM_LIST}:${rooms.joinToString(Constants.LIST_SEP)}"

    fun buildServerMsg(content: String) =
        "${Constants.CMD_SERVER_MSG}:$content"

    fun buildReact(msgId: String, emoji: String, username: String) =
        "${Constants.CMD_REACT}:$msgId:$emoji:$username"

    // ─── Validation ───────────────────────────────────────────────

    /** Returns true for commands the server should forward to other clients. */
    fun isRoutable(cmd: String) = cmd in setOf(
        Constants.CMD_MSG, Constants.CMD_PRIVATE, Constants.CMD_TYPING,
        Constants.CMD_STOP_TYPING, Constants.CMD_FILE_OFFER,
        Constants.CMD_FILE_ACCEPT, Constants.CMD_FILE_REJECT,
        Constants.CMD_FILE_DONE, Constants.CMD_REACT,
        Constants.CMD_ROOM_JOIN, Constants.CMD_ROOM_LEAVE
    )

    /** Returns true for internal/control commands handled server-side. */
    fun isControlCommand(cmd: String) = cmd in setOf(
        Constants.CMD_JOIN, Constants.CMD_LEAVE,
        Constants.CMD_PING, Constants.CMD_PONG
    )
}
