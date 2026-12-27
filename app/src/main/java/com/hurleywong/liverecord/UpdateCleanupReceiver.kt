package com.hurleywong.liverecord

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Deletes cached update APKs immediately after Android finishes replacing this package. */
class UpdateCleanupReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            AppUpdates.cleanupStaleFiles(context.cacheDir)
        }
    }
}
