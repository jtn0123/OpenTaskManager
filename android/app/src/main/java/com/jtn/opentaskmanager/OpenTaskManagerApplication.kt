package com.jtn.opentaskmanager

import android.app.Application
import com.jtn.opentaskmanager.alerts.AlertNotifier

class OpenTaskManagerApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AlertNotifier.ensureChannels(this)
    }
}
