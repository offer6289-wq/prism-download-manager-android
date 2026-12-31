package com.prism.downloadmanager.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.prism.downloadmanager.PrismApp

class DownloadActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val controller = PrismApp.instance.controller
        when (intent.action) {
            ACTION_PAUSE_ALL -> controller.pauseAll()
            ACTION_RESUME_ALL -> controller.resumeAll()
        }
    }

    companion object {
        const val ACTION_PAUSE_ALL = "com.prism.downloadmanager.ACTION_PAUSE_ALL"
        const val ACTION_RESUME_ALL = "com.prism.downloadmanager.ACTION_RESUME_ALL"
    }
}

class ScheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val controller = PrismApp.instance.controller
        val queueId = intent.getStringExtra("queue_id") ?: "main"
        val wifiOnly = intent.getBooleanExtra("wifi_only", false)
        if (wifiOnly && !controller.isOnWifi()) return
        controller.startQueue(queueId)
    }

    companion object {
        const val ACTION_START_QUEUE = "com.prism.downloadmanager.ACTION_START_QUEUE"
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            PrismApp.instance.controller.restoreAllSchedules()
        }
    }
}
