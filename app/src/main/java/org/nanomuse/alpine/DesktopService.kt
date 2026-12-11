
package org.nanomuse.alpine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.res.AssetManager
import android.os.Build
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.WindowManager
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Boots the bundled Alpine rootfs with proot and serves the XFCE session over
 * noVNC on 127.0.0.1:6080. Runs as a foreground service so Android does not
 * freeze the X server while the screen is off.
 */
class DesktopService : Service() {

    companion object {
        const val ACTION_START = "org.nanomuse.alpine.START"
        const val ACTION_STOP = "org.nanomuse.alpine.STOP"
        const val WEB_PORT = 6080
        const val CHANNEL_ID = "desktop"
        const val NOTIF_ID = 42

        const val VNC_URL =
            "http://127.0.0.1:$WEB_PORT/vnc.html?autoconnect=1&resize=scale&reconnect=1" +
                "&path=websockify&quality=6&compression=2"

        fun statusFile(c: Context) = File(c.filesDir, "status.txt")

        fun readStatus(c: Context): String =
            try {
                statusFile(c).readText()
            } catch (_: Exception) {
                ""
            }
    }

    @Volatile
    private var worker: Thread? = null

    @Volatile
    private var proot: Process? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {
        if (intent?.action == ACTION_STOP) {
            stopDesktop()
            stopSelf()
            return START_NOT_STICKY
        }

        pushForeground(getString(R.string.notif_title))

        if (worker?.isAlive != true) {
            worker = Thread(
                { bootstrap() },
                "desktop-bootstrap"
            ).also {
                it.start()
            }
        }

        return START_STICKY
    }

    override fun onDestroy() {
        stopDesktop()
        super.onDestroy()
    }

    // --------------------------------------------------------------- bootstrap

    private fun bootstrap() {
        val files = filesDir
        val logDir = File(files, "log").apply { mkdirs() }
        val rootfs = File(files, "rootfs")
        val libDir = File(files, "toolchain/lib").apply { mkdirs() }
        val tmpDir = File(files, "tmp").apply { mkdirs() }

        try {
            setStatus("PROGRESS|آماده‌سازی…")

            copyAsset(
                "toolchain/lib/libtalloc.so.2",
                File(libDir, "libtalloc.so.2")
            )

            copyAsset(
                "toolchain/lib/libandroid-shmem.so",
                File(libDir, "libandroid-shmem.so")
            )

            val marker = File(rootfs, ".installed")

            if (!marker.exists()) {
                setStatus("PROGRESS|نصب لینوکس (بار اول، ۲ تا ۳ دقیقه)…")

                rootfs.mkdirs()

                assets.open(
                    "rootfs.tar.gz",
                    AssetManager.ACCESS_STREAMING
                ).use { input ->
                    TarGz.extract(input, rootfs) { n, last ->
                        setStatus("PROGRESS|نصب لینوکس… $n فایل — $last")
                    }
                }

                marker.writeText("ok")
            }

            val native = applicationInfo.nativeLibraryDir
            val prootBin = File(native, "libproot.so")
            val loader = File(native, "libproot-loader.so")

            if (!prootBin.exists() || !loader.exists()) {
                setStatus(
                    "ERROR|باینری proot داخل APK پیدا نشد (بخش jniLibs خالی ساخته شده)."
                )
                return
            }

            val metrics = DisplayMetrics()

            @Suppress("DEPRECATION")
            (
                getSystemService(WINDOW_SERVICE) as WindowManager
            ).defaultDisplay.getRealMetrics(metrics)

            val geom = if (metrics.widthPixels > 200) {
                "${metrics.widthPixels}x${metrics.heightPixels}"
            } else {
                "720x1520"
            }

            val dpi = if (metrics.densityDpi > 100) {
                metrics.densityDpi.toString()
            } else {
                "108"
            }

            val cmd = mutableListOf<String>()

            cmd += prootBin.absolutePath
            cmd += "--link2symlink"
            cmd += "-0"
            cmd += "-r"
            cmd += rootfs.absolutePath

            cmd += "-b"
            cmd += "/dev"

            cmd += "-b"
            cmd += "/proc"

            cmd += "-b"
            cmd += "/sys"

            val shared = File("/storage/emulated/0")

            if (shared.canRead()) {
                cmd += "-b"
                cmd += "${shared.absolutePath}:/sdcard"
            }

            cmd += "-w"
            cmd += "/root"

            cmd += "/usr/bin/env"
            cmd += "-i"
            cmd += "HOME=/root"
            cmd += "TERM=xterm-256color"
            cmd += "LANG=fa_IR.UTF-8"
            cmd += "PATH=/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin"
            cmd += "DESKTOP_GEOMETRY=$geom"
            cmd += "DESKTOP_DPI=$dpi"
            cmd += "DESKTOP_WEB_PORT=$WEB_PORT"
            cmd += "TMPDIR=/tmp"

            cmd += "/bin/sh"
            cmd += "-c"
            cmd += "/usr/local/bin/start-desktop; echo '[desktop exited]'; while :; do sleep 3600; done"

            setStatus("PROGRESS|اجرای دسکتاپ…")

            val pb = ProcessBuilder(cmd)
            val env = pb.environment()

            env.clear()
            env["PROOT_LOADER"] = loader.absolutePath
            env["PROOT_TMP_DIR"] = tmpDir.absolutePath
            env["LD_LIBRARY_PATH"] = libDir.absolutePath
            env["HOME"] = files.absolutePath
            env["PATH"] = "/system/bin:/system/xbin"

            System.getenv("ANDROID_ROOT")?.let {
                env["ANDROID_ROOT"] = it
            }

            pb.redirectErrorStream(true)

            pb.redirectOutput(
                ProcessBuilder.Redirect.appendTo(
                    File(logDir, "desktop.log")
                )
            )

            proot = pb.start()

            var up = false

            for (i in 0 until 300) {
                if (proot?.isAlive != true) {
                    break
                }

                if (probe()) {
                    up = true
                    break
                }

                Thread.sleep(500)
            }

            if (up) {
                setStatus("READY|$VNC_URL")
                notifyReady()
            } else {
                val tail = tailOf(
                    File(logDir, "desktop.log"),
                    8
                )

                setStatus("ERROR|دسکتاپ بالا نیامد.\n$tail")
            }

        } catch (e: Exception) {
            setStatus("ERROR|${e.javaClass.simpleName}: ${e.message}")

            val tail = tailOf(
                File(logDir, "desktop.log"),
                6
            )

            if (tail.isNotBlank()) {
                setStatus("ERROR|${e.message}\n$tail")
            }
        }
    }

    // ------------------------------------------------------------------- probe

    private fun probe(): Boolean = try {
        val c = URL(
            "http://127.0.0.1:$WEB_PORT/vnc.html"
        ).openConnection() as HttpURLConnection

        c.connectTimeout = 800
        c.readTimeout = 800
        c.requestMethod = "GET"

        val code = c.responseCode
        c.disconnect()

        code == 200

    } catch (_: Exception) {
        false
    }

    // --------------------------------------------------------------- stop proot

    private fun stopDesktop() {
        val process = proot

        // Clear the reference before terminating the process.
        proot = null

        if (process == null) {
            return
        }

        try {
            // Android API 26+
            // Avoid Process.pid(), which requires a much newer API.
            process.destroyForcibly()

        } catch (_: Exception) {
            try {
                process.destroy()
            } catch (_: Exception) {
                // Ignore cleanup errors.
            }
        }
    }

    // ------------------------------------------------------------------ helpers

    private fun copyAsset(name: String, out: File) {
        if (out.exists() && out.length() > 0) {
            return
        }

        out.parentFile?.mkdirs()

        assets.open(name).use { inp ->
            out.outputStream().use { os ->
                inp.copyTo(os, 1 shl 16)
            }
        }
    }

    private fun setStatus(line: String) {
        try {
            statusFile(this).writeText(line)
        } catch (_: Exception) {
            // Ignore status file errors.
        }

        try {
            val manager =
                getSystemService(NOTIFICATION_SERVICE) as NotificationManager

            manager.notify(
                NOTIF_ID,
                buildNotification(line.substringAfter('|').take(90))
            )

        } catch (_: Exception) {
            // Ignore notification update errors.
        }
    }

    private fun tailOf(f: File, lines: Int): String = try {
        f.readLines()
            .takeLast(lines)
            .joinToString("\n")
    } catch (_: Exception) {
        ""
    }

    // --------------------------------------------------------- notifications

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.channel_name),
                NotificationManager.IMPORTANCE_LOW
            )

            ch.description = "Alpine XFCE desktop session"

            (
                getSystemService(NOTIFICATION_SERVICE)
                    as NotificationManager
            ).createNotificationChannel(ch)
        }
    }

    private fun buildNotification(text: String): Notification {
        val stop = Intent(
            this,
            DesktopService::class.java
        ).setAction(ACTION_STOP)

        val stopPi = PendingIntent.getService(
            this,
            1,
            stop,
            if (Build.VERSION.SDK_INT >= 23) {
                PendingIntent.FLAG_IMMUTABLE or
                    PendingIntent.FLAG_UPDATE_CURRENT
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
        )

        val open = Intent(this, MainActivity::class.java)

        val openPi = PendingIntent.getActivity(
            this,
            2,
            open,
            if (Build.VERSION.SDK_INT >= 23) {
                PendingIntent.FLAG_IMMUTABLE or
                    PendingIntent.FLAG_UPDATE_CURRENT
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
        )

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        return builder
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_menu_manage)
            .setContentIntent(openPi)
            .setOngoing(true)
            .addAction(
                Notification.Action.Builder(
                    null,
                    "Stop",
                    stopPi
                ).build()
            )
            .build()
    }

    private fun pushForeground(title: String) {
        startForeground(
            NOTIF_ID,
            buildNotification(title)
        )
    }

    private fun notifyReady() {
        setStatus("READY|$VNC_URL")
    }
}
