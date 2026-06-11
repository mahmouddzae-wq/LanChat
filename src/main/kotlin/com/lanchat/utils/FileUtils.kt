package com.lanchat.utils

import java.io.*
import java.net.Socket
import java.nio.file.Files
import java.text.DecimalFormat

/**
 * Utilities for file transfer, chat history persistence, and download management.
 */
object FileUtils {

    private val TAG = "FileUtils"

    // ─── Directory Setup ─────────────────────────────────────────

    fun ensureDirectories() {
        listOf(Constants.DOWNLOADS_DIR, Constants.HISTORY_DIR, Constants.LOGS_DIR)
            .forEach { File(it).mkdirs() }
    }

    // ─── File Transfer ───────────────────────────────────────────

    /**
     * Sends a file through a socket in chunks.
     * Calls [onProgress] with bytes sent so far (0.0–1.0).
     */
    fun sendFile(file: File, socket: Socket, onProgress: (Double) -> Unit = {}) {
        Logger.info(TAG, "Sending file: ${file.name} (${humanReadableSize(file.length())})")
        val out = DataOutputStream(socket.getOutputStream().buffered(Constants.BUFFER_SIZE))
        val totalBytes = file.length()
        var bytesSent = 0L

        file.inputStream().buffered(Constants.FILE_CHUNK_SIZE).use { fileIn ->
            val buffer = ByteArray(Constants.FILE_CHUNK_SIZE)
            var read: Int
            while (fileIn.read(buffer).also { read = it } != -1) {
                out.write(buffer, 0, read)
                bytesSent += read
                onProgress(bytesSent.toDouble() / totalBytes)
            }
            out.flush()
        }
        Logger.info(TAG, "File sent: ${file.name}")
    }

    /**
     * Receives a file from a socket, saving it to the downloads directory.
     * Returns the saved File.
     */
    fun receiveFile(fileName: String, fileSize: Long, socket: Socket, onProgress: (Double) -> Unit = {}): File {
        Logger.info(TAG, "Receiving file: $fileName (${humanReadableSize(fileSize)})")
        ensureDirectories()

        val destFile = resolveUniqueFile(Constants.DOWNLOADS_DIR, fileName)
        val inp = DataInputStream(socket.getInputStream().buffered(Constants.BUFFER_SIZE))
        var bytesReceived = 0L

        FileOutputStream(destFile).buffered(Constants.FILE_CHUNK_SIZE).use { fileOut ->
            val buffer = ByteArray(Constants.FILE_CHUNK_SIZE)
            while (bytesReceived < fileSize) {
                val toRead = minOf(buffer.size.toLong(), fileSize - bytesReceived).toInt()
                val read = inp.read(buffer, 0, toRead)
                if (read == -1) break
                fileOut.write(buffer, 0, read)
                bytesReceived += read
                onProgress(bytesReceived.toDouble() / fileSize)
            }
        }
        Logger.info(TAG, "File received: ${destFile.absolutePath}")
        return destFile
    }

    // ─── Chat History ─────────────────────────────────────────────

    fun historyFile(room: String): File {
        ensureDirectories()
        return File(Constants.HISTORY_DIR, "$room.txt")
    }

    fun appendHistory(room: String, line: String) {
        try {
            historyFile(room).appendText("$line\n", Charsets.UTF_8)
        } catch (e: Exception) {
            Logger.warn(TAG, "History write failed: ${e.message}")
        }
    }

    fun readHistory(room: String, maxLines: Int = Constants.MAX_HISTORY_MSGS): List<String> {
        val file = historyFile(room)
        if (!file.exists()) return emptyList()
        return try {
            file.readLines(Charsets.UTF_8).takeLast(maxLines)
        } catch (e: Exception) {
            Logger.warn(TAG, "History read failed: ${e.message}")
            emptyList()
        }
    }

    // ─── Helpers ──────────────────────────────────────────────────

    fun humanReadableSize(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        val fmt = DecimalFormat("#.##")
        var value = bytes.toDouble()
        var unit = "B"
        for (u in units) {
            if (value < 1024) break
            value /= 1024
            unit = u
        }
        return "${fmt.format(value)} $unit"
    }

    fun mimeIcon(fileName: String): String = when {
        fileName.matches(Regex(".*\\.(jpg|jpeg|png|gif|bmp|webp)", RegexOption.IGNORE_CASE)) -> "🖼"
        fileName.matches(Regex(".*\\.(mp4|avi|mov|mkv)",          RegexOption.IGNORE_CASE)) -> "🎬"
        fileName.matches(Regex(".*\\.(mp3|wav|flac|ogg)",         RegexOption.IGNORE_CASE)) -> "🎵"
        fileName.matches(Regex(".*\\.pdf",                         RegexOption.IGNORE_CASE)) -> "📄"
        fileName.matches(Regex(".*\\.(zip|rar|7z|tar\\.gz)",      RegexOption.IGNORE_CASE)) -> "📦"
        fileName.matches(Regex(".*\\.(kt|java|py|js|ts|c|cpp)",   RegexOption.IGNORE_CASE)) -> "💻"
        else -> "📎"
    }

    private fun resolveUniqueFile(dir: String, name: String): File {
        var file = File(dir, name)
        if (!file.exists()) return file
        val dotIdx = name.lastIndexOf('.')
        val base = if (dotIdx >= 0) name.substring(0, dotIdx) else name
        val ext  = if (dotIdx >= 0) name.substring(dotIdx)   else ""
        var counter = 1
        while (file.exists()) {
            file = File(dir, "$base($counter)$ext")
            counter++
        }
        return file
    }

    fun isImageFile(file: File): Boolean =
        file.name.matches(Regex(".*\\.(jpg|jpeg|png|gif|bmp|webp)", RegexOption.IGNORE_CASE))
}
