package org.nanomuse.alpine.core

import java.io.File

/**
 * Lightweight diagnostic log. User-facing text is always Persian; technical
 * details stay in this file and are only shown in the diagnostics screen.
 */
object AppLog {

    private const val MAX_BYTES = 256 * 1024L
    private const val FILE_NAME = "linux-manager.log"

    @Volatile
    private var logFile: File? = null

    fun init(filesDir: File) {
        val dir = File(filesDir, "log")
        if (!dir.exists()) dir.mkdirs()
        logFile = File(dir, FILE_NAME)
    }

    fun i(tag: String, message: String) = write("I", tag, message)
    fun w(tag: String, message: String) = write("W", tag, message)
    fun e(tag: String, message: String, error: Throwable? = null) {
        val detail = if (error == null) message else "$message | ${error.javaClass.simpleName}: ${error.message}"
        write("E", tag, detail)
    }

    private fun write(level: String, tag: String, message: String) {
        val file = logFile ?: return
        try {
            if (file.length() > MAX_BYTES) {
                val backup = File(file.parentFile, "$FILE_NAME.1")
                if (backup.exists()) backup.delete()
                file.renameTo(backup)
            }
            val line = "${System.currentTimeMillis()} $level/$tag: $message\n"
            file.appendText(line)
        } catch (_: Exception) {
            // Logging must never crash the application.
        }
    }

    fun tail(lines: Int = 60): String {
        val file = logFile ?: return ""
        return try {
            if (!file.exists()) "" else file.readLines().takeLast(lines).joinToString("\n")
        } catch (_: Exception) {
            ""
        }
    }

    fun currentFile(): File? = logFile
}
