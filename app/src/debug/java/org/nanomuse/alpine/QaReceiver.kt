package org.nanomuse.alpine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.nanomuse.alpine.distro.DistroManager
import org.nanomuse.alpine.ui.DesktopActivity

/**
 * Debug-only QA bridge. It is compiled into debug APKs exclusively (src/debug)
 * and never into a release build. It exists so an automated test harness can
 * exercise install/start flows on a device where ADB input injection is blocked
 * by the OEM.
 */
class QaReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val manager = DistroManager.get(context)
        val id = intent.getStringExtra("distro") ?: manager.primaryDistro().id
        when (intent.action) {
            ACTION_SETUP -> manager.setup(id)
            ACTION_START -> {
                if (manager.startDesktop(id)) DesktopActivity.open(context, id)
            }
            ACTION_STOP -> manager.stopDesktop()
            ACTION_OPEN -> DesktopActivity.open(context, id)
        }
    }

    companion object {
        const val ACTION_SETUP = "org.nanomuse.alpine.QA_SETUP"
        const val ACTION_START = "org.nanomuse.alpine.QA_START"
        const val ACTION_STOP = "org.nanomuse.alpine.QA_STOP"
        const val ACTION_OPEN = "org.nanomuse.alpine.QA_OPEN"
    }
}
