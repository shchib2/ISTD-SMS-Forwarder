package com.istd.smsforwarder

import android.app.Application
import com.istd.smsforwarder.util.NotificationHelper

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        NotificationHelper.createChannel(this)
    }
}
