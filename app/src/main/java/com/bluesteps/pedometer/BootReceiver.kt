package com.bluesteps.pedometer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            val prefs = PrefsManager(context)
            prefs.lastSensorTotal = -1f
            StepCounterService.start(context)
            StepWidgetProvider.updateAllWidgets(context)
        }
    }
}
