package com.ironveil.arksms.sms

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.role.RoleManager
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.provider.Telephony
import android.util.Log
import androidx.core.app.NotificationCompat
import kotlin.concurrent.thread

/** Whether Ark SMS is the phone's default texting app right now (asked fresh each time). */
object DefaultSmsApp {
    fun isDefault(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 29) {
            context.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_SMS) == true
        } else {
            Telephony.Sms.getDefaultSmsPackage(context) == context.packageName
        }

    /** The subscription (SIM) a delivered text or picture message came in on, or -1. */
    fun subscriptionOf(intent: Intent): Int =
        intent.getIntExtra("android.telephony.extra.SUBSCRIPTION_INDEX", intent.getIntExtra("subscription", -1))
}

/**
 * Incoming texts while Ark SMS is the default texting app (plan §2: no incoming text is ever
 * lost). Android hands SMS_DELIVER to the default app only, so this saves each text into the
 * phone's message store as unread and shows a notification, like a texting app.
 */
class SmsDeliverReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_DELIVER_ACTION) return
        val pending = goAsync()
        val app = context.applicationContext
        thread(name = "ark-sms-deliver") {
            try {
                save(app, intent)
            } catch (e: Exception) {
                Log.e("ArkSMS", "Couldn't save an incoming text", e)
            } finally {
                pending.finish()
            }
        }
    }

    private fun save(context: Context, intent: Intent) {
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent)?.filterNotNull().orEmpty()
        if (parts.isEmpty()) return
        val first = parts.first()
        val address = first.displayOriginatingAddress ?: first.originatingAddress
        val body = parts.joinToString("") { it.displayMessageBody ?: it.messageBody ?: "" }
        val values = ContentValues().apply {
            put(Telephony.Sms.ADDRESS, address)
            put(Telephony.Sms.BODY, body)
            put(Telephony.Sms.DATE, System.currentTimeMillis())
            put(Telephony.Sms.DATE_SENT, first.timestampMillis)
            put(Telephony.Sms.PROTOCOL, first.protocolIdentifier)
            put(Telephony.Sms.READ, 0)
            put(Telephony.Sms.SEEN, 0)
            put(Telephony.Sms.REPLY_PATH_PRESENT, if (first.isReplyPathPresent) 1 else 0)
            first.pseudoSubject?.takeIf { it.isNotEmpty() }?.let { put(Telephony.Sms.SUBJECT, it) }
            first.serviceCenterAddress?.let { put(Telephony.Sms.SERVICE_CENTER, it) }
            DefaultSmsApp.subscriptionOf(intent).takeIf { it >= 0 }?.let { put(Telephony.Sms.SUBSCRIPTION_ID, it) }
        }
        context.contentResolver.insert(Telephony.Sms.Inbox.CONTENT_URI, values)
            ?: error("the message store refused the text")
        IncomingNotifier.notify(context, "Text from ${address ?: "unknown"}", body)
    }
}

/** Notifications for messages that arrive while Ark SMS is the default texting app. */
object IncomingNotifier {
    private const val CHANNEL_ID = "incoming"

    fun notify(context: Context, title: String, text: String) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Incoming messages", NotificationManager.IMPORTANCE_HIGH)
            )
        }
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
            PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE)
        }
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$text\n\nSaved to your messages. Switch back to your usual texting app to reply."))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        // Without the notification permission Android drops this quietly; the message is saved anyway
        manager.notify((System.nanoTime() and 0x7fffffff).toInt(), n)
    }
}

/**
 * "Reply with a text" from the call screen, which Android requires of a default texting app.
 * Ark SMS never sends a text, so this does nothing.
 */
class RespondViaMessageService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        stopSelf(startId)
        return START_NOT_STICKY
    }
}
