// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.engine

/** Only an explicit phone address is a reply destination; display names never qualify. */
object ReplyAddress {
    fun fromSms(address: String): String? = normalise(address)
    fun fromPerson(uri: String?): String? = uri?.takeIf { it.startsWith("tel:", true) }?.substring(4)?.let(::normalise)
    private fun normalise(value: String): String? {
        if (value.length > 40 || value.any { it !in "+0123456789 -()" }) return null
        val clean = value.filter { it !in " -()" }
        return clean.takeIf { it.matches(Regex("\\+?[0-9]{7,15}")) }
    }
}

enum class ResetRoute { LEGACY_PRIMARY, DEVICE_OWNER, UNAVAILABLE }
object ResetPolicy {
    fun route(api: Int, primary: Boolean, active: Boolean, wipePolicy: Boolean, owner: Boolean): ResetRoute = when {
        !active || !wipePolicy -> ResetRoute.UNAVAILABLE
        api >= 34 -> if (owner) ResetRoute.DEVICE_OWNER else ResetRoute.UNAVAILABLE
        primary -> ResetRoute.LEGACY_PRIMARY
        else -> ResetRoute.UNAVAILABLE
    }
}

object GpsPolicy {
    fun usable(ageMillis: Long, accuracy: Float, latitude: Double, longitude: Double, mock: Boolean): Boolean =
        ageMillis in 0..120_000 && accuracy.isFinite() && accuracy in 0f..2000f && latitude.isFinite() &&
            longitude.isFinite() && latitude in -90.0..90.0 && longitude in -180.0..180.0 && !mock
}

/** A single send succeeds only when every radio submission succeeds, never on a timeout. */
class SmsParts(private val count: Int) {
    private val received = mutableMapOf<Int, Boolean>()
    init { require(count in 1..8) }
    @Synchronized fun accept(index: Int, success: Boolean): Boolean {
        if (index !in 0 until count) return false
        received.putIfAbsent(index, success)
        return received.size == count
    }
    @Synchronized fun succeeded() = received.size == count && received.values.all { it }
}
