package com.istd.smsforwarder.util

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.istd.smsforwarder.R
import com.istd.smsforwarder.ui.ShareActivity

object NotificationHelper {
    const val CHANNEL_ID = "istd_sms_messages"

    private const val WAKE_CHANNEL_ID = "istd_autosend_wake"
    private const val WAKE_NOTIF_ID = 0x15D0

    /** Full-screen notification that opens WakeActivity over the lock screen. */
    @SuppressLint("MissingPermission") // checked by canPost()
    fun showWakeFullScreen(context: Context) {
        if (!canPost(context)) return
        val pi = PendingIntent.getActivity(
            context, WAKE_NOTIF_ID,
            Intent(context, com.istd.smsforwarder.auto.WakeActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(context, WAKE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_sms)
            .setContentTitle(context.getString(R.string.notif_title))
            .setContentText(context.getString(R.string.notif_auto_sending))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setFullScreenIntent(pi, true)
            .setSilent(true)
            .setAutoCancel(true)
            .setTimeoutAfter(45_000L)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(WAKE_NOTIF_ID, n)
        } catch (_: SecurityException) {
        }
    }

    fun cancelWakeFullScreen(context: Context) {
        NotificationManagerCompat.from(context).cancel(WAKE_NOTIF_ID)
    }

    fun createChannel(context: Context) {
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.channel_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.channel_desc)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(channel)
        nm.createNotificationChannel(
            NotificationChannel(
                WAKE_CHANNEL_ID,
                context.getString(R.string.channel_wake_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply { setSound(null, null); enableVibration(false) }
        )
    }

    fun canPost(context: Context): Boolean =
        PermissionUtils.hasNotificationPermission(context) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    fun notificationId(messageId: Long): Int = (messageId % Int.MAX_VALUE).toInt()

    /** One notification per stored message: the id is the DB row id, so it can never repeat. */
    @SuppressLint("MissingPermission") // checked by canPost()
    fun showNewMessage(context: Context, messageId: Long, body: String, hintOverride: String? = null) {
        if (!canPost(context)) return
        val prefs = AppPrefs(context)
        val notifId = notificationId(messageId)

        val shareIntent = Intent(context, ShareActivity::class.java)
            .putExtra(ShareActivity.EXTRA_MESSAGE_ID, messageId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pi = PendingIntent.getActivity(
            context, notifId, shareIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = context.getString(R.string.notif_title)
        val group = prefs.targetGroupName
        val hint = hintOverride
            ?: if (group.isNotEmpty()) context.getString(R.string.notif_tap_hint_group, group)
            else context.getString(R.string.notif_tap_hint)
        val text = if (prefs.showContentInNotification) body else hint

        val publicVersion = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_sms)
            .setContentTitle(title)
            .build()

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_sms)
            .setContentTitle(title)
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .setWhen(System.currentTimeMillis())
            .setShowWhen(true)
        if (prefs.showContentInNotification) {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText("$body\n\n$hint"))
        }

        try {
            NotificationManagerCompat.from(context).notify(notifId, builder.build())
        } catch (_: SecurityException) {
            // Permission revoked between the check and the call — ignore safely.
        }
    }

    /** Quiet confirmation after a successful automatic send. */
    @SuppressLint("MissingPermission") // checked by canPost()
    fun showAutoSent(context: Context, messageId: Long, group: String) {
        if (!canPost(context)) return
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_sms)
            .setContentTitle(context.getString(R.string.notif_title))
            .setContentText(context.getString(R.string.notif_auto_sent, group))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setSilent(true)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(notificationId(messageId), n)
        } catch (_: SecurityException) {
        }
    }

    fun cancel(context: Context, messageId: Long) {
        NotificationManagerCompat.from(context).cancel(notificationId(messageId))
    }
}
