package com.lanchat

import com.lanchat.client.ChatUI
import com.lanchat.server.ChatServer
import com.lanchat.utils.Constants
import com.lanchat.utils.Logger
import javafx.application.Application

/**
 * LanChat Entry Point
 *
 * Run modes:
 *   (no args)       → Launch the GUI client (default)
 *   --server        → Run headless server only
 *   --server --port <n> → Headless server on custom port
 *   --version       → Print version and exit
 *
 * GUI mode auto-prompts for username + connection settings.
 */
fun main(args: Array<String>) {
    Logger.info("Main", "LanChat ${Constants.VERSION} starting — args: ${args.toList()}")

    when {
        "--version" in args -> {
            println("LanChat ${Constants.VERSION}")
        }
        "--server" in args -> {
            val portIdx = args.indexOf("--port")
            val port = if (portIdx >= 0 && portIdx + 1 < args.size)
                args[portIdx + 1].toIntOrNull() ?: Constants.TCP_PORT
            else Constants.TCP_PORT

            Logger.info("Main", "Starting headless server on port $port")
            val server = ChatServer(port)
            server.start()

            Runtime.getRuntime().addShutdownHook(Thread {
                Logger.info("Main", "Shutdown hook — stopping server")
                server.stop()
                Logger.flush()
            })

            // Block until interrupted
            println("╔══════════════════════════════════╗")
            println("║  LanChat Headless Server         ║")
            println("║  Port: $port                     ║")
            println("║  Press Ctrl+C to stop            ║")
            println("╚══════════════════════════════════╝")
            Thread.currentThread().join()
        }
        else -> {
            Logger.info("Main", "Launching JavaFX GUI")
            Application.launch(ChatUI::class.java, *args)
        }
    }
}
