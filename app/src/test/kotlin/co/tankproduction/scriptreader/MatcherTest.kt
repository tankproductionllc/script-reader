package co.tankproduction.scriptreader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MatcherTest {
    private val script = "Welcome back to the channel. Today we are going to look at three simple ways " +
        "to make better videos, and none of them need new gear."

    /** Feeds a phrase the way a recognizer does: one growing transcript, each partial sent twice. */
    private fun Matcher.say(phrase: String, fresh: Boolean = true) {
        if (fresh) newUtterance()
        val w = phrase.split(" ")
        for (n in 1..w.size) repeat(2) { hear(w.take(n).joinToString(" ")) }
    }
    private fun Matcher.next() = words.getOrNull(pos)?.norm

    @Test fun exactReadThroughFollowsEveryWord() {
        val m = Matcher(script)
        val w = script.split(" ")
        for (n in 1..w.size) {
            m.hear(w.take(n).joinToString(" "))
            assertEquals("after \"${w[n - 1]}\"", n, m.pos)
        }
        assertTrue(m.finished)
    }

    @Test fun readThroughSplitIntoShortUtterances() {
        val m = Matcher(script)
        script.split(" ").chunked(4).forEach { m.say(it.joinToString(" ")) }
        assertTrue(m.finished)
    }

    @Test fun pauseHoldsThePlace() {
        val m = Matcher(script)
        m.say("welcome back to the channel")
        val held = m.pos
        repeat(20) { m.hear("welcome back to the channel") }
        m.newUtterance()
        repeat(5) { m.hear("") }
        assertEquals(held, m.pos)
        m.say("today we")
        assertEquals("are", m.next())
    }

    @Test fun skippedWordsCatchUp() {
        val m = Matcher(script)
        m.say("welcome back to the channel")
        m.say("look at three")
        assertEquals("simple", m.next())
    }

    @Test fun adLibIsIgnoredThenCatchesUp() {
        val m = Matcher(script)
        m.say("welcome back to the channel")
        val held = m.pos
        m.say("um so yeah hello")
        assertEquals(held, m.pos)
        m.say("today we are going")
        assertEquals("to", m.next())
    }

    @Test fun wrongWordDoesNotStopIt() {
        val m = Matcher(script)
        m.say("welcome back to the kennel today we")
        assertEquals("are", m.next())
    }

    @Test fun repeatedPhraseStaysOnTheFirstCopy() {
        val m = Matcher("we build it fast and we build it right and then we ship")
        m.say("we build it")
        assertEquals(3, m.pos)
        // A misheard next word used to send the web version to the second "we build it".
        m.hear("we build it first")
        assertEquals(3, m.pos)
        m.hear("we build it fast")
        assertEquals(4, m.pos)
        m.hear("we build it fast and we build it")
        assertEquals("right", m.next())
    }

    @Test fun repeatedWordIsNotCountedTwice() {
        val m = Matcher("really really good")
        m.newUtterance()
        repeat(5) { m.hear("really") }
        assertEquals(1, m.pos)
        m.hear("really really")
        assertEquals(2, m.pos)
    }

    @Test fun numbersAndPunctuation() {
        val m = Matcher("“Don’t wait” — it’s $1,500, 24/7, for the U.S. in 2026!")
        m.say("don't wait it's $1,500 24/7 for the US in 2026")
        assertTrue(m.finished)
    }

    @Test fun numberSpokenAsAWordIsSteppedOver() {
        val m = Matcher("There are twenty people in the room")
        m.say("there are 20 people in")
        assertEquals("the", m.next())
    }

    @Test fun neverMovesBackwards() {
        val m = Matcher(script)
        m.say("today we are going to look at three simple ways")
        val held = m.pos
        m.say("welcome back to the channel")
        assertTrue(m.pos >= held)
    }

    @Test fun looksOnlyFourteenWordsAhead() {
        val m = Matcher((1..13).joinToString(" ") { "x$it" } + " alpha bravo")
        assertFalse(m.hear("alpha bravo")) // bravo is word 15
        val n = Matcher((1..12).joinToString(" ") { "x$it" } + " alpha bravo")
        assertTrue(n.hear("alpha bravo")) // bravo is word 14
    }

    private val filler = (1..40).joinToString(" ") { "x$it" }

    @Test fun fourWordsInARowRescueALostReader() {
        val m = Matcher("we begin here $filler take the last video you made")
        m.say("we begin here")
        m.say("take the last")
        assertEquals("three words are not enough", 3, m.pos)
        m.say("take the last video")
        assertEquals("you", m.next())
        m.say("you made")
        assertTrue(m.finished)
    }

    @Test fun rescueNeedsTheWordsInARow() {
        val m = Matcher("we begin here $filler take the very last new video you made")
        m.say("we begin here")
        m.say("take the last video")
        assertEquals(3, m.pos)
    }

    @Test fun rescueGoesToTheNearestCopyAhead() {
        val m = Matcher("we begin here $filler open on the action now $filler open on the action again")
        m.say("we begin here")
        m.say("open on the action")
        assertEquals("now", m.next())
    }

    @Test fun rescueNeverGoesBack() {
        val m = Matcher("open on the action now $filler the end of it")
        m.say("open on the action now")
        m.say("open on the action")
        assertEquals(5, m.pos)
    }

    @Test fun misheardWordDoesNotRescueToALaterCopy() {
        val m = Matcher("we build it fast $filler we build it right")
        m.say("we build it")
        m.hear("we build it right")
        assertEquals(3, m.pos)
    }

    @Test fun rescueReadsPastPunctuationAndOneWrongLastWord() {
        val m = Matcher("we begin here $filler No music — no logo, no greeting")
        m.say("we begin here")
        m.newUtterance()
        m.hear("no music no logo nose")
        assertEquals("no", m.next())
        m.hear("no music no logo no greeting")
        assertTrue(m.finished)
    }

    @Test fun shortWordAloneDoesNotJump() {
        val m = Matcher("quick to the point")
        assertFalse(m.hear("the"))
        assertTrue(m.hear("point quick"))
    }

    @Test fun prefixesMatchOnlyFromFourLetters() {
        assertTrue(Matcher.same("video", "videos"))
        assertFalse(Matcher.same("the", "them"))
    }

    @Test fun transcriptResetInsideOneSessionStillFollows() {
        val m = Matcher(script)
        m.say("welcome back to the channel")
        m.hear("today")
        assertEquals("we", m.next())
    }

    @Test fun emptyScript() {
        val m = Matcher("   ")
        assertFalse(m.hear("hello"))
        assertTrue(m.finished)
    }
}
