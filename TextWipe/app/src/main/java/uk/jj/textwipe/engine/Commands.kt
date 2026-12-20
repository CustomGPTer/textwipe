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
data class IncomingCommand(val parsed: ParsedCommand, val transport: Transport, val sender: String, val fingerprint: String, val smsApplication: Boolean = false, val replyNumber: String? = null)
data class HistoryEntry(val id: String, val time: Long, val command: String, val source: String, val sender: String, val outcome: String, val detail: String)
data class CommandPreview(val command: Command, val steps: List<String>, val files: Int = 0, val bytes: Long = 0, val folders: List<String> = emptyList(), val blockers: List<String> = emptyList())
data class RemoteGuard(val attempts: AttemptState = AttemptState(), val fingerprints: List<String> = emptyList()) {
    fun remember(id: String) = copy(fingerprints = (fingerprints + id).takeLast(256))
    fun failed(now: Long) = copy(attempts = attempts.failed(now))
    fun success() = copy(attempts = AttemptState())
}

object PreviewSteps {
    fun forCommand(command: Command): List<String> = when (command) {
        Command.WIPE -> listOf("Authenticate the PIN, remote lockout and explicitly armed folder scope.", "Snapshot selected shared folders; reject protected roots and symbolic/hard links.", "Obtain satellite GPS if allowed, then show a full 15-second PIN-cancellable alarm. After reboot it restarts after first unlock.", "Overwrite each unchanged regular file once, flush, then delete. Keep directory containers. Completed overwrites cannot be undone.", "Save encrypted outcomes and attempt an SMS confirmation plus the available GPS map link to an explicit sender number.")
        Command.LOCK -> listOf("Verify active Device Admin and ask Android to lock the screen immediately.", "Obtain satellite GPS for up to 30 seconds if permitted. Report unavailable location honestly.", "Attempt a confirmation SMS with the available GPS link to the explicit sender number; save the encrypted outcome.")
        Command.RING -> listOf("Check alarms are allowed in Do Not Disturb; ordinary silent mode is bypassed by the alarm stream.", "Play the bundled alarm at maximum alarm volume for at most five minutes from the request. A PIN stops it earlier.", "Obtain available GPS and attempt SMS confirmation. Restore prior alarm volume on stop; respect a manual volume change.")
        Command.LOCATE -> listOf("Check precise/background location and the phone's Location switch.", "Request only satellite GPS, up to 30 seconds. A cached GPS fix is accepted only within two minutes, with its age and accuracy disclosed.", "Attempt an SMS with the real map link to an explicit phone number. Hidden notification numbers produce no guessed destination.")
        Command.RESET -> listOf("Require separate PIN arming and supported Device Owner management on Android 14+, or primary-user wipe-capable Device Admin on older Android.", "Block while a removable public SD volume is present; Android's erase flag covers adopted storage, not a guaranteed portable-card erase.", "Show a full 15-second PIN-cancellable alarm. An interruption restarts it after the first phone unlock.", "Obtain usable GPS and send its map link to the explicit sender. Require radio acknowledgement of every SMS part before reset; recipient delivery is not guaranteed.", "Recheck capability and consent, persist an at-most-once commitment, then request Android factory reset plus adopted-storage erasure. The previous Google account may be required. No protection bypass.")
    }
}
