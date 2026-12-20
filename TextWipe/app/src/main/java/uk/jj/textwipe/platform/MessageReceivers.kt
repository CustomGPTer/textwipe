// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.platform

import android.app.Notification
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.provider.Telephony
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import uk.jj.textwipe.engine.*
import androidx.core.app.NotificationCompat
import java.util.concurrent.atomic.AtomicInteger

class SmsCommandReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val repo = runCatching { CommandRepository.get(context) }.getOrNull() ?: return
        if (!repo.settings.bool("engineEnabled")) return
        // Never concatenate PDUs belonging to different senders or timestamps.
        val messages = runCatching { Telephony.Sms.Intents.getMessagesFromIntent(intent).filterNotNull() }.getOrElse { return }
        if (messages.isEmpty() || messages.map { it.originatingAddress }.distinct().size != 1) return
        if (messages.size > 8 || messages.sumOf { it.messageBody.orEmpty().length } > 80) return
        val body = messages.joinToString("") { it.messageBody.orEmpty() }
        val parsed = CommandParser.parse(body) ?: return
        val sender = messages.first().originatingAddress ?: return
        val stamp = messages.first().timestampMillis
        val pending = goAsync()
        val done = java.util.concurrent.atomic.AtomicBoolean(false)
        val finish = { if (done.compareAndSet(false, true)) pending.finish() }
        // Long read-only scans must never hold a broadcast past Android's deadline.
        Handler(Looper.getMainLooper()).postDelayed({ finish() }, 7_000)
        CommandGateway.submit(context, IncomingCommand(parsed, Transport.SMS, sender, CommandParser.fingerprint("SMS", sender, stamp, parsed.command), replyNumber = ReplyAddress.fromSms(sender))) { finish() }
    }
}

class MessageAccessService : NotificationListenerService() {
    private val handler = Handler(Looper.getMainLooper())
    private val queued = AtomicInteger(0)
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        runCatching { readPosted(sbn) }
    }
    private fun readPosted(sbn: StatusBarNotification) {
        val repo = runCatching { CommandRepository.get(this) }.getOrNull() ?: return
        if (!repo.settings.bool("engineEnabled") || !repo.settings.bool("messageAccess")) return
        val smsPackage = Telephony.Sms.getDefaultSmsPackage(this)
        val accepted = setOf("com.whatsapp", "com.whatsapp.w4b", "com.google.android.apps.messaging", "com.samsung.android.messaging", smsPackage)
        if (sbn.packageName !in accepted || sbn.packageName == packageName) return
        val notification = sbn.notification
        if (notification.flags and Notification.FLAG_GROUP_SUMMARY != 0 || notification.category != Notification.CATEGORY_MESSAGE) return
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification) ?: return
        val messages = style.messages
        val last = messages.lastOrNull() ?: return
        val person = last.person ?: return // Outgoing messages have no sender.
        if (person.uri != null && person.uri == style.user.uri || person.key != null && person.key == style.user.key) return
        val now = System.currentTimeMillis()
        val enabledAt = repo.settings.text("enabledSince", "0").toLongOrNull() ?: now
        if (last.timestamp < enabledAt || now - last.timestamp !in -5_000..120_000) return
        val parsed = CommandParser.parse(last.text?.toString() ?: return) ?: return
        if (queued.incrementAndGet() > 32) { queued.decrementAndGet(); return }
        val sender = person.uri?.takeIf { it.startsWith("tel:") }?.removePrefix("tel:") ?: person.name?.toString() ?: "Phone number unavailable"
        val input = IncomingCommand(parsed, Transport.NOTIFICATION, sender, CommandParser.fingerprint("${sbn.packageName}:${sbn.key}", sender, last.timestamp, parsed.command), sbn.packageName == smsPackage || sbn.packageName in setOf("com.google.android.apps.messaging", "com.samsung.android.messaging"), replyNumber = ReplyAddress.fromPerson(person.uri))
        // Let a matching SMS broadcast win before its notification copy is considered.
        handler.postDelayed({ queued.decrementAndGet(); CommandGateway.submit(applicationContext, input) }, 2_000)
    }
    override fun onDestroy() { handler.removeCallbacksAndMessages(null); super.onDestroy() }
}
