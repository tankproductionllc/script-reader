package co.tankproduction.scriptreader

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log

/**
 * Keeps a SpeechRecognizer listening for as long as the reader is running. The system recognizer
 * ends after every pause, so each ending starts the next session. Main thread only.
 */
class VoiceFollow(
    private val context: Context,
    private val onSession: () -> Unit,
    private val onHeard: (String) -> Unit,
    private val onFail: (Failure) -> Unit,
) {
    enum class Failure { MICROPHONE, RECOGNITION }

    private val handler = Handler(Looper.getMainLooper())
    private val beep = BeepMute(context)
    private var recognizer: SpeechRecognizer? = null
    private var running = false
    private var onDevice = false
    private var onDeviceBroken = false
    private var session = 0
    private var failures = 0
    private var ready = false

    /** Our own recording, streamed to the recognizer. Null where that is not supported. */
    private var feed: MicFeed? = null
    private var feedRefused = false
    private var feedWorks = false
    private var feedMisses = 0

    fun start() {
        if (running) return
        running = true
        failures = 0
        beep.mute()
        openFeed()
        listen()
    }

    fun stop() {
        if (!running) return
        running = false
        session++
        handler.removeCallbacksAndMessages(null)
        release()
        closeFeed()
        // The stop sound can land a moment after the recognizer goes away.
        handler.postDelayed({ if (!running) beep.restore() }, 400)
    }

    /** Drops everything at once, sound included. */
    fun close() {
        stop()
        handler.removeCallbacksAndMessages(null)
        beep.restore()
    }

    private fun openFeed() {
        if (Build.VERSION.SDK_INT < 33 || feedRefused) return
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
        val f = MicFeed(onIgnored = { handler.post { if (running && feed != null) refuseFeed("stream not read") } })
        if (f.open()) feed = f
    }

    private fun closeFeed() {
        if (Build.VERSION.SDK_INT >= 33) feed?.close()
        feed = null
    }

    /** This recognizer cannot listen to our recording, so let it use the microphone itself. */
    private fun refuseFeed(why: String) {
        Log.i(TAG, "not streaming to this recognizer: $why")
        feedRefused = true
        closeFeed()
        failures = 0
        restart(rebuild = true)
    }

    private fun create(): SpeechRecognizer? {
        if (Build.VERSION.SDK_INT >= 31 && !onDeviceBroken &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        ) {
            onDevice = true
            return SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        }
        onDevice = false
        if (!SpeechRecognizer.isRecognitionAvailable(context)) return null
        return SpeechRecognizer.createSpeechRecognizer(context)
    }

    private fun listen() {
        if (!running) return
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return fail(Failure.MICROPHONE)
        }
        try {
            val r = recognizer ?: create()?.also { recognizer = it } ?: return fail(Failure.RECOGNITION)
            val id = ++session
            ready = false
            onSession()
            r.setRecognitionListener(Listener(id))
            r.startListening(request())
            Log.d(TAG, "session $id started, onDevice=$onDevice, streaming=${feed != null}")
            expectLife(id)
        } catch (e: RuntimeException) {
            Log.w(TAG, "recognizer would not start", e)
            trouble()
        }
    }

    private fun request() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
        .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        .apply {
            val f = feed
            if (Build.VERSION.SDK_INT >= 33 && f != null) {
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, f.nextSession())
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, MicFeed.RATE)
                // One session that runs on through pauses. Recognizers that cannot are restarted.
                putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
            }
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, SILENCE)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, SILENCE)
        }

    /** Starts the next session. Bumping [session] makes late callbacks from the old one harmless. */
    private fun restart(delay: Long = 0, rebuild: Boolean = false) {
        session++
        handler.removeCallbacksAndMessages(null)
        if (rebuild) release()
        handler.postDelayed(::listen, delay)
    }

    /** If the recognizer goes completely silent, throw it away and make a new one. */
    private fun expectLife(id: Int) {
        handler.removeCallbacksAndMessages(LIFE)
        handler.postAtTime({
            if (id == session) {
                Log.w(TAG, "session $id went quiet, rebuilding")
                // Once it has been listening, quiet just means the reader has paused.
                if (ready) restart(rebuild = true) else trouble()
            }
        }, LIFE, SystemClock.uptimeMillis() + if (ready) SILENCE + 5_000 else 10_000)
    }

    private fun trouble() {
        failures++
        if (feed != null && !feedWorks && failures >= 2) return refuseFeed("errors")
        if (failures < 5) return restart(delay = 150L * failures, rebuild = true)
        if (onDevice) {
            useDefaultRecognizer()
        } else {
            fail(Failure.RECOGNITION)
        }
    }

    private fun useDefaultRecognizer() {
        Log.i(TAG, "on-device recognizer not usable, using the default one")
        onDeviceBroken = true
        feedWorks = false
        feedMisses = 0
        // The default recognizer gets its own chance at streaming.
        feedRefused = false
        if (feed == null) openFeed()
        failures = 0
        restart(rebuild = true)
    }

    private fun fail(why: Failure) {
        stop()
        onFail(why)
    }

    private fun release() {
        recognizer?.let {
            it.setRecognitionListener(null)
            try {
                it.cancel()
                it.destroy()
            } catch (e: RuntimeException) {
                Log.w(TAG, "recognizer would not close", e)
            }
        }
        recognizer = null
    }

    private inner class Listener(private val id: Int) : RecognitionListener {
        private var segmented = false
        private var loudest = Float.NEGATIVE_INFINITY
        private val live get() = running && id == session

        private fun take(bundle: Bundle?) {
            val stable = bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            // Older Google recognizers send the newest words separately.
            val unstable = bundle?.getStringArrayList("android.speech.extra.UNSTABLE_TEXT")?.firstOrNull().orEmpty()
            val text = "$stable $unstable".trim()
            if (text.isEmpty()) return
            failures = 0
            if (feed != null) feedWorks = true
            onHeard(text)
        }

        override fun onReadyForSpeech(params: Bundle?) {
            if (!live) return
            ready = true
            expectLife(id)
        }
        override fun onBeginningOfSpeech() { if (live) expectLife(id) }
        override fun onRmsChanged(rmsdB: Float) {
            if (!live) return
            loudest = maxOf(loudest, rmsdB)
            expectLife(id)
        }
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onPartialResults(partialResults: Bundle?) {
            if (!live) return
            handler.removeCallbacksAndMessages(END)
            expectLife(id)
            take(partialResults)
        }

        override fun onResults(results: Bundle?) {
            if (!live) return
            Log.d(TAG, "session $id results")
            take(results)
            // Started in the same instant, Google's recognizer often refuses with a client error.
            if (live) restart(delay = SETTLE)
        }

        // One stretch of speech is final, and the same session goes on listening.
        override fun onSegmentResults(segmentResults: Bundle) {
            if (!live) return
            segmented = true
            handler.removeCallbacksAndMessages(END)
            Log.d(TAG, "session $id segment")
            expectLife(id)
            take(segmentResults)
            if (live) onSession()
        }

        override fun onEndOfSegmentedSession() {
            Log.d(TAG, "session $id segments ended")
            if (live) restart(delay = SETTLE)
        }

        override fun onEndOfSpeech() {
            // The final words normally follow within moments. Give them a chance, then move on.
            // A continuous session can also say this at a pause, then carry on by itself.
            Log.d(TAG, "session $id end of speech")
            if (!live || segmented) return
            val wait = if (Build.VERSION.SDK_INT >= 33) 2_500L else 500L
            handler.postAtTime({ if (live) restart() }, END, SystemClock.uptimeMillis() + wait)
        }

        override fun onError(error: Int) {
            if (!live) return
            Log.d(TAG, "session $id error $error, loudest $loudest dB")
            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                    failures = 0
                    val f = feed
                    if (Build.VERSION.SDK_INT >= 33 && f != null && !feedWorks && f.peak > 2_000 && ++feedMisses >= 2) {
                        return refuseFeed("nothing recognized")
                    }
                    restart(delay = SETTLE)
                }
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> fail(Failure.MICROPHONE)
                SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
                    if (onDevice) useDefaultRecognizer() else fail(Failure.RECOGNITION)
                else -> trouble()
            }
        }
    }

    private companion object {
        const val TAG = "VoiceFollow"
        const val SETTLE = 60L
        const val SILENCE = 30_000 // Google reads this as an Int and ignores a Long.
        val LIFE = Any()
        val END = Any()
    }
}
