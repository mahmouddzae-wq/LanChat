package com.lanchat.utils

import java.io.File
import java.util.Properties

/**
 * Persistent user preferences backed by a Java [Properties] file.
 * Stored at: ~/.lanchat/settings.properties
 *
 * Used for remembering last username, server IP, port, notification
 * preferences, and encryption toggle.
 */
object AppSettings {

    private val TAG = "AppSettings"
    private val settingsFile: File by lazy {
        val dir = File(System.getProperty("user.home"), ".lanchat")
        dir.mkdirs()
        File(dir, "settings.properties")
    }

    private val props = Properties()

    init { load() }

    // ─── Keys ────────────────────────────────────────────────────

    private const val KEY_USERNAME    = "username"
    private const val KEY_SERVER_IP   = "server.ip"
    private const val KEY_SERVER_PORT = "server.port"
    private const val KEY_ENCRYPT     = "encryption.enabled"
    private const val KEY_SAVE_HIST   = "history.save"
    private const val KEY_NOTIF       = "notifications.enabled"
    private const val KEY_THEME       = "theme"
    private const val KEY_WINDOW_W    = "window.width"
    private const val KEY_WINDOW_H    = "window.height"

    // ─── Accessors ───────────────────────────────────────────────

    var lastUsername: String
        get() = props.getProperty(KEY_USERNAME, "")
        set(v) { props[KEY_USERNAME] = v; save() }

    var lastServerIp: String
        get() = props.getProperty(KEY_SERVER_IP, "")
        set(v) { props[KEY_SERVER_IP] = v; save() }

    var lastServerPort: Int
        get() = props.getProperty(KEY_SERVER_PORT, "${Constants.TCP_PORT}").toIntOrNull() ?: Constants.TCP_PORT
        set(v) { props[KEY_SERVER_PORT] = v.toString(); save() }

    var encryptionEnabled: Boolean
        get() = props.getProperty(KEY_ENCRYPT, "true").toBoolean()
        set(v) { props[KEY_ENCRYPT] = v.toString(); save() }

    var saveHistory: Boolean
        get() = props.getProperty(KEY_SAVE_HIST, "true").toBoolean()
        set(v) { props[KEY_SAVE_HIST] = v.toString(); save() }

    var notificationsEnabled: Boolean
        get() = props.getProperty(KEY_NOTIF, "true").toBoolean()
        set(v) { props[KEY_NOTIF] = v.toString(); save() }

    var theme: String
        get() = props.getProperty(KEY_THEME, "dark")
        set(v) { props[KEY_THEME] = v; save() }

    var windowWidth: Double
        get() = props.getProperty(KEY_WINDOW_W, "${Constants.WINDOW_WIDTH}").toDoubleOrNull() ?: Constants.WINDOW_WIDTH
        set(v) { props[KEY_WINDOW_W] = v.toString(); save() }

    var windowHeight: Double
        get() = props.getProperty(KEY_WINDOW_H, "${Constants.WINDOW_HEIGHT}").toDoubleOrNull() ?: Constants.WINDOW_HEIGHT
        set(v) { props[KEY_WINDOW_H] = v.toString(); save() }

    // ─── Persistence ─────────────────────────────────────────────

    private fun load() {
        if (!settingsFile.exists()) return
        try {
            settingsFile.inputStream().use { props.load(it) }
            Logger.debug(TAG, "Settings loaded from ${settingsFile.absolutePath}")
        } catch (e: Exception) {
            Logger.warn(TAG, "Could not load settings: ${e.message}")
        }
    }

    fun save() {
        try {
            settingsFile.outputStream().use {
                props.store(it, "LanChat User Settings — ${Constants.APP_NAME} v${Constants.VERSION}")
            }
        } catch (e: Exception) {
            Logger.warn(TAG, "Could not save settings: ${e.message}")
        }
    }

    fun reset() {
        props.clear()
        save()
        Logger.info(TAG, "Settings reset to defaults")
    }

    fun dump(): String = buildString {
        append("=== LanChat Settings ===" + "\n")
        props.entries.sortedBy { it.key.toString() }.forEach { (k, v) ->
            append("  $k = $v" + "\n")
        }
    }
}
