package com.prism.downloadmanager

import android.app.Application
import com.prism.downloadmanager.data.DownloadManagerController
import com.prism.downloadmanager.service.DownloadService

class PrismApp : Application() {

    lateinit var controller: DownloadManagerController
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        DownloadService.createChannels(this)
        controller = DownloadManagerController(this)
    }

    companion object {
        lateinit var instance: PrismApp
            private set
    }
}
