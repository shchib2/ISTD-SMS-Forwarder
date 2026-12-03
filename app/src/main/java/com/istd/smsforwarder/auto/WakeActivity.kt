package com.istd.smsforwarder.auto

import android.app.KeyguardManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity

/**
 * Invisible activity that turns the screen on and asks the system to dismiss the
 * lock screen. With "Swipe"/"None" lock it unlocks immediately; with a PIN/pattern/
 * fingerprint the user must unlock, then sending continues automatically.
 */
class WakeActivity : ComponentActivity() {

    private var requested = false
    private var reported = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onResume() {
        super.onResume()
        if (requested) return
        requested = true
        val km = getSystemService(KeyguardManager::class.java)
        if (!km.isKeyguardLocked) {
            report(true)
            return
        }
        km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() = report(true)
            override fun onDismissCancelled() = report(false)
            override fun onDismissError() = report(false)
        })
    }

    private fun report(unlocked: Boolean) {
        if (reported) return
        reported = true
        AutoSendService.instance?.onUnlockResult(unlocked)
        finish()
    }
}
