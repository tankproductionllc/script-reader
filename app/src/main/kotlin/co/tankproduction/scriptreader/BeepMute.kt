package co.tankproduction.scriptreader

import android.content.Context
import android.media.AudioManager
import androidx.core.content.edit

/**
 * Recognizers beep every time they start or stop. Google's plays on the notification stream and
 * others use the media stream, so both are muted while listening. The muted streams are noted on
 * disk first, so the next launch can undo it after a crash.
 */
class BeepMute(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val prefs = context.getSharedPreferences("beep", Context.MODE_PRIVATE)

    init { restore() }

    fun mute() = STREAMS.forEach { stream ->
        // A stream the user already silenced is left alone, now and afterwards.
        if (prefs.getBoolean("$stream", false) || audio.isStreamMute(stream)) return@forEach
        prefs.edit(commit = true) { putBoolean("$stream", true) }
        set(stream, AudioManager.ADJUST_MUTE)
    }

    fun restore() = STREAMS.forEach { stream ->
        if (!prefs.getBoolean("$stream", false)) return@forEach
        set(stream, AudioManager.ADJUST_UNMUTE)
        prefs.edit { putBoolean("$stream", false) }
    }

    private fun set(stream: Int, direction: Int) {
        try {
            audio.adjustStreamVolume(stream, direction, 0)
        } catch (_: SecurityException) {
            // Do Not Disturb can forbid volume changes. A beep is then the lesser problem.
        }
    }

    private companion object {
        val STREAMS = intArrayOf(AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_MUSIC)
    }
}
