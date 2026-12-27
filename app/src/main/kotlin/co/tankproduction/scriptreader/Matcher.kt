package co.tankproduction.scriptreader

/** One word of the script: where it sits in the text, and its letters and digits only. */
class Word(val start: Int, val end: Int, val norm: String)

/**
 * Follows a reader through a script. A port of hear() from the web version.
 *
 * [pos] is the next unread word. Speech only ever moves it forward.
 */
class Matcher(script: String) {
    val words: List<Word> = TOKEN.findAll(script)
        .map { Word(it.range.first, it.range.last + 1, norm(it.value)) }
        .toList()

    var pos = 0
        private set

    val finished get() = pos >= words.size

    // Words of the current transcript, and the index of the last one that moved the pointer.
    private var heard: List<String> = emptyList()
    private var used = -1

    init { seek(0) }

    fun seek(index: Int) {
        pos = index.coerceIn(0, words.size)
        skipSymbols()
    }

    /** Call when the recognizer starts a new transcript. */
    fun newUtterance() {
        heard = emptyList()
        used = -1
    }

    /** Takes the whole transcript so far. Returns true when the pointer moved. */
    fun hear(transcript: String): Boolean {
        val said = transcript.split(SPACE).map(::norm).filter { it.isNotEmpty() }
        if (said.isEmpty()) return false

        // Recognizers resend the same transcript many times. A spoken word that already moved the
        // pointer must not move it again, or a repeated phrase in the script gets skipped.
        if (said.size < heard.size && said[0] != heard[0]) used = -1
        used = minOf(used, said.size - 1)
        heard = said

        val from = maxOf(0, said.size - 6)
        val hit = findHit(said, from)
        if (hit < 0) return false
        pos = hit + 1
        skipSymbols()
        return true
    }

    private fun findHit(said: List<String>, from: Int): Int {
        val end = minOf(words.size, pos + 14)
        for (a in said.size - 1 downTo maxOf(from, said.size - 3, used + 1)) {
            for (j in pos until end) {
                val word = words[j].norm
                if (word.isEmpty() || !same(word, said[a])) continue
                var k = j - 1
                while (k >= 0 && words[k].norm.isEmpty()) k--
                val twoInARow = a > from && k >= 0 && same(words[k].norm, said[a - 1])
                val near = j - pos <= 2 && (j == pos || word.length >= 4)
                if (twoInARow || near) {
                    used = a
                    return j
                }
            }
        }
        return -1
    }

    private fun skipSymbols() {
        while (pos < words.size && words[pos].norm.isEmpty()) pos++
    }

    companion object {
        private val TOKEN = Regex("\\S+")
        private val SPACE = Regex("\\s+")
        private val OTHER = Regex("[^a-z0-9]")

        fun norm(word: String) = word.lowercase(java.util.Locale.ROOT).replace(OTHER, "")

        fun same(a: String, b: String) =
            a == b || (a.length >= 4 && b.length >= 4 && (a.startsWith(b) || b.startsWith(a)))

        fun count(script: String) = TOKEN.findAll(script).count()
    }
}
