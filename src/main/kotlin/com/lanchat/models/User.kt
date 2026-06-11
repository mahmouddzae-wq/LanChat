package com.lanchat.models

import java.net.InetAddress

/**
 * Represents a connected LanChat user.
 * Immutable identity fields; mutable connection/status state.
 */
data class User(
    val username: String,
    val address: String  = "",
    var status: Status   = Status.ONLINE,
    val joinedAt: Long   = java.lang.System.currentTimeMillis(),
    var currentRoom: String = "general",
    var isTyping: Boolean = false
) {
    enum class Status { ONLINE, AWAY, OFFLINE }

    val displayName: String get() = username
    val initials: String get() = username.take(2).toUpperCase()

    fun isOnline() = status == Status.ONLINE

    /**
     * Returns a color integer (for avatar background) derived from username hash.
     * Produces a deterministic, vibrant color per user.
     */
    fun avatarColorHex(): String {
        val colors = listOf(
            "#5865F2", "#EB459E", "#FEE75C", "#57F287",
            "#ED4245", "#00B0F4", "#F47B67", "#A3BE8C",
            "#D08770", "#B48EAD", "#88C0D0", "#81A1C1"
        )
        val idx = (username.hashCode() and 0x7FFFFFFF) % colors.size
        return colors[idx]
    }

    companion object {
        fun validate(username: String): String? {
            if (username.isBlank()) return "Username cannot be empty"
            if (username.length < 2)  return "Username too short (min 2 chars)"
            if (username.length > 20) return "Username too long (max 20 chars)"
            if (!username.matches(Regex("[a-zA-Z0-9_\\-]+")))
                return "Username may only contain letters, numbers, _ and -"
            return null // valid
        }
    }
}
