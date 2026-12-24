// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.platform

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import uk.jj.textwipe.R

/** Alarm usage bypasses ordinary silent ringer mode. DND must separately allow alarms. */
class AlarmAudio {
    private var player: MediaPlayer? = null
    private var oldVolume = -1
    /** False until a sound has really started, when this object knows which volume to put back. */
    @Volatile var started = false; private set
    companion object {
        /** Puts the alarm volume back, unless the owner has changed it since TextWipe raised it. */
        fun restoreLevel(context: Context, old: Int) {
            if (old >= 0) runCatching {
                val audio = context.getSystemService(AudioManager::class.java)
                if (audio.getStreamVolume(AudioManager.STREAM_ALARM) == audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)) audio.setStreamVolume(AudioManager.STREAM_ALARM, old, 0)
            }
        }
    }
    @Synchronized fun start(context: Context, old: Int, permitted: () -> Boolean) {
        check(permitted()) { "Command stopped" }
        check(player == null) { "Alarm already active" }
        val audio = context.getSystemService(AudioManager::class.java)
        check(!audio.isVolumeFixed && CommandCapabilities.alarmsAllowed(context)) { "Alarm sound is blocked by device policy" }
        val next = MediaPlayer()
        try {
            next.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            context.resources.openRawResourceFd(R.raw.owner_alarm).use { next.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
            next.isLooping = true; next.prepare()
            check(permitted()) { "Command stopped during alarm preparation" }
            oldVolume = old
            audio.setStreamVolume(AudioManager.STREAM_ALARM, audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
            next.start(); player = next; started = true
        } catch (error: Exception) { next.release(); restore(context); throw error }
    }
    @Synchronized fun stop(context: Context) {
        val current = player; player = null
        runCatching { current?.stop() }; runCatching { current?.release() }; restore(context)
    }
    private fun restore(context: Context) {
        val old = oldVolume; oldVolume = -1
        restoreLevel(context, old)
    }
}
