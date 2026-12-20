// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.platform

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import androidx.core.location.LocationCompat
import uk.jj.textwipe.engine.GpsPolicy
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

data class PhoneFix(val latitude: Double, val longitude: Double, val accuracy: Float, val observedAtElapsedNanos: Long) {
    val ageSeconds: Long get() = ((SystemClock.elapsedRealtimeNanos() - observedAtElapsedNanos) / 1_000_000_000).coerceAtLeast(0)
    val message: String get() = "https://maps.google.com/?q=${String.format(Locale.US, "%.6f,%.6f", latitude, longitude)} (GPS, accuracy ${accuracy.toInt()}m, age ${ageSeconds}s)"
}

object LocationFix {
    @SuppressLint("MissingPermission") // Explicit fine/background permission checks precede every request.
    fun obtain(context: Context, stopped: () -> Boolean): PhoneFix? {
        if (!CommandCapabilities.locationAllowed(context) || stopped()) return null
        val manager = context.getSystemService(LocationManager::class.java)
        if (!manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) return null
        fun convert(location: Location): PhoneFix? {
            val age = (SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos) / 1_000_000
            if (!location.hasAccuracy() || !GpsPolicy.usable(age, location.accuracy, location.latitude, location.longitude, LocationCompat.isMock(location))) return null
            return PhoneFix(location.latitude, location.longitude, location.accuracy, location.elapsedRealtimeNanos)
        }
        val current = AtomicReference<PhoneFix?>(null)
        val ready = CountDownLatch(1)
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) { convert(location)?.let { current.set(it); ready.countDown() } }
            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) { ready.countDown() }
            @Deprecated("Required by Android 10 LocationListener")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        }
        try {
            manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 0L, 0f, listener, Looper.getMainLooper())
            val deadline = SystemClock.elapsedRealtime() + 30_000
            while (!stopped() && SystemClock.elapsedRealtime() < deadline && !ready.await(250, TimeUnit.MILLISECONDS)) { /* Bounded, cancellation-aware satellite acquisition. */ }
            if (stopped()) return null
            return current.get() ?: manager.getLastKnownLocation(LocationManager.GPS_PROVIDER)?.let(::convert)
        } finally { manager.removeUpdates(listener) }
    }
}
