package org.nanomuse.alpine.distro

import android.os.Handler
import android.os.Looper
import org.nanomuse.alpine.core.AppError
import org.nanomuse.alpine.core.AppLog
import org.nanomuse.alpine.core.Sha256
import org.nanomuse.alpine.core.Space
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Resumable HTTP downloader with integrity verification.
 *
 * Guarantees:
 *  - a partially downloaded archive is kept as `<id>.rootfs.tar.gz.part` so a
 *    cancelled/interrupted download can be resumed later with a Range request;
 *  - a download is only reported as verified after the SHA256 in the catalog
 *    matches the bytes on disk;
 *  - duplicate concurrent downloads of the same distribution are impossible.
 */
class DownloadManager(
    private val repo: DistroRepository,
    private val callbackExecutor: Executor = Executor { command -> Handler(Looper.getMainLooper()).post(command) }
) {

    data class Progress(
        val downloaded: Long,
        val total: Long,
        val bytesPerSecond: Long,
        val etaSeconds: Long?,
        val resumed: Boolean
    ) {
        val percent: Int
            get() = if (total > 0) ((downloaded * 100) / total).toInt().coerceIn(0, 100) else -1
    }

    interface Listener {
        fun onProgress(progress: Progress)
        fun onVerified(file: File)
        fun onFailed(error: AppError)
        fun onCancelled()
    }

    @Volatile
    private var connection: HttpURLConnection? = null

    @Volatile
    private var cancelRequested = false

    @Volatile
    private var active = false

    private var worker: Thread? = null

    fun isActive(): Boolean = active

    fun partialBytes(id: String): Long =
        repo.partialFile(id).takeIf { it.exists() }?.length() ?: 0L

    fun hasVerifiedArchive(id: String): Boolean = repo.archiveFile(id).isFile

    /** Starts a download. Returns false when one is already running. */
    fun start(spec: DistroSpec, listener: Listener): Boolean {
        synchronized(this) {
            if (active) return false
            active = true
            cancelRequested = false
        }
        worker = Thread({ run(spec, listener) }, "download-${spec.id}").also { it.start() }
        return true
    }

    fun cancel() {
        cancelRequested = true
        try {
            connection?.disconnect()
        } catch (_: Exception) {
            // Nothing else to cancel.
        }
    }

    private fun post(block: () -> Unit) = callbackExecutor.execute(block)

    private fun run(spec: DistroSpec, listener: Listener) {
        val part = repo.partialFile(spec.id)
        val target = repo.archiveFile(spec.id)
        repo.downloadsDir().mkdirs()

        try {
            val expected = spec.rootfs.downloadBytes
            if (expected <= 0) throw AppError.Integrity("حجم فایل دانلود در فهرست معتبر نیست.")

            val free = Space.freeBytes(repo.downloadsDir())
            if (free in 0 until (expected + MIN_HEADROOM)) {
                throw AppError.Storage(
                    "فضای ذخیره‌سازی کافی نیست. حداقل " + Space.human(expected + MIN_HEADROOM) + " آزاد لازم است."
                )
            }

            var offset = if (part.exists()) part.length() else 0L
            if (offset > expected) {
                part.delete()
                offset = 0L
            }
            if (offset == expected && expected > 0) {
                // A previous run wrote every byte but was interrupted before the
                // atomic rename: verify and finish without re-downloading.
                verify(spec, part, target, expected, offset, listener)
                return
            }
            if (offset > 0 && target.exists()) target.delete()

            val url = URL(spec.rootfs.url)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                requestMethod = "GET"
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/octet-stream")
                if (offset > 0) setRequestProperty("Range", "bytes=$offset-")
            }
            connection = conn

            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_OK && offset > 0) {
                // Server ignored Range: restart from zero.
                AppLog.w(TAG, "server ignored Range; restarting download")
                part.delete()
                offset = 0L
            } else if (code == HttpURLConnection.HTTP_PARTIAL) {
                val contentRange = conn.getHeaderField("Content-Range")
                val start = contentRange?.substringAfter("bytes ", "")?.substringBefore('-')?.toLongOrNull()
                if (start != null && start != offset) {
                    throw AppError.Network("پاسخ سرور با ادامه دانلود هم‌خوان نیست.")
                }
            } else if (code == 416 && offset == expected) {
                verify(spec, part, target, expected, offset, listener)
                return
            } else if (code !in 200..299) {
                throw AppError.Network("سرور دانلود پاسخ نامعتبر داد (کد $code).")
            }

            if (cancelRequested) {
                post { listener.onCancelled() }
                return
            }

            val buffer = ByteArray(1 shl 16)
            var downloaded = offset
            var lastTick = System.currentTimeMillis()
            var lastBytes = downloaded
            var speed = 0L
            var lastPosted = 0L

            java.io.RandomAccessFile(part, "rw").use { out ->
                out.seek(offset)
                conn.inputStream.use { input ->
                    while (true) {
                        if (cancelRequested) {
                            post { listener.onCancelled() }
                            return
                        }
                        val read = input.read(buffer)
                        if (read < 0) break
                        out.write(buffer, 0, read)
                        downloaded += read

                        val now = System.currentTimeMillis()
                        if (now - lastTick >= 700) {
                            speed = ((downloaded - lastBytes) * 1000L) / (now - lastTick).coerceAtLeast(1)
                            lastTick = now
                            lastBytes = downloaded
                            val eta = if (speed > 0 && expected > downloaded) {
                                (expected - downloaded) / speed
                            } else {
                                null
                            }
                            if (downloaded - lastPosted > 256 * 1024 || downloaded == expected) {
                                lastPosted = downloaded
                                val snapshot = Progress(downloaded, expected, speed, eta, offset > 0)
                                post { listener.onProgress(snapshot) }
                            }
                        }
                    }
                }
            }

            if (downloaded < expected) {
                throw AppError.Network(
                    "دانلود ناقص ماند (" + Space.human(downloaded) + " از " + Space.human(expected) + ")."
                )
            }

            val finalProgress = Progress(downloaded, expected, 0, 0, offset > 0)
            post { listener.onProgress(finalProgress) }
            verify(spec, part, target, expected, downloaded, listener)
        } catch (e: AppError) {
            post { listener.onFailed(e) }
        } catch (e: Exception) {
            if (cancelRequested) {
                post { listener.onCancelled() }
            } else {
                post {
                    listener.onFailed(
                        AppError.Network("دانلود ناموفق بود. اتصال اینترنت را بررسی کنید.", e)
                    )
                }
            }
        } finally {
            active = false
            connection = null
        }
    }

    private fun verify(
        spec: DistroSpec,
        part: File,
        target: File,
        expected: Long,
        downloaded: Long,
        listener: Listener
    ) {
        if (!part.exists()) {
            throw AppError.Integrity("فایل دانلود‌شده پیدا نشد.")
        }
        if (part.length() != expected) {
            throw AppError.Integrity(
                "حجم فایل دانلود‌شده با فهرست هم‌خوان نیست (" +
                    Space.human(part.length()) + " به جای " + Space.human(expected) + ")."
            )
        }
        post { listener.onProgress(Progress(downloaded, expected, 0, 0, false)) }
        val digest = Sha256.of(part)
        if (!digest.equals(spec.rootfs.sha256, ignoreCase = true)) {
            part.delete()
            throw AppError.Integrity("بررسی SHA256 ناموفق بود؛ فایل ناقص یا خراب است. دانلود دوباره لازم است.")
        }
        target.delete()
        if (!part.renameTo(target)) {
            part.copyTo(target, overwrite = true)
            part.delete()
        }
        AppLog.i(TAG, "verified ${target.name} size=${target.length()} sha256=$digest")
        post { listener.onVerified(target) }
    }

    companion object {
        private const val TAG = "DownloadManager"
        private const val USER_AGENT = "LinuxDistroManager/1.0 (Android)"
        private const val MIN_HEADROOM = 150L * 1024 * 1024
    }
}
