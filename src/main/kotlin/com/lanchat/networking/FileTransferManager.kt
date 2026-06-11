package com.lanchat.networking

import com.lanchat.utils.Constants
import com.lanchat.utils.FileUtils
import com.lanchat.utils.Logger
import java.io.File
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * Manages peer-to-peer file transfers over a dedicated TCP connection.
 *
 * Protocol:
 *  1. Receiver opens a [ServerSocket] on a free port
 *  2. Receiver sends FILE_ACCEPT:<offerId>:<port> to the server
 *  3. Sender connects to receiver's IP + port
 *  4. Sender streams the file in [Constants.FILE_CHUNK_SIZE] chunks
 *  5. Sender sends FILE_DONE after completion
 *
 * Progress is reported via callbacks for UI progress bars.
 */
object FileTransferManager {

    private val TAG = "FileTransfer"

    // ─── Sender side ──────────────────────────────────────────────

    /**
     * Connect to the receiver and send [file].
     * Runs in a background thread — safe to call on any thread.
     *
     * @param receiverIp   IP address of the machine receiving the file
     * @param port         Port the receiver is listening on
     * @param file         The file to send
     * @param offerId      The transfer ID (for logging)
     * @param onProgress   Progress callback (0.0 – 1.0)
     * @param onDone       Called when transfer completes successfully
     * @param onError      Called if an error occurs
     */
    fun sendFile(
        receiverIp: String,
        port: Int,
        file: File,
        offerId: String,
        onProgress: (Double) -> Unit = {},
        onDone:     () -> Unit        = {},
        onError:    (String) -> Unit  = {}
    ) {
        thread(isDaemon = true, name = "FileTransfer-Send-$offerId") {
            try {
                Logger.info(TAG, "Connecting to $receiverIp:$port to send '${file.name}'")
                Socket(receiverIp, port).use { socket ->
                    socket.soTimeout = 60_000
                    FileUtils.sendFile(file, socket, onProgress)
                }
                Logger.info(TAG, "Transfer complete: ${file.name}")
                onDone()
            } catch (e: Exception) {
                Logger.error(TAG, "Send failed for offer $offerId", e)
                onError("Send failed: ${e.message}")
            }
        }
    }

    // ─── Receiver side ────────────────────────────────────────────

    /**
     * Opens a temporary server socket, waits for the sender, and receives the file.
     * Returns the port the receiver is listening on so the caller can broadcast FILE_ACCEPT.
     *
     * @param fileName     Name to save the file as
     * @param fileSize     Expected file size in bytes
     * @param offerId      Transfer ID (logging)
     * @param onReady      Called with the listening port as soon as the socket is open
     * @param onProgress   Progress callback
     * @param onDone       Called with the saved [File] on success
     * @param onError      Called with a message on failure
     */
    fun receiveFile(
        fileName: String,
        fileSize: Long,
        offerId: String,
        onReady:    (port: Int) -> Unit,
        onProgress: (Double) -> Unit     = {},
        onDone:     (File) -> Unit       = {},
        onError:    (String) -> Unit     = {}
    ) {
        thread(isDaemon = true, name = "FileTransfer-Recv-$offerId") {
            try {
                // Bind on any free port
                ServerSocket(0).use { serverSocket ->
                    serverSocket.soTimeout = 30_000
                    val listeningPort = serverSocket.localPort
                    Logger.info(TAG, "Receive socket ready on port $listeningPort for '$fileName'")
                    onReady(listeningPort)

                    serverSocket.accept().use { socket ->
                        socket.soTimeout = 60_000
                        val saved = FileUtils.receiveFile(fileName, fileSize, socket, onProgress)
                        Logger.info(TAG, "File received: ${saved.absolutePath}")
                        onDone(saved)
                    }
                }
            } catch (e: Exception) {
                Logger.error(TAG, "Receive failed for offer $offerId", e)
                onError("Receive failed: ${e.message}")
            }
        }
    }

    // ─── Utility ──────────────────────────────────────────────────

    /**
     * Opens a file in the OS default application.
     * Works on Linux (xdg-open), macOS (open), and Windows (start).
     */
    fun openFile(file: File) {
        try {
            val os = System.getProperty("os.name").toLowerCase()
            val cmd = when {
                os.contains("win")   -> arrayOf("cmd", "/c", "start", "", file.absolutePath)
                os.contains("mac")   -> arrayOf("open", file.absolutePath)
                else                 -> arrayOf("xdg-open", file.absolutePath)
            }
            Runtime.getRuntime().exec(cmd)
            Logger.info(TAG, "Opened file: ${file.absolutePath}")
        } catch (e: Exception) {
            Logger.warn(TAG, "Could not open file: ${e.message}")
        }
    }

    /**
     * Returns a free local port.
     */
    fun findFreePort(): Int {
        return ServerSocket(0).use { it.localPort }
    }
}
