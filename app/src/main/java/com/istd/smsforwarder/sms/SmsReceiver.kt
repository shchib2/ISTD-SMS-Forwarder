package com.istd.smsforwarder.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.util.Log
import com.istd.smsforwarder.auto.AutoSendService
import com.istd.smsforwarder.data.AppDatabase
import com.istd.smsforwarder.data.AutoStatus
import com.istd.smsforwarder.data.SmsMessageEntity
import com.istd.smsforwarder.util.AppPrefs
import com.istd.smsforwarder.util.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Manifest-registered receiver. SMS_RECEIVED is exempt from Android's implicit
 * broadcast limits, so the system starts the app process for each incoming SMS
 * (screen off, app closed, Doze) — no foreground service needed.
 * It only reads the broadcast; it never deletes or blocks the SMS in the
 * phone's Messages app.
 */
class SmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        if (!AppPrefs(context).monitoringEnabled) return

        val parts: List<RawSmsPart> = try {
            Telephony.Sms.Intents.getMessagesFromIntent(intent)
                ?.filterNotNull()
                ?.map {
                    RawSmsPart(
                        sender = it.displayOriginatingAddress ?: it.originatingAddress,
                        body = it.displayMessageBody ?: it.messageBody,
                        timestampMillis = it.timestampMillis
                    )
                }
                .orEmpty()
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to parse incoming SMS", t)
            emptyList()
        }
        if (parts.isEmpty()) return

        val targets = SmsAssembler.assemble(parts).filter { SmsFilter.isTargetSender(it.sender) }
        if (targets.isEmpty()) return // Not from ISTD: ignored completely.

        val receivedAt = System.currentTimeMillis()
        val appContext = context.applicationContext
        val pending = goAsync() // keeps the process alive while we write to the DB

        scope.launch {
            try {
                val dao = AppDatabase.get(appContext).smsDao()
                for (sms in targets) {
                    val entity = SmsMessageEntity(
                        sender = sms.sender,
                        body = sms.body,
                        sentAt = sms.sentAt,
                        receivedAt = receivedAt,
                        dedupKey = SmsAssembler.dedupKey(sms)
                    )
                    val id = dao.insertAndTrim(entity, AppDatabase.MAX_MESSAGES)
                    if (id > 0) {
                        val prefs = AppPrefs(appContext)
                        if (prefs.autoSendEnabled && prefs.targetGroupName.isNotBlank() &&
                            AutoSendService.isRunning()
                        ) {
                            dao.setAutoStatus(id, AutoStatus.PENDING, null)
                            AutoSendService.trigger()
                        } else {
                            NotificationHelper.showNewMessage(appContext, id, sms.body)
                        }
                    } else {
                        Log.i(TAG, "Duplicate SMS ignored")
                    }
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Failed to store SMS", t)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val TAG = "IstdSmsReceiver"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
