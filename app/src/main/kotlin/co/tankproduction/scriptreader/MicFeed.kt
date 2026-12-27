package co.tankproduction.scriptreader

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.util.Log
import androidx.annotation.RequiresApi

/**
 * Records without a break and streams the sound to one recognizer session after another. What was
 * said while a session was ending or starting is kept and sent to the next one, so no words are lost.
 * The sound stays in memory for a few seconds and is never stored.
 */
@RequiresApi(33)
class MicFeed(private val onIgnored: () -> Unit) {
    private val lock = Object()
    private val ring = ByteArray(RATE * 2 * KEEP_SECONDS)
    private var recorded = 0L // Bytes recorded so far. ring holds the newest of them.
    private var sent = 0L // Bytes the recognizer has taken.
    @Volatile private var open = false
    @Volatile private var outlet = 0
    private var reader: ParcelFileDescriptor? = null

    /** Loudest sample since the last session began, 0 to 32767. */
    @Volatile var peak = 0
        private set

    @SuppressLint("MissingPermission") // VoiceFollow checks before it gets here.
    fun open(): Boolean {
        val size = maxOf(
            AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), RATE / 2,
        )
        val mic = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size,
            )
        } catch (e: RuntimeException) {
            Log.w(TAG, "microphone would not open", e)
            return false
        }
        if (mic.state != AudioRecord.STATE_INITIALIZED) {
            mic.release()
            return false
        }
        open = true
        Thread({ record(mic) }, "mic").start()
        return true
    }

    fun close() {
        open = false
        endSession()
    }

    private fun record(mic: AudioRecord) {
        val chunk = ByteArray(RATE * 2 / 50)
        try {
            mic.startRecording()
            while (open) {
                val n = mic.read(chunk, 0, chunk.size)
                if (n <= 0) break
                for (i in 0 until n - 1 step 2) {
                    val v = (chunk[i + 1].toInt() shl 8) or (chunk[i].toInt() and 0xff)
                    if (v > peak) peak = v
                }
                synchronized(lock) {
                    for (i in 0 until n) ring[((recorded + i) % ring.size).toInt()] = chunk[i]
                    recorded += n
                    lock.notifyAll()
                }
            }
        } catch (e: IllegalStateException) {
            Log.w(TAG, "microphone stopped", e)
        } finally {
            mic.release()
        }
    }

    /** Ends the last session's stream and returns the next one, starting just before where that stopped. */
    fun nextSession(): ParcelFileDescriptor {
        endSession()
        val (read, write) = ParcelFileDescriptor.createPipe()
        // A small pipe keeps [sent] close to what the recognizer has really heard.
        try {
            Os.fcntlInt(write.fileDescriptor, F_SETPIPE_SZ, 4096)
        } catch (_: ErrnoException) {
        }
        Os.fcntlInt(write.fileDescriptor, OsConstants.F_SETFL, OsConstants.O_WRONLY or OsConstants.O_NONBLOCK)
        reader = read
        peak = 0
        val id = ++outlet
        Thread({ send(write, id) }, "mic-feed").start()
        return read
    }

    private fun endSession() {
        outlet++
        synchronized(lock) { lock.notifyAll() }
        reader?.close()
        reader = null
    }

    private fun send(pipe: ParcelFileDescriptor, id: Int) {
        val chunk = ByteArray(RATE * 2 / 50)
        var at: Long
        synchronized(lock) { at = maxOf(0L, sent - OVERLAP, recorded - ring.size + RATE) }
        var stuckSince = 0L
        try {
            while (open && id == outlet) {
                val n: Int
                synchronized(lock) {
                    while (open && id == outlet && recorded == at) lock.wait(200)
                    n = minOf(chunk.size.toLong(), recorded - at).toInt()
                    for (i in 0 until n) chunk[i] = ring[((at + i) % ring.size).toInt()]
                }
                var done = 0
                while (done < n && open && id == outlet) {
                    try {
                        done += Os.write(pipe.fileDescriptor, chunk, done, n - done)
                        stuckSince = 0
                    } catch (e: ErrnoException) {
                        if (e.errno != OsConstants.EAGAIN) return
                        val now = SystemClock.elapsedRealtime()
                        if (stuckSince == 0L) stuckSince = now
                        if (now - stuckSince > 2_500) return onIgnored()
                        Thread.sleep(10)
                    }
                }
                at += done
                synchronized(lock) { if (id == outlet) sent = at }
            }
        } finally {
            pipe.close()
        }
    }

    companion object {
        const val RATE = 16_000
        private const val TAG = "MicFeed"
        private const val KEEP_SECONDS = 12
        private const val OVERLAP = RATE * 2 * 3 / 10 // 0.3 seconds
        private const val F_SETPIPE_SZ = 1031
    }
}
