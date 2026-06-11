package com.lanchat.utils

import java.io.File
import java.io.FileWriter
import java.io.PrintWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Thread-safe, non-blocking logger with console + file output.
 * Uses a background queue to prevent I/O from slowing the main threads.
 */
object Logger {

    enum class Level(val label: String, val ansiColor: String) {
        DEBUG("DEBUG", "\u001b[36m"),   // Cyan
        INFO ("INFO ", "\u001b[32m"),   // Green
        WARN ("WARN ", "\u001b[33m"),   // Yellow
        ERROR("ERROR", "\u001b[31m"),   // Red
        RESET("     ", "\u001b[0m")
    }

    private val ANSI_RESET = "\u001b[0m"
    private val timestampFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS")
    private val fileDateFmt  = SimpleDateFormat("yyyy-MM-dd")

    private val logQueue = LinkedBlockingQueue<LogEntry>(10_000)
    private var fileWriter: PrintWriter? = null
    private var currentLogFile: File? = null
    private var minLevel = Level.DEBUG
    private var writeToFile = true

    data class LogEntry(val level: Level, val tag: String, val message: String, val timestamp: Long = java.lang.System.currentTimeMillis())

    init {
        setupLogFile()
        startWriterThread()
    }

    private fun setupLogFile() {
        try {
            val dir = File(Constants.LOGS_DIR)
            dir.mkdirs()
            val today = fileDateFmt.format(Date())
            currentLogFile = File(dir, "lanchat-$today.log")
            fileWriter = PrintWriter(FileWriter(currentLogFile!!, true), true)
        } catch (e: Exception) {
            System.err.println("Logger: Cannot open log file: ${e.message}")
            writeToFile = false
        }
    }

    private fun startWriterThread() {
        thread(isDaemon = true, name = "LanChat-Logger") {
            while (true) {
                try {
                    val entry = logQueue.poll(1, TimeUnit.SECONDS) ?: continue
                    writeEntry(entry)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }
    }

    private fun writeEntry(entry: LogEntry) {
        val ts = timestampFmt.format(Date(entry.timestamp))
        val tag = entry.tag.padEnd(20)
        val consoleLine = "${entry.level.ansiColor}[$ts] ${entry.level.label} $tag| ${entry.message}$ANSI_RESET"
        val fileLine    = "[$ts] ${entry.level.label} $tag| ${entry.message}"

        println(consoleLine)
        if (writeToFile) {
            try {
                fileWriter?.println(fileLine)
            } catch (e: Exception) {
                System.err.println("Logger: File write failed: ${e.message}")
            }
        }
    }

    private fun log(level: Level, tag: String, message: String) {
        if (level.ordinal < minLevel.ordinal) return
        logQueue.offer(LogEntry(level, tag, message))
    }

    fun debug(tag: String, message: String) = log(Level.DEBUG, tag, message)
    fun info (tag: String, message: String) = log(Level.INFO,  tag, message)
    fun warn (tag: String, message: String) = log(Level.WARN,  tag, message)
    fun error(tag: String, message: String) = log(Level.ERROR, tag, message)

    fun error(tag: String, message: String, throwable: Throwable) {
        log(Level.ERROR, tag, "$message — ${throwable.javaClass.simpleName}: ${throwable.message}")
    }

    fun setMinLevel(level: Level) { minLevel = level }

    fun flush() {
        Thread.sleep(200)
        fileWriter?.flush()
    }

    fun close() {
        flush()
        fileWriter?.close()
    }
}
