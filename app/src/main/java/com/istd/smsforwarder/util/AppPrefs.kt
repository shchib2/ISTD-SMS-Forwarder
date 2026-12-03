package com.istd.smsforwarder.util

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.istd.smsforwarder.sms.SmsReceiver

class AppPrefs(context: Context) {
    private val sp = context.applicationContext
        .getSharedPreferences("istd_prefs", Context.MODE_PRIVATE)

    var monitoringEnabled: Boolean
        get() = sp.getBoolean(KEY_MONITORING, true)
        set(v) = sp.edit().putBoolean(KEY_MONITORING, v).apply()

    /** Off by default for privacy: the notification shows only the title. */
    var showContentInNotification: Boolean
        get() = sp.getBoolean(KEY_SHOW_CONTENT, false)
        set(v) = sp.edit().putBoolean(KEY_SHOW_CONTENT, v).apply()

    /** On: open WhatsApp's chat picker directly. Off: show the full Android share sheet. */
    var openWhatsAppDirectly: Boolean
        get() = sp.getBoolean(KEY_DIRECT_WA, true)
        set(v) = sp.edit().putBoolean(KEY_DIRECT_WA, v).apply()

    /** Exact WhatsApp group name. Used for automatic sending; never added to the message. */
    var targetGroupName: String
        get() = sp.getString(KEY_GROUP, "") ?: ""
        set(v) = sp.edit().putString(KEY_GROUP, v.trim()).apply()

    /** Send each ISTD message to [targetGroupName] automatically via the accessibility service. */
    var autoSendEnabled: Boolean
        get() = sp.getBoolean(KEY_AUTO_SEND, false)
        set(v) = sp.edit().putBoolean(KEY_AUTO_SEND, v).apply()

    companion object {
        private const val KEY_AUTO_SEND = "auto_send_enabled"
        private const val KEY_MONITORING = "monitoring_enabled"
        private const val KEY_SHOW_CONTENT = "show_content_in_notification"
        private const val KEY_DIRECT_WA = "open_whatsapp_directly"
        private const val KEY_GROUP = "target_group_name"
    }
}

object MonitoringState {
    fun isEnabled(context: Context) = AppPrefs(context).monitoringEnabled

    /**
     * Also enables/disables the receiver component itself, so when monitoring is
     * off the system does not even start the app for incoming SMS.
     */
    fun setEnabled(context: Context, enabled: Boolean) {
        AppPrefs(context).monitoringEnabled = enabled
        context.packageManager.setComponentEnabledSetting(
            ComponentName(context, SmsReceiver::class.java),
            if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP
        )
    }
}
