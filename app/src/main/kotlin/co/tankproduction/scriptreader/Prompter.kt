package co.tankproduction.scriptreader

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextLayoutResult
import kotlin.math.abs
import kotlin.math.exp

const val SAMPLE = """This is a sample script. Tap Script to swap in your own.

Tap Start and read this out loud. The words fade as you say them, and the line you are on stays on the marker.

Stop talking and it waits for you. Skip a few words and it catches up.

If you lose your place, drag the script to the line you want and keep reading.

Turn Voice off and it rolls at a set speed instead."""

private const val EMPTY = "Your script is empty. Tap Script."

/** The laid-out script, with the line and left edge of every word looked up once. */
class Page(val text: TextLayoutResult, words: List<Word>) {
    private val lines = IntArray(words.size) { text.getLineForOffset(words[it].start) }
    private val lefts = FloatArray(words.size) { text.getHorizontalPosition(words[it].start, true) }
    val size get() = lines.size
    val lineHeight = text.getLineBottom(0) - text.getLineTop(0)
    val maxY = maxOf(0f, text.size.height - lineHeight)

    fun line(word: Int) = lines[word]
    fun left(word: Int) = lefts[word]
    fun top(word: Int) = if (lines.isEmpty()) 0f else text.getLineTop(lines[word.coerceIn(0, lines.size - 1)])

    /** First word on, or after, the line sitting at [y]. */
    fun wordAt(y: Float): Int {
        val i = lines.indexOfFirst { text.getLineTop(it) >= y - lineHeight / 2 }
        return if (i < 0) size else i
    }
}

/** Everything the screen shows and does. Lives as long as the activity. */
class Prompter(private val context: Context) {
    private val prefs = context.getSharedPreferences("reader", Context.MODE_PRIVATE)

    var script by mutableStateOf(prefs.getString("script", null) ?: SAMPLE)
        private set
    var undo by mutableStateOf<String?>(null)
        private set
    var speed by mutableIntStateOf(prefs.getInt("speed", 4))
        private set
    var size by mutableIntStateOf(prefs.getInt("size", 30))
        private set
    var mirror by mutableStateOf(prefs.getBoolean("mirror", false))
        private set
    var follow by mutableStateOf(prefs.getBoolean("follow", true))
        private set

    var playing by mutableStateOf(false)
        private set
    var listening by mutableStateOf(false)
        private set
    var editing by mutableStateOf(false)
        private set
    var heard by mutableStateOf("")
        private set
    var message by mutableStateOf(
        if (prefs.contains("script")) "" else
            "Tap Start and read out loud. The script follows your voice and waits when you stop."
    )

    /** What is on screen: the script, or a line saying there is none. */
    var shown by mutableStateOf(shownText(script))
        private set
    private var matcher = Matcher(shown).apply { seek(prefs.getInt("pos", 0)) }
    val words get() = matcher.words

    var pos by mutableIntStateOf(matcher.pos)
        private set
    var y by mutableFloatStateOf(0f)
        private set
    /** Words from here up to [pos] are part way through fading. */
    var fadeFrom by mutableIntStateOf(matcher.pos)
        private set
    var fade by mutableFloatStateOf(1f)
        private set

    private var page: Page? = null
    private var velocity = 0f
    private var dragging = false
    private var endIn = 0f
    /** True while something is moving and frames are needed. */
    var active by mutableStateOf(false)
        private set

    /** Asks for the microphone, then calls [onPermission]. Set by the activity. */
    var askPermission: () -> Unit = {}

    private val voice = VoiceFollow(
        context,
        onSession = { matcher.newUtterance() },
        onHeard = ::hear,
        onFail = ::voiceFailed,
    )

    private fun shownText(s: String) = s.ifBlank { EMPTY }

    // ---- layout and frames

    /** New layout: keep the same word on the reading line. */
    fun setPage(p: Page) {
        page = p
        y = p.top(pos).coerceIn(0f, p.maxY)
        velocity = 0f
    }

    fun frame(dt: Float) {
        val p = page ?: return
        if (fade < 1f) fade = minOf(1f, fade + dt / .2f)
        var moving = fade < 1f
        if (!dragging) {
            if (playing && !listening) {
                y += p.lineHeight * .1f * speed * dt
                if (y >= p.maxY) {
                    y = p.maxY
                    movePointer(words.size)
                    play(false)
                } else {
                    val at = p.wordAt(y)
                    if (at > pos) movePointer(at)
                }
            } else {
                moving = glide(p, dt) || moving
            }
        }
        if (playing && listening && matcher.finished) {
            endIn -= dt
            if (endIn <= 0f) play(false)
        }
        active = playing || moving
    }

    /** Critically damped, so it starts and stops softly and never overshoots. */
    private fun glide(p: Page, dt: Float): Boolean {
        val target = p.top(pos)
        val off = y - target
        if (abs(off) < .5f && abs(velocity) < 5f) {
            if (y != target) y = target
            velocity = 0f
            return false
        }
        val push = (velocity + STIFFNESS * off) * dt
        val decay = exp(-STIFFNESS * dt)
        velocity = (velocity - STIFFNESS * push) * decay
        y = target + (off + push) * decay
        return true
    }

    private fun movePointer(to: Int) {
        val old = pos
        matcher.seek(to)
        showPointer(old)
    }

    private fun showPointer(old: Int) {
        pos = matcher.pos
        if (pos > old) {
            fadeFrom = old
            fade = 0f
        } else {
            fadeFrom = pos
            fade = 1f
        }
        endIn = .6f
        active = true
    }

    // ---- start, pause, voice

    fun toggle() = play(!playing)

    fun play(on: Boolean) {
        if (on == playing) return
        if (!on) {
            playing = false
            stopVoice()
            save()
            return
        }
        if (script.isBlank()) return edit()
        message = ""
        if (matcher.finished) toTop()
        if (follow && !micAllowed()) return askPermission()
        playing = true
        active = true
        if (follow) startVoice()
    }

    private fun micAllowed() =
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun onPermission(granted: Boolean) {
        if (!granted) voiceFailed(VoiceFollow.Failure.MICROPHONE)
        if (playing && follow) startVoice() else play(true)
    }

    private fun startVoice() {
        listening = true
        endIn = .6f
        voice.start()
    }

    private fun stopVoice() {
        listening = false
        heard = ""
        voice.stop()
    }

    private fun hear(text: String) {
        if (!listening) return
        heard = text.trim().split(Regex("\\s+")).takeLast(7).joinToString(" ")
        if (dragging) return
        val old = pos
        if (matcher.hear(text)) showPointer(old)
        // Off unless switched on over adb: setprop log.tag.ScriptReader DEBUG
        if (Log.isLoggable(TAG, Log.DEBUG)) Log.d(TAG, "word $pos heard: $heard")
    }

    private fun voiceFailed(why: VoiceFollow.Failure) {
        stopVoice()
        follow = false // For now only. The saved setting stays on.
        val message = when (why) {
            VoiceFollow.Failure.MICROPHONE ->
                "The microphone is blocked, so the script rolls at a set speed until you allow it in Android Settings."
            VoiceFollow.Failure.RECOGNITION ->
                "Speech recognition is not available on this phone right now, so the script rolls at a set speed."
        }
        if (!playing) play(true)
        this.message = message
    }

    fun toggleVoice() {
        follow = !follow
        prefs.edit().putBoolean("follow", follow).apply()
        message = ""
        if (!playing) return
        if (!follow) stopVoice() else if (micAllowed()) startVoice() else askPermission()
    }

    // ---- moving by hand

    fun dragStart() { dragging = true; velocity = 0f }

    fun dragBy(delta: Float) {
        val p = page ?: return
        y = (y - delta).coerceIn(0f, p.maxY)
    }

    fun dragEnd() {
        dragging = false
        page?.let { movePointer(it.wordAt(y)) }
        // Words said before the drag belong to the old place.
        if (listening) { voice.stop(); voice.start() }
        save()
    }

    fun toTop() {
        movePointer(0)
        if (!follow) y = 0f // Rolling carries on from wherever y is.
        if (listening) { voice.stop(); voice.start() }
        save()
    }

    // ---- settings

    fun changeSpeed(by: Int) { speed = (speed + by).coerceIn(1, 10); save() }
    fun changeSize(by: Int) { size = (size + by).coerceIn(18, 56); save() }
    fun toggleMirror() { mirror = !mirror; save() }

    // ---- the script

    fun edit() { play(false); message = ""; editing = true }

    fun type(text: String) { script = text; undo = null; prefs.edit().putString("script", script).apply() }

    fun clearOrUndo() {
        val old = undo
        if (old != null) { type(old) } else { val was = script; type(""); undo = was }
    }

    fun doneEditing() {
        editing = false
        undo = null
        load()
    }

    /** A script shared from another app. The old one stays one tap away in the editor. */
    fun receive(text: String) {
        play(false)
        editing = false
        val was = script
        type(text)
        if (was.isNotBlank() && was != SAMPLE && was != text) undo = was
        load()
        val n = Matcher.count(text)
        message = if (undo != null) "New script loaded, $n words. Your last script is under Script, Undo."
        else "New script loaded, $n words."
    }

    private fun load() {
        val next = shownText(script)
        if (next == shown) return
        page = null
        shown = next
        matcher = Matcher(next)
        pos = matcher.pos
        fadeFrom = pos
        fade = 1f
        y = 0f
        save()
    }

    fun save() {
        prefs.edit()
            .putString("script", script)
            .putInt("pos", pos)
            .putInt("speed", speed)
            .putInt("size", size)
            .putBoolean("mirror", mirror)
            .apply()
    }

    /** The app left the screen. */
    fun leave() {
        play(false)
        voice.close()
        save()
    }

    private companion object {
        const val STIFFNESS = 9f
        const val TAG = "ScriptReader"
    }
}
