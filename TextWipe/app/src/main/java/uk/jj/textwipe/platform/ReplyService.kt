// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.platform

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.content.ContextCompat
import uk.jj.textwipe.engine.CommandRepository
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** A location reply. It holds a phone number and an outcome, never a PIN or message text. */
data class ReplyRequest(val command: String, val number: String?, val subscription: Int, val text: String, val source: String, val sender: String, val created: Long)

/**
 * Finds the phone and texts the answer. It runs beside other commands and never holds them up, so
 * a WIPE sent straight after a LOCK, or a LOCATE sent during a RING, still works.
 */
class ReplyService : Service() {
    companion object {
        private const val NOTIFICATION_ID = 2405
        private const val STALE = 15 * 60_000L
        fun start(context: Context, request: ReplyRequest) {
            val app = context.applicationContext
            val intent = Intent(app, ReplyService::class.java).putExtra("command", request.command).putExtra("number", request.number).putExtra("subscription", request.subscription)
                .putExtra("text", request.text).putExtra("source", request.source).putExtra("sender", request.sender).putExtra("created", request.created)
            if (runCatching { ContextCompat.startForegroundService(app, intent) }.isFailure) withoutLocation(app, request)
        }
        private val held = ConcurrentLinkedQueue<CountDownLatch>()
        /** Keeps TextWipe running, for two minutes at most, until [finished] is counted down. */
        fun hold(context: Context, finished: CountDownLatch) {
            held.add(finished)
            if (runCatching { ContextCompat.startForegroundService(context, Intent(context, ReplyService::class.java).putExtra("hold", true)) }.isFailure) held.remove(finished)
        }
        /** Android refused the visible service. Say so by text instead of staying silent. */
        private fun withoutLocation(context: Context, request: ReplyRequest) {
            CommandRepository.get(context).record(request.command, request.source, request.sender, "NO FIX", "Android did not allow the location service to start.")
            SmsReplies.replyLater(context, request.number, "TextWipe ${request.text.ifEmpty { "${request.command}:" }} GPS location unavailable. Android did not allow the location service to start.", request.command, request.subscription)
        }
        private fun read(intent: Intent?): ReplyRequest? = intent?.getStringExtra("command")?.let { command ->
            ReplyRequest(command, intent.getStringExtra("number"), intent.getIntExtra("subscription", -1), intent.getStringExtra("text").orEmpty(),
                intent.getStringExtra("source").orEmpty(), intent.getStringExtra("sender").orEmpty(), intent.getLongExtra("created", 0L))
        }
    }
    private val worker = Executors.newSingleThreadExecutor()
    @Volatile private var destroyed = false
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val request = read(intent)
        try {
            WipeScheduler.channels(this)
            var type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
            if (CommandCapabilities.locationAllowed(this)) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            startForeground(NOTIFICATION_ID, WipeScheduler.notification(this, if (request == null) "Checking a command." else "${request.command}: finding this phone by satellite GPS and sending the reply.", urgent = false, command = false), type)
        } catch (_: Exception) {
            val app = applicationContext
            worker.execute { runCatching { request?.let { withoutLocation(app, it) } }; stopSelf(startId) }
            return START_NOT_STICKY
        }
        if (intent?.getBooleanExtra("hold", false) == true) {
            val finished = held.poll()
            thread(name = "TextWipe hold") { try { finished?.await(2, TimeUnit.MINUTES) } catch (_: InterruptedException) { /* Stop now. */ }; stopSelf(startId) }
            return START_NOT_STICKY
        }
        worker.execute {
            try { request?.takeIf { System.currentTimeMillis() - it.created in 0..STALE }?.let(::answer) }
            catch (_: Exception) { /* Recorded where it happened. */ }
            finally { stopSelf(startId) }
        }
        return START_REDELIVER_INTENT
    }
    private fun answer(request: ReplyRequest) {
        val repo = CommandRepository.get(this)
        val stopped = { destroyed || Thread.currentThread().isInterrupted || !repo.settings.bool("engineEnabled") || repo.settings.bool("testMode", true) }
        if (stopped()) return
        val wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "TextWipe:Reply").apply { acquire(90_000L) }
        try {
            val fix = runCatching { LocationFix.obtain(this, stopped) }.getOrNull()
            if (stopped()) return
            if (request.command == "LOCATE") {
                val text = fix?.message ?: "GPS location unavailable. Check precise/background location, the Location switch and satellite reception."
                repo.record("LOCATE", request.source, request.sender, if (fix == null) "NO FIX" else "GPS FIX", text)
                SmsReplies.send(this, request.number, "TextWipe LOCATE: $text", "LOCATE", request.subscription, stopped)
            } else SmsReplies.send(this, request.number, "TextWipe ${request.text}\n${fix?.message ?: "GPS location unavailable."}", request.command, request.subscription, stopped)
        } finally { if (wake.isHeld) wake.release() }
    }
    override fun onDestroy() { destroyed = true; worker.shutdownNow(); super.onDestroy() }
}
