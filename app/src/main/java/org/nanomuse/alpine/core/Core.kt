package org.nanomuse.alpine.core

import java.io.File
import java.security.MessageDigest

/** Persian-first error type. Technical details stay in `cause` for logs. */
sealed class AppError(messageFa: String, cause: Throwable? = null) : Exception(messageFa, cause) {
    class Network(messageFa: String, cause: Throwable? = null) : AppError(messageFa, cause)
    class Storage(messageFa: String, cause: Throwable? = null) : AppError(messageFa, cause)
    class Archive(messageFa: String, cause: Throwable? = null) : AppError(messageFa, cause)
    class Integrity(messageFa: String, cause: Throwable? = null) : AppError(messageFa, cause)
    class Runtime(messageFa: String, cause: Throwable? = null) : AppError(messageFa, cause)
    class Catalog(messageFa: String, cause: Throwable? = null) : AppError(messageFa, cause)
    class Unsupported(messageFa: String, cause: Throwable? = null) : AppError(messageFa, cause)
}

object Sha256 {
    private val HEX = "0123456789abcdef".toCharArray()

    fun of(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return toHex(md.digest())
    }

    fun of(bytes: ByteArray): String = toHex(MessageDigest.getInstance("SHA-256").digest(bytes))

    fun isHex64(s: String): Boolean = s.length == 64 && s.all { it in "0123456789abcdefABCDEF" }

    private fun toHex(bytes: ByteArray): String {
        val out = CharArray(bytes.size * 2)
        var i = 0
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            out[i++] = HEX[v ushr 4]
            out[i++] = HEX[v and 0x0F]
        }
        return String(out)
    }
}

object Space {
    fun freeBytes(dir: File): Long {
        var d = dir
        while (!d.exists() && d.parentFile != null) d = d.parentFile!!
        return try {
            d.usableSpace
        } catch (_: Exception) {
            -1L
        }
    }

    /**
     * Sums regular file sizes without ever throwing.
     *
     * File.walkTopDown() asserts that the root is a directory and crashes with
     * an AssertionError if the folder disappears mid-walk (install/uninstall
     * running in parallel). This iterative version only reads what exists and
     * skips symlinks so a guest absolute symlink can never create a cycle.
     */
    fun dirSize(dir: File): Long {
        if (!dir.isDirectory) return 0L
        var total = 0L
        val pending = ArrayDeque<File>()
        pending.addLast(dir)
        while (pending.isNotEmpty()) {
            val current = pending.removeLast()
            val children = try {
                current.listFiles()
            } catch (_: Exception) {
                null
            } ?: continue
            for (child in children) {
                try {
                    val isLink = java.nio.file.Files.isSymbolicLink(child.toPath())
                    if (child.isDirectory && !isLink) pending.addLast(child)
                    else if (child.isFile && !isLink) total += child.length()
                } catch (_: Exception) {
                    // The entry vanished while we were looking at it.
                }
            }
        }
        return total
    }

    fun human(bytes: Long): String {
        if (bytes < 0) return "نامشخص"
        if (bytes < 1024) return "$bytes بایت"
        val units = arrayOf("کیلوبایت", "مگابایت", "گیگابایت", "ترابایت")
        var value = bytes.toDouble()
        var unit = -1
        while (value >= 1024 && unit < units.lastIndex) {
            value /= 1024.0
            unit++
        }
        return if (unit < 0) "$bytes بایت"
        else String.format(java.util.Locale.US, "%.1f %s", value, units[unit])
    }
}

/** Atomic text write: prevents half-written JSON/state files. */
fun File.writeAtomic(text: String) {
    parentFile?.mkdirs()
    val tmp = File(parentFile, "$name.tmp")
    tmp.writeText(text)
    if (!tmp.renameTo(this)) {
        tmp.copyTo(this, overwrite = true)
        tmp.delete()
    }
}
