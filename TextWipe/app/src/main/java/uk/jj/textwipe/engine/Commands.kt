// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.engine

import uk.jj.textwipe.security.AttemptState
import java.security.MessageDigest
import java.util.Locale

enum class Command { LOCK, RING, LOCATE, WIPE, RESET }
enum class Transport { SMS, NOTIFICATION, LOCAL_PREVIEW }
class ParsedCommand(val command: Command, val pin: String) {
    override fun toString() = "${command.name} [PIN REDACTED]"
}
object CommandParser {
    private val pattern = Regex("^(LOCK|RING|LOCATE|WIPE|RESET)[ \\t]+([0-9]{4,12})$", RegexOption.IGNORE_CASE)
    fun parse(text: String): ParsedCommand? {
        if (text.length > 80) return null
        val match = pattern.matchEntire(text.trim()) ?: return null
        return ParsedCommand(Command.valueOf(match.groupValues[1].uppercase(Locale.ROOT)), match.groupValues[2])
    }
    fun fingerprint(source: String, sender: String, timestamp: Long, command: Command): String =
        MessageDigest.getInstance("SHA-256").digest("$source\u0000$sender\u0000$timestamp\u0000${command.name}".toByteArray())
            .joinToString("") { "%02x".format(it) }
}
data class IncomingCommand(val parsed: ParsedCommand, val transport: Transport, val sender: String, val fingerprint: String, val smsApplication: Boolean = false, val replyNumber: String? = null, val subscription: Int = -1, val received: Long = 0L)
data class HistoryEntry(val id: String, val time: Long, val command: String, val source: String, val sender: String, val outcome: String, val detail: String)
data class CommandPreview(val command: Command, val steps: List<String>, val files: Int = 0, val bytes: Long = 0, val folders: List<String> = emptyList(), val blockers: List<String> = emptyList())

/** The same phone number in national or international form gives the same key. */
object SenderKey {
    fun of(sender: String): String {
        val number = ReplyAddress.fromSms(sender) ?: return "name:${sender.trim().lowercase(Locale.ROOT).take(80)}"
        return number.removePrefix("+").takeLast(10)
    }
}

/**
 * Wrong command PINs. Three from one sender lock out that sender only, so a stranger cannot lock
 * out the owner. A higher hourly limit slows guessing from many numbers; it does not apply to the
 * trusted contact or to numbers that have already sent the right PIN.
 */
data class RemoteGuard(val senders: Map<String, AttemptState> = emptyMap(), val recent: List<Long> = emptyList(), val known: List<String> = emptyList(), val alerted: Long = 0L, val fingerprints: List<String> = emptyList()) {
    companion object { const val HOUR = 3_600_000L; const val HOURLY_LIMIT = 10 }
    fun remember(id: String) = copy(fingerprints = (fingerprints + id).takeLast(256))
    /** When the hourly limit eases, or 0 if it has not been reached. */
    fun slowedUntil(now: Long): Long {
        val window = recent.filter { now - it in 0 until HOUR }
        return if (window.size >= HOURLY_LIMIT) window[window.size - HOURLY_LIMIT] + HOUR else 0L
    }
    /** When [sender] may try again, or 0 if it may try now. */
    fun blockedUntil(sender: String, now: Long, contact: String?): Long {
        senders[sender]?.takeIf { it.blocked(now) }?.let { return it.until }
        return if (sender == contact || sender in known) 0L else slowedUntil(now)
    }
    fun lockedSenders(now: Long): Int = senders.values.count { it.blocked(now) }
    fun failed(sender: String, now: Long): RemoteGuard {
        val state = (senders[sender] ?: AttemptState()).failed(now)
        val kept = (senders - sender).entries.toList().takeLast(99).associate { it.key to it.value }
        return copy(senders = kept + (sender to state), recent = (recent.filter { now - it in 0 until HOUR } + now).takeLast(50))
    }
    fun success(sender: String) = copy(senders = senders - sender, known = (known - sender + sender).takeLast(8))
}

object PreviewSteps {
    fun forCommand(command: Command): List<String> = when (command) {
        Command.WIPE -> listOf("Authenticate the command PIN, sender lockout and explicitly armed folder scope.", "List the files in the chosen folders. Missing folders, unreadable files and symbolic/hard links are reported and passed over.", "Show a full 15-second alarm that your app PIN cancels. After a restart it begins again after the first unlock.", "Overwrite each unchanged regular file once, flush, then delete. The folders themselves are kept. Completed overwrites cannot be undone.", "Save the encrypted outcome, then obtain satellite GPS if allowed and attempt an SMS confirmation with the map link to an explicit sender number.")
        Command.LOCK -> listOf("Verify active Device Admin and ask Android to lock the screen as soon as the text arrives.", "Obtain satellite GPS for up to 30 seconds if permitted. Report unavailable location honestly.", "Attempt a confirmation SMS with the available GPS link to the explicit sender number; save the encrypted outcome.")
        Command.RING -> listOf("Check alarms are allowed in Do Not Disturb; ordinary silent mode is bypassed by the alarm stream.", "Play the bundled alarm at maximum alarm volume for at most five minutes from the request. Your app PIN stops it earlier, and so does a WIPE or RESET command.", "Obtain available GPS and attempt SMS confirmation. Restore prior alarm volume on stop; respect a manual volume change.")
        Command.LOCATE -> listOf("Check precise/background location and the phone's Location switch.", "Request only satellite GPS, up to 30 seconds. A cached GPS fix is accepted only within two minutes, with its age and accuracy disclosed.", "Attempt an SMS with the real map link to an explicit phone number. Hidden notification numbers produce no guessed destination.")
        Command.RESET -> listOf("Require separate arming with your app PIN and supported Device Owner management on Android 14+, or primary-user wipe-capable Device Admin on older Android.", "Block while a removable public SD volume is present; Android's erase flag covers adopted storage, not a guaranteed portable-card erase.", "Show a full 15-second alarm that your app PIN cancels. An interruption restarts it after the first phone unlock.", "Obtain usable GPS and send its map link to the explicit sender. Require radio acknowledgement of every SMS part before reset; recipient delivery is not guaranteed.", "Recheck capability and consent, persist an at-most-once commitment, then request Android factory reset plus adopted-storage erasure. The previous Google account may be required. No protection bypass.")
    }
}
