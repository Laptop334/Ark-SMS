package com.ironveil.arksms.mms

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Telephony
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import android.util.Log
import androidx.core.content.FileProvider
import com.ironveil.arksms.sms.DefaultSmsApp
import com.ironveil.arksms.sms.IncomingNotifier
import java.io.File
import kotlin.concurrent.thread

/**
 * Incoming picture messages while Ark SMS is the default texting app (plan §2: no incoming
 * message is ever lost).
 *
 * 1. Android hands the default app a WAP push with an M-Notification.ind ("a message is
 *    waiting at this address") — [MmsWapPushReceiver].
 * 2. Ark SMS asks Android to download it ([SmsManager.downloadMultimediaMessage]). The phone's
 *    own system does the download over the carrier's MMS connection, so Ark SMS still has no
 *    internet permission.
 * 3. [MmsDownloadedReceiver] gets the downloaded M-Retrieve.conf and [MmsStore] saves it, with
 *    its addresses and parts, into the phone's message store, then notifies. Android leaves
 *    saving to the default texting app, so if Ark SMS didn't, the message would be lost.
 *
 * If the download fails, the waiting-message notice itself is saved (as Android's own texting
 * app does before downloading), so there's a record of it.
 */
class MmsWapPushReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.WAP_PUSH_DELIVER_ACTION) return
        val data = intent.getByteArrayExtra("data") ?: return
        val sub = DefaultSmsApp.subscriptionOf(intent)
        val pending = goAsync()
        val app = context.applicationContext
        thread(name = "ark-mms-push") {
            try {
                handle(app, data, sub)
            } catch (e: Exception) {
                Log.e("ArkSMS", "Couldn't handle a picture message notice", e)
            } finally {
                pending.finish()
            }
        }
    }

    private fun handle(context: Context, data: ByteArray, sub: Int) {
        val pdu = runCatching { MmsPduParser.parse(data) }.getOrNull() ?: return
        // Delivery and read reports aren't messages; only "a message is waiting" needs handling
        if (pdu.messageType != MmsPdu.TYPE_NOTIFICATION_IND) return
        val location = pdu.contentLocation
        if (location.isNullOrBlank()) {
            MmsStore.saveNotification(context, pdu, sub)
            return
        }
        try {
            val dir = File(context.cacheDir, "mms").apply { mkdirs() }
            val file = File.createTempFile("download", ".pdu", dir)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.mmsfiles", file)
            val done = Intent(context, MmsDownloadedReceiver::class.java)
                .putExtra(MmsDownloadedReceiver.EXTRA_FILE, file.absolutePath)
                .putExtra(MmsDownloadedReceiver.EXTRA_NOTIFICATION, data)
                .putExtra(MmsDownloadedReceiver.EXTRA_SUB, sub)
            // Mutable: Android adds the download's result to this intent
            val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            val pi = PendingIntent.getBroadcast(context, file.name.hashCode(), done, flags or PendingIntent.FLAG_ONE_SHOT)
            smsManager(context, sub).downloadMultimediaMessage(context, location, uri, null, pi)
        } catch (e: Exception) {
            Log.e("ArkSMS", "Couldn't start a picture message download", e)
            MmsStore.saveNotification(context, pdu, sub)
        }
    }

    @Suppress("DEPRECATION")
    private fun smsManager(context: Context, sub: Int): SmsManager {
        val id = if (sub >= 0) sub else SubscriptionManager.getDefaultSmsSubscriptionId()
        return if (Build.VERSION.SDK_INT >= 31) {
            context.getSystemService(SmsManager::class.java).let { if (id >= 0) it.createForSubscriptionId(id) else it }
        } else {
            if (id >= 0) SmsManager.getSmsManagerForSubscriptionId(id) else SmsManager.getDefault()
        }
    }
}

/** Android's answer to a picture message download (see [MmsWapPushReceiver]). */
class MmsDownloadedReceiver : BroadcastReceiver() {
    companion object {
        const val EXTRA_FILE = "file"
        const val EXTRA_NOTIFICATION = "notification"
        const val EXTRA_SUB = "sub"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val ok = resultCode == Activity.RESULT_OK
        val pending = goAsync()
        val app = context.applicationContext
        thread(name = "ark-mms-save") {
            val file = intent.getStringExtra(EXTRA_FILE)?.let(::File)
            val sub = intent.getIntExtra(EXTRA_SUB, -1)
            val notice = intent.getByteArrayExtra(EXTRA_NOTIFICATION)?.let { runCatching { MmsPduParser.parse(it) }.getOrNull() }
            try {
                val retrieved = if (ok && file != null && file.length() > 0) {
                    runCatching { MmsPduParser.parse(file.readBytes()) }
                        .onFailure { Log.e("ArkSMS", "Couldn't read a downloaded picture message", it) }
                        .getOrNull()?.takeIf { it.messageType == MmsPdu.TYPE_RETRIEVE_CONF }
                } else null
                when {
                    retrieved != null -> MmsStore.saveRetrieved(app, retrieved, sub, notice)
                    notice != null -> MmsStore.saveNotification(app, notice, sub)
                }
            } catch (e: Exception) {
                Log.e("ArkSMS", "Couldn't save a picture message", e)
                notice?.let { runCatching { MmsStore.saveNotification(app, it, sub) } }
            } finally {
                file?.delete()
                pending.finish()
            }
        }
    }
}

/** Writes received picture messages into the phone's message store (`content://mms`). */
object MmsStore {
    private const val ADDR_FROM = 137
    private const val ADDR_TO = 151
    private const val ADDR_CC = 130
    private const val ADDR_BCC = 129

    /** Saves a downloaded message with its addresses and parts; returns its new address. */
    fun saveRetrieved(context: Context, pdu: MmsPdu, sub: Int, notice: MmsPdu?): Uri {
        val resolver = context.contentResolver
        val now = System.currentTimeMillis() / 1000
        val threadId = Telephony.Threads.getOrCreateThreadId(context, conversationMembers(context, pdu))
        val values = ContentValues().apply {
            put(Telephony.Mms.THREAD_ID, threadId)
            put(Telephony.Mms.MESSAGE_BOX, Telephony.Mms.MESSAGE_BOX_INBOX)
            put(Telephony.Mms.MESSAGE_TYPE, MmsPdu.TYPE_RETRIEVE_CONF)
            put(Telephony.Mms.DATE, pdu.date ?: now)
            put(Telephony.Mms.DATE_SENT, pdu.date ?: 0L)
            put(Telephony.Mms.READ, 0)
            put(Telephony.Mms.SEEN, 0)
            put(Telephony.Mms.MMS_VERSION, pdu.version ?: 0x12)
            pdu.messageId?.let { put(Telephony.Mms.MESSAGE_ID, it) }
            (pdu.transactionId ?: notice?.transactionId)?.let { put(Telephony.Mms.TRANSACTION_ID, it) }
            pdu.contentType?.let { put(Telephony.Mms.CONTENT_TYPE, it) }
            notice?.contentLocation?.let { put(Telephony.Mms.CONTENT_LOCATION, it) }
            pdu.subject?.let { put(Telephony.Mms.SUBJECT, it); put(Telephony.Mms.SUBJECT_CHARSET, pdu.subjectCharset ?: 106) }
            (pdu.messageClass ?: "personal").let { put(Telephony.Mms.MESSAGE_CLASS, it) }
            pdu.priority?.let { put(Telephony.Mms.PRIORITY, it) }
            put(Telephony.Mms.MESSAGE_SIZE, notice?.messageSize ?: pdu.parts.sumOf { it.data.size }.toLong())
            if (sub >= 0) put(Telephony.Mms.SUBSCRIPTION_ID, sub)
        }
        val uri = resolver.insert(Telephony.Mms.Inbox.CONTENT_URI, values)
            ?: error("the message store refused the picture message")
        val id = uri.lastPathSegment ?: error("no id for the picture message")

        writeAddresses(context, id, pdu)
        pdu.parts.forEachIndexed { i, part -> writePart(context, id, i, part) }

        val text = pdu.parts.filter { it.contentType == "text/plain" }.joinToString(" ") { it.text() }
        val what = if (pdu.parts.any { it.contentType.startsWith("image/") }) "Picture message" else "Message"
        IncomingNotifier.notify(context, "$what from ${pdu.from ?: "unknown"}", text.ifBlank { pdu.subject ?: "(picture)" })
        return uri
    }

    /** Saves the "message waiting" notice itself, when the message couldn't be downloaded. */
    fun saveNotification(context: Context, pdu: MmsPdu, sub: Int): Uri? {
        val now = System.currentTimeMillis() / 1000
        val members = setOfNotNull(pdu.from?.takeIf { it.isNotBlank() }).ifEmpty { setOf("unknown") }
        val threadId = Telephony.Threads.getOrCreateThreadId(context, members)
        val values = ContentValues().apply {
            put(Telephony.Mms.THREAD_ID, threadId)
            put(Telephony.Mms.MESSAGE_BOX, Telephony.Mms.MESSAGE_BOX_INBOX)
            put(Telephony.Mms.MESSAGE_TYPE, MmsPdu.TYPE_NOTIFICATION_IND)
            put(Telephony.Mms.DATE, now)
            put(Telephony.Mms.READ, 0)
            put(Telephony.Mms.SEEN, 0)
            put(Telephony.Mms.MMS_VERSION, pdu.version ?: 0x12)
            pdu.transactionId?.let { put(Telephony.Mms.TRANSACTION_ID, it) }
            pdu.contentLocation?.let { put(Telephony.Mms.CONTENT_LOCATION, it) }
            pdu.subject?.let { put(Telephony.Mms.SUBJECT, it); put(Telephony.Mms.SUBJECT_CHARSET, pdu.subjectCharset ?: 106) }
            pdu.messageClass?.let { put(Telephony.Mms.MESSAGE_CLASS, it) }
            pdu.messageSize?.let { put(Telephony.Mms.MESSAGE_SIZE, it) }
            pdu.expiry?.let { put(Telephony.Mms.EXPIRY, if (pdu.expiryIsRelative) now + it else it) }
            if (sub >= 0) put(Telephony.Mms.SUBSCRIPTION_ID, sub)
        }
        val uri = context.contentResolver.insert(Telephony.Mms.Inbox.CONTENT_URI, values) ?: return null
        uri.lastPathSegment?.let { id ->
            pdu.from?.let { insertAddress(context, id, it, ADDR_FROM) }
        }
        IncomingNotifier.notify(
            context, "Picture message from ${pdu.from ?: "unknown"}",
            "It couldn't be downloaded yet. Your usual texting app may be able to download it after you switch back."
        )
        return uri
    }

    /**
     * Who's in the conversation: the sender and every other recipient, minus this phone's own
     * number. A message sent to one number only is a one-to-one chat with the sender.
     */
    private fun conversationMembers(context: Context, pdu: MmsPdu): Set<String> {
        val from = pdu.from?.takeIf { it.isNotBlank() }
        val others = (pdu.to + pdu.cc).filter { it.isNotBlank() }
        val mine = ownNumbers(context)
        val members = linkedSetOf<String>()
        from?.let { members += it }
        if (others.size > 1) {
            others.filterNot { n -> mine.any { sameNumber(it, n) } }.forEach { members += it }
        }
        // With our own number unknown, a group can still include it; better than losing a member
        return members.ifEmpty { setOf("unknown") }
    }

    private fun sameNumber(a: String, b: String) =
        com.ironveil.arksms.backup.SmsMatching.normalizeAddress(a) == com.ironveil.arksms.backup.SmsMatching.normalizeAddress(b)

    @Suppress("DEPRECATION", "MissingPermission")
    private fun ownNumbers(context: Context): List<String> = runCatching {
        val sm = context.getSystemService(SubscriptionManager::class.java)
        sm?.activeSubscriptionInfoList.orEmpty().mapNotNull { it.number?.takeIf { n -> n.isNotBlank() } }
    }.getOrDefault(emptyList())

    private fun writeAddresses(context: Context, id: String, pdu: MmsPdu) {
        pdu.from?.let { insertAddress(context, id, it, ADDR_FROM) }
        pdu.to.forEach { insertAddress(context, id, it, ADDR_TO) }
        pdu.cc.forEach { insertAddress(context, id, it, ADDR_CC) }
        pdu.bcc.forEach { insertAddress(context, id, it, ADDR_BCC) }
    }

    private fun insertAddress(context: Context, id: String, address: String, type: Int) {
        val values = ContentValues().apply {
            put(Telephony.Mms.Addr.ADDRESS, address)
            put(Telephony.Mms.Addr.TYPE, type)
            put(Telephony.Mms.Addr.CHARSET, 106)
        }
        context.contentResolver.insert(Uri.parse("content://mms/$id/addr"), values)
    }

    private fun writePart(context: Context, id: String, seq: Int, part: MmsPart) {
        val values = ContentValues().apply {
            put(Telephony.Mms.Part.SEQ, if (part.contentType == "application/smil") -1 else seq)
            put(Telephony.Mms.Part.CONTENT_TYPE, part.contentType)
            part.name?.let { put(Telephony.Mms.Part.NAME, it) }
            part.filename?.let { put(Telephony.Mms.Part.FILENAME, it) }
            part.contentId?.let { put(Telephony.Mms.Part.CONTENT_ID, it) }
            part.contentLocation?.let { put(Telephony.Mms.Part.CONTENT_LOCATION, it) }
            if (part.isText) {
                put(Telephony.Mms.Part.CHARSET, 106)
                put(Telephony.Mms.Part.TEXT, part.text())
            } else {
                part.charset?.let { put(Telephony.Mms.Part.CHARSET, it) }
            }
        }
        val uri = context.contentResolver.insert(Uri.parse("content://mms/$id/part"), values)
            ?: error("the message store refused a part")
        if (!part.isText) {
            context.contentResolver.openOutputStream(uri)?.use { it.write(part.data) }
                ?: error("couldn't write a part")
        }
    }
}
