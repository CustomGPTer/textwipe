// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.platform

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import androidx.core.net.toUri
import uk.jj.textwipe.engine.*
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

object SmsReplies {
    private class Ticket(count: Int) {
        val parts = SmsParts(count)
        val done = CountDownLatch(1)
    }
    private val waiting = ConcurrentHashMap<String, Ticket>()
    private val alerts = ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, ArrayBlockingQueue(8))
    fun alert(context: Context, target: String, dryRun: Boolean) {
        val app = context.applicationContext
        if (dryRun) { CommandRepository.get(app).record("SECURITY", "SYSTEM", "Trusted contact", "DRY RUN", "Would alert the configured trusted contact about a one-hour remote PIN lockout. No SMS sent."); return }
        runCatching { alerts.execute { runCatching { send(app, target, "TextWipe: three invalid command PINs. Remote input is locked for one hour. Open TextWipe to review the encrypted log.", "SECURITY") { false } } } }
    }
    fun replyLater(context: Context, target: String?, text: String, command: String) {
        val app = context.applicationContext
        runCatching { alerts.execute { runCatching { send(app, target, text, command) { false } } } }
    }
    @Suppress("DEPRECATION")
    private fun manager(context: Context): SmsManager {
        check(CommandCapabilities.has(context, Manifest.permission.SEND_SMS)) { "Send SMS permission missing" }
        val subscription = SubscriptionManager.getDefaultSmsSubscriptionId()
        check(SubscriptionManager.isValidSubscriptionId(subscription)) { "Choose an active default SMS SIM in Android settings" }
        return if (Build.VERSION.SDK_INT >= 31) context.getSystemService(SmsManager::class.java).createForSubscriptionId(subscription) else SmsManager.getSmsManagerForSubscriptionId(subscription)
    }
    @android.annotation.SuppressLint("MissingPermission") // SEND_SMS checked in manager; destination is strictly validated.
    fun send(context: Context, target: String?, text: String, command: String, stopped: () -> Boolean): Boolean {
        val repo = CommandRepository.get(context)
        if (repo.settings.bool("testMode", true) || !repo.settings.bool("engineEnabled")) return false
        val number = target?.let(ReplyAddress::fromSms)
        if (number == null) { repo.record(command, "SMS REPLY", "Unresolved sender", "NOT SENT", "No explicit sender phone number was supplied. Display names are never treated as phone numbers."); return false }
        if (stopped()) return false
        val id = UUID.randomUUID().toString()
        var intents = emptyList<PendingIntent>()
        return try {
            val sms = manager(context)
            val parts = sms.divideMessage(text.take(900))
            check(parts.size in 1..8 && waiting.size < 16) { "SMS send limit reached" }
            val ticket = Ticket(parts.size)
            waiting[id] = ticket
            intents = parts.indices.map { index -> PendingIntent.getBroadcast(context, index,
                Intent(context, SmsSentReceiver::class.java).setAction("uk.jj.textwipe.SMS_SENT").setData("textwipe://sms/$id/$index".toUri()).putExtra("id", id).putExtra("part", index),
                PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE) }
            // Record the attempt before transmission; never place message bodies or PINs in intents.
            repo.record(command, "SMS REPLY", number, "SUBMITTED", "${parts.size} SMS part(s) submitted to the selected default SIM. Charges may apply.")
            if (stopped() || repo.settings.bool("testMode", true) || !repo.settings.bool("engineEnabled")) return false
            if (!repo.sendIfLive { if (stopped()) error("Command stopped"); sms.sendMultipartTextMessage(number, null, parts, ArrayList(intents), null) }) return false
            val deadline = SystemClock.elapsedRealtime() + 20_000
            while (!stopped() && SystemClock.elapsedRealtime() < deadline && !ticket.done.await(250, TimeUnit.MILLISECONDS)) { /* Await radio submission, not recipient delivery. */ }
            val success = !stopped() && ticket.parts.succeeded()
            repo.record(command, "SMS REPLY", number, if (success) "RADIO SENT" else "UNCONFIRMED", if (success) "All parts accepted by the radio. Recipient delivery is not guaranteed." else "No complete successful radio acknowledgement within 20 seconds, or work was cancelled. No automatic resend.")
            success
        } catch (_: Exception) {
            runCatching { repo.record(command, "SMS REPLY", number, "SEND FAILED", "SMS permission, SIM, service or radio submission failed. Check Access and the phone's default SMS SIM.") }
            false
        } finally { waiting.remove(id); intents.forEach { it.cancel() } }
    }
    fun result(id: String, part: Int, success: Boolean) {
        val ticket = waiting[id] ?: return
        if (ticket.parts.accept(part, success)) ticket.done.countDown()
    }
}

class SmsSentReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == "uk.jj.textwipe.SMS_SENT") SmsReplies.result(intent.getStringExtra("id") ?: return, intent.getIntExtra("part", -1), resultCode == Activity.RESULT_OK)
    }
}
