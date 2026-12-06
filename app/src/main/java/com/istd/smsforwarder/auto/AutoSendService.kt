package com.istd.smsforwarder.auto

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.content.ContextCompat
import com.istd.smsforwarder.R
import com.istd.smsforwarder.data.AppDatabase
import com.istd.smsforwarder.data.AutoStatus
import com.istd.smsforwarder.data.SmsMessageEntity
import com.istd.smsforwarder.util.AppPrefs
import com.istd.smsforwarder.util.NotificationHelper
import com.istd.smsforwarder.util.ShareHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Accessibility service that, for each pending ISTD message:
 *  1. wakes the screen and dismisses the lock screen (WakeActivity) — a PIN/pattern
 *     lock still needs the user, then sending continues right after unlocking;
 *  2. opens WhatsApp's standard share screen with the exact SMS text;
 *  3. taps the configured group (searching for it if needed) and taps Send;
 *  4. goes back to the home screen and re-locks the phone if it was locked.
 * Only WhatsApp windows are inspected. Nothing is sent anywhere else.
 */
class AutoSendService : AccessibilityService() {

    private enum class Step { IDLE, WAIT_UNLOCK, OPENING, PICK_CHAT, PRESS_SEND, VERIFY }

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val dao by lazy { AppDatabase.get(this).smsDao() }

    private var step = Step.IDLE
    private var current: SmsMessageEntity? = null
    private var groupName = ""
    private var jobStartedAt = 0L
    private var stepStartedAt = 0L
    private var searchClicked = false
    private var searchTyped = false
    private var sendClicks = 0
    private var chatTaps = 0
    private var lastChatTapAt = 0L
    private var wasLocked = false

    private val unlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (step == Step.WAIT_UNLOCK) onUnlockResult(true) else processQueue()
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            advance()
            if (step == Step.PICK_CHAT || step == Step.PRESS_SEND || step == Step.VERIFY) {
                main.postDelayed(this, TICK_MS)
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        ContextCompat.registerReceiver(
            this, unlockReceiver, IntentFilter(Intent.ACTION_USER_PRESENT),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        main.postDelayed({ processQueue() }, 2000)
    }

    override fun onDestroy() {
        instance = null
        try { unregisterReceiver(unlockReceiver) } catch (_: Exception) { }
        main.removeCallbacksAndMessages(null)
        scope.cancel()
        super.onDestroy()
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (step == Step.PICK_CHAT || step == Step.PRESS_SEND || step == Step.VERIFY) advance()
    }

    /** Starts the next pending message if nothing is running. Main thread only. */
    fun processQueue() {
        val now = System.currentTimeMillis()
        if (step != Step.IDLE) {
            if (now - jobStartedAt < JOB_TIMEOUT_MS) return
            if (step == Step.WAIT_UNLOCK) reset() // still pending; retried on next unlock
            else { finish(false); return }
        }
        val prefs = AppPrefs(this)
        if (!prefs.autoSendEnabled || prefs.targetGroupName.isBlank()) return
        scope.launch {
            if (step != Step.IDLE) return@launch
            val next = withContext(Dispatchers.IO) { dao.nextPendingAuto() } ?: return@launch
            if (step != Step.IDLE) return@launch
            start(next, prefs.targetGroupName)
        }
    }

    private fun start(msg: SmsMessageEntity, group: String) {
        current = msg
        groupName = group.trim()
        jobStartedAt = System.currentTimeMillis()
        stepStartedAt = jobStartedAt
        searchClicked = false
        searchTyped = false
        sendClicks = 0
        chatTaps = 0
        lastChatTapAt = 0L
        val km = getSystemService(KeyguardManager::class.java)
        val pm = getSystemService(PowerManager::class.java)
        wasLocked = km.isKeyguardLocked || !pm.isInteractive
        if (wasLocked) {
            step = Step.WAIT_UNLOCK
            wakeScreen()
            var launched = false
            try {
                startActivity(
                    Intent(this, WakeActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                )
                launched = true
            } catch (t: Throwable) {
                Log.e(TAG, "Direct WakeActivity launch failed", t)
            }
            // Backup path that Android always allows over the lock screen.
            NotificationHelper.showWakeFullScreen(this)
            if (!launched) Log.w(TAG, "Relying on full-screen notification to wake")
        } else {
            step = Step.OPENING
            openWhatsApp()
        }
    }

    /** Called by WakeActivity (or the unlock broadcast). */
    fun onUnlockResult(unlocked: Boolean) {
        if (step != Step.WAIT_UNLOCK) return
        NotificationHelper.cancelWakeFullScreen(this)
        if (!unlocked) writeDiagnostics("lock screen not dismissed (PIN/pattern lock needs the user)")
        if (!unlocked) { reset(); return } // message stays pending until the next unlock
        step = Step.OPENING
        main.postDelayed({ openWhatsApp() }, 700)
    }

    private fun openWhatsApp() {
        val msg = current ?: run { reset(); return }
        val intent = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, msg.body)
            .setPackage(ShareHelper.WHATSAPP_PACKAGE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            startActivity(intent)
        } catch (t: Throwable) {
            Log.e(TAG, "Cannot open WhatsApp", t)
            finish(false)
            return
        }
        step = Step.PICK_CHAT
        stepStartedAt = System.currentTimeMillis()
        main.removeCallbacks(tick)
        main.postDelayed(tick, TICK_MS)
    }

    private fun advance() {
        if (step != Step.PICK_CHAT && step != Step.PRESS_SEND && step != Step.VERIFY) return
        val now = System.currentTimeMillis()
        if (now - jobStartedAt > JOB_TIMEOUT_MS) { finish(false); return }
        val root = rootInActiveWindow ?: return
        if (root.packageName?.toString() != ShareHelper.WHATSAPP_PACKAGE) return

        when (step) {
            Step.PICK_CHAT -> {
                val chat = findChat(root)
                if (chat != null) {
                    // Selected when ticked, or when WhatsApp's Send button appeared after our tap.
                    if (chat.isChecked || (chatTaps > 0 && findSendButton(root) != null)) {
                        step = Step.PRESS_SEND; stepStartedAt = now; return
                    }
                    if (now - lastChatTapAt < 1500) return // wait for the tap to take effect
                    // WhatsApp's picker rows are not "clickable" for accessibility, so tap them like a finger.
                    if (chatTaps < 3 && (tap(chat) || clickNode(chat))) {
                        chatTaps++; lastChatTapAt = now
                    }
                    return
                }
                if (now - stepStartedAt < 1500) return
                if (!searchClicked) {
                    val search = findSearchButton(root)
                    if (search != null && clickNode(search)) { searchClicked = true; stepStartedAt = now }
                    return
                }
                if (!searchTyped) {
                    val field = findEditable(root) ?: return
                    val args = Bundle().apply {
                        putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, groupName)
                    }
                    if (field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                        searchTyped = true; stepStartedAt = now
                    }
                }
            }
            Step.PRESS_SEND -> {
                if (now - stepStartedAt < 700) return
                val send = findSendButton(root) ?: return
                if (press(send, root)) { sendClicks++; step = Step.VERIFY; stepStartedAt = now }
            }
            Step.VERIFY -> {
                // Give WhatsApp time to leave the picker before judging the result.
                if (now - stepStartedAt < 2500) return
                if (isPicker(root)) {
                    // Still on the picker with the group ticked: the tap did not register.
                    if (findChat(root)?.isChecked == true && sendClicks < 2) {
                        val send = findSendButton(root)
                        if (send != null && press(send, root)) { sendClicks++; stepStartedAt = now }
                        return
                    }
                    finish(false); return
                }
                // In the chat: only press Send if our text is still waiting in the box.
                // An empty box means the message was sent; the button there is the
                // voice-note microphone, so nothing is ever pressed in that case.
                val entry = findById(root, "com.whatsapp:id/entry")
                val remaining = if (entry == null || entry.isShowingHintText) "" else entry.text?.toString().orEmpty()
                if (remaining.isNotBlank() && sendClicks < 3) {
                    val send = findSendButton(root)
                    if (send != null && press(send, root)) { sendClicks++; stepStartedAt = now }
                    return
                }
                finish(true)
            }
            else -> Unit
        }
    }

    private fun finish(success: Boolean) {
        main.removeCallbacks(tick)
        if (!success) writeDiagnostics("failed at step $step")
        val msg = current
        val group = groupName
        val relock = wasLocked
        reset()
        if (msg != null) {
            scope.launch {
                withContext(Dispatchers.IO) {
                    dao.setAutoStatus(
                        msg.id, if (success) AutoStatus.SENT else AutoStatus.FAILED, System.currentTimeMillis()
                    )
                }
                if (success) {
                    NotificationHelper.showAutoSent(this@AutoSendService, msg.id, group)
                } else {
                    NotificationHelper.showNewMessage(
                        this@AutoSendService, msg.id, msg.body, getString(R.string.notif_auto_failed)
                    )
                }
            }
        }
        performGlobalAction(GLOBAL_ACTION_HOME)
        if (relock && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            main.postDelayed({ performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) }, 900)
        }
        main.postDelayed({ processQueue() }, 3000)
    }

    private fun reset() {
        step = Step.IDLE
        current = null
        wasLocked = false
        NotificationHelper.cancelWakeFullScreen(this)
        releaseWake()
    }

    private var wakeLock: PowerManager.WakeLock? = null

    /** Physically turns the screen on for up to 45 s while sending. */
    @Suppress("DEPRECATION")
    private fun wakeScreen() {
        try {
            releaseWake()
            val pm = getSystemService(PowerManager::class.java)
            wakeLock = pm.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or
                    PowerManager.ON_AFTER_RELEASE,
                "istd:autosend"
            ).apply { acquire(45_000L) }
        } catch (t: Throwable) {
            Log.e(TAG, "wake lock failed", t)
        }
    }

    private fun releaseWake() {
        try { wakeLock?.takeIf { it.isHeld }?.release() } catch (_: Throwable) { }
        wakeLock = null
    }

    // ---- Node helpers -------------------------------------------------------

    /** Finds the group row: tolerant to invisible bidi characters, spacing and case. */
    private fun findChat(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val candidates = mutableListOf<AccessibilityNodeInfo>()
        walk(root) { n ->
            if (!n.isEditable && n.isVisibleToUser &&
                (TextMatch.isChatLabel(n.text, groupName) || TextMatch.isChatLabel(n.contentDescription, groupName))
            ) candidates.add(n)
            false
        }
        // Prefer an exact label (e.g. desc "SMS") over "SMS, …", then picker rows.
        val target = TextMatch.normalize(groupName)
        return candidates.firstOrNull {
            TextMatch.normalize(it.contentDescription) == target || TextMatch.normalize(it.text) == target
        } ?: candidates.firstOrNull { it.viewIdResourceName?.contains("contactpicker_row") == true }
            ?: candidates.firstOrNull()
    }

    /**
     * The Send button, recognised ONLY by its label ("إرسال"/"Send"), never by view id:
     * in the chat screen the same id belongs to the voice-note microphone.
     */
    private fun findSendButton(root: AccessibilityNodeInfo): AccessibilityNodeInfo? =
        walk(root) { n ->
            n.isVisibleToUser && !n.isEditable &&
                n.viewIdResourceName?.contains("contactpicker_row") != true &&
                TextMatch.isSendLabel(n.contentDescription)
        }

    /** True while WhatsApp's "Send to…" chat picker is on screen. */
    private fun isPicker(root: AccessibilityNodeInfo): Boolean =
        findById(root, "com.whatsapp:id/contactpicker_row_container") != null

    private fun findSearchButton(root: AccessibilityNodeInfo): AccessibilityNodeInfo? =
        SEARCH_IDS.firstNotNullOfOrNull { findById(root, it) }
            ?: findByDescription(root, listOf("Search", "بحث"))

    private fun findById(root: AccessibilityNodeInfo, id: String): AccessibilityNodeInfo? =
        root.findAccessibilityNodeInfosByViewId(id).firstOrNull { it.isVisibleToUser }

    private fun findByDescription(root: AccessibilityNodeInfo, labels: List<String>): AccessibilityNodeInfo? =
        walk(root) { n ->
            n.isVisibleToUser && !n.isEditable &&
                n.viewIdResourceName?.contains("contactpicker_row") != true && // never a chat row
                TextMatch.containsAny(n.contentDescription, labels)
        }

    /** Writes what the service saw on screen, so a failure can be diagnosed. */
    private fun writeDiagnostics(reason: String) {
        try {
            val root = rootInActiveWindow
            val sb = StringBuilder()
            sb.append("ISTD auto-send diagnostics\n")
            sb.append("time=").append(java.util.Date()).append('\n')
            sb.append("reason=").append(reason).append('\n')
            sb.append("group=[").append(groupName).append("] normalized=[")
                .append(TextMatch.normalize(groupName)).append("]\n")
            sb.append("chatTaps=").append(chatTaps).append(' ')
            sb.append("searchClicked=").append(searchClicked).append(" searchTyped=").append(searchTyped)
                .append(" sendClicks=").append(sendClicks).append('\n')
            sb.append("window=").append(root?.packageName).append('\n')
            if (root != null) {
                var lines = 0
                walk(root) { n ->
                    val id = n.viewIdResourceName?.substringAfter(":id/")
                    val t = n.text?.toString()?.take(60)
                    val d = n.contentDescription?.toString()?.take(60)
                    if (n.isVisibleToUser && (id != null || !t.isNullOrBlank() || !d.isNullOrBlank()) && lines < 200) {
                        sb.append("- ").append(n.className?.toString()?.substringAfterLast('.'))
                            .append(" id=").append(id)
                            .append(" text=").append(t)
                            .append(" desc=").append(d)
                            .append(if (n.isClickable) " [click]" else "")
                            .append(if (n.isEditable) " [edit]" else "")
                            .append(if (n.isChecked) " [checked]" else "")
                            .append('\n')
                        lines++
                    }
                    false
                }
            }
            java.io.File(filesDir, DIAG_FILE).writeText(sb.toString())
            Log.w(TAG, sb.toString())
        } catch (t: Throwable) {
            Log.e(TAG, "diagnostics failed", t)
        }
    }

    private fun findEditable(root: AccessibilityNodeInfo): AccessibilityNodeInfo? =
        walk(root) { it.isEditable && it.isVisibleToUser }

    private fun walk(root: AccessibilityNodeInfo, match: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < 3000) {
            val n = queue.removeFirst()
            visited++
            if (match(n)) return n
            for (i in 0 until n.childCount) n.getChild(i)?.let { queue.add(it) }
        }
        return null
    }

    /**
     * Presses a Send button. Uses an accessibility click on the button itself; a finger-like
     * tap is used only on the chat picker, never in the chat screen (where the microphone sits).
     */
    private fun press(node: AccessibilityNodeInfo, root: AccessibilityNodeInfo): Boolean {
        if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        val parent = node.parent
        if (parent != null && parent.isClickable && TextMatch.isSendLabel(node.contentDescription) &&
            parent.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        ) return true
        return isPicker(root) && tap(node)
    }

    /** Taps the centre of [node] on screen, exactly like a finger would. */
    private fun tap(node: AccessibilityNodeInfo): Boolean {
        val r = Rect()
        node.getBoundsInScreen(r)
        if (r.isEmpty) return false
        val path = Path().apply { moveTo(r.exactCenterX(), r.exactCenterY()) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 80))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    private fun clickNode(node: AccessibilityNodeInfo): Boolean {
        var n: AccessibilityNodeInfo? = node
        while (n != null && !n.isClickable) n = n.parent
        return n?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
    }

    companion object {
        private const val TAG = "IstdAutoSend"
        private const val TICK_MS = 700L
        private const val JOB_TIMEOUT_MS = 40_000L
        private val SEARCH_IDS = listOf(
            "com.whatsapp:id/menuitem_search", "com.whatsapp:id/search_button", "com.whatsapp:id/search"
        )
        const val DIAG_FILE = "autosend_diagnostics.txt"

        @Volatile
        var instance: AutoSendService? = null
            private set

        fun isRunning() = instance != null

        /** Safe to call from any thread. */
        fun trigger() {
            Handler(Looper.getMainLooper()).post { instance?.processQueue() }
        }

        fun isEnabledInSettings(context: Context): Boolean {
            val enabled = Settings.Secure.getString(
                context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val me = ComponentName(context, AutoSendService::class.java)
            return enabled.split(':').any { ComponentName.unflattenFromString(it) == me }
        }
    }
}
