package org.nanomuse.alpine.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.nanomuse.alpine.core.AppLog

/**
 * Handles the "stop" action of the session notification.
 *
 * A broadcast is used instead of a service intent because Android may refuse a
 * background service start; stopping the existing service is always allowed.
 */
class StopReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_STOP) return
        try {
            DesktopService.stop(context)
        } catch (e: Exception) {
            AppLog.w(TAG, "notification stop failed: ${e.message}")
        }
    }

    companion object {
        const val ACTION_STOP = "org.nanomuse.alpine.NOTIF_STOP"
        private const val TAG = "StopReceiver"
    }
}
