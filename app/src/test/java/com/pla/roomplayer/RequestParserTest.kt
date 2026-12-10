package com.pla.roomplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Parser proof: only `!req` and `play req` count; everything else is silent. */
class RequestParserTest {

    @Test
    fun bangReqBasic() {
        val r = RequestParser.parse("!req Separuh Aku")
        assertEquals("Separuh Aku", r?.query)
        assertNull(r?.username)
    }

    @Test
    fun bangReqCaseAndSpacingVariants() {
        assertEquals("Separuh Aku", RequestParser.parse("!REQ   Separuh Aku")?.query)
        assertEquals("Separuh Aku", RequestParser.parse("  !Req Separuh Aku  ")?.query)
        assertEquals("Separuh Aku", RequestParser.parse("!req: Separuh Aku")?.query)
    }

    @Test
    fun playReqBasic() {
        val r = RequestParser.parse("play req Separuh Aku")
        assertEquals("Separuh Aku", r?.query)
    }

    @Test
    fun playReqCaseAndSpacingVariants() {
        assertEquals("Separuh Aku", RequestParser.parse("PLAY REQ Separuh Aku")?.query)
        assertEquals("Separuh Aku", RequestParser.parse("Play   Req  Separuh Aku")?.query)
    }

    @Test
    fun commentsWithoutTriggerAreIgnored() {
        assertNull(RequestParser.parse("lagunya bagus banget kak"))
        assertNull(RequestParser.parse("request lagu separuh aku dong"))
        assertNull(RequestParser.parse("req Separuh Aku"))
        assertNull(RequestParser.parse("play Separuh Aku"))
        assertNull(RequestParser.parse("semangat host!"))
        assertNull(RequestParser.parse(""))
        assertNull(RequestParser.parse(null))
    }

    @Test
    fun emptyOrTooShortQueryRejected() {
        assertNull(RequestParser.parse("!req"))
        assertNull(RequestParser.parse("!req   "))
        assertNull(RequestParser.parse("play req"))
        assertNull(RequestParser.parse("!req ab"))
    }

    @Test
    fun usernameBeforeTriggerIsReadNotInvented() {
        val r = RequestParser.parse("budi123: !req Separuh Aku")
        assertEquals("budi123", r?.username)
        assertEquals("Separuh Aku", r?.query)
        val r2 = RequestParser.parse("sari_88 play req Bintang di Surga")
        assertEquals("sari_88", r2?.username)
        assertEquals("Bintang di Surga", r2?.query)
    }

    @Test
    fun multiLineBlobFindsTheRequestLine() {
        val blob = "Kak host semangat ya\nagus99: !req Ada Apa Denganmu\nmakasih kak"
        val r = RequestParser.parse(blob)
        assertEquals("agus99", r?.username)
        assertEquals("Ada Apa Denganmu", r?.query)
    }

    @Test
    fun triggerInsideSentenceWithoutNameStillCounts() {
        // Comment text node may carry leading words from the row; the
        // trigger itself is what matters — but an ordinary word in
        // front of it must NOT be invented into a username.
        val r = RequestParser.parse("mengirim !req Lagu Lama")
        assertEquals("Lagu Lama", r?.query)
        assertNull(r?.username)
    }

    // ------------------------------------------------------------ dedup

    @Test
    fun dedupHoldsScreenReReadsWithinWindow() {
        val dedup = RequestDedup(windowMs = 60_000)
        assertTrue(dedup.accept("budi", "Separuh Aku", nowMs = 1_000))
        // Same comment re-read from the screen many times:
        assertFalse(dedup.accept("budi", "Separuh Aku", nowMs = 2_000))
        assertFalse(dedup.accept("budi", "separuh   aku", nowMs = 30_000))
        assertFalse(dedup.accept("BUDI", "Separuh Aku", nowMs = 59_000))
        // After the window, the same request counts as new again:
        assertTrue(dedup.accept("budi", "Separuh Aku", nowMs = 61_500))
    }

    @Test
    fun dedupDistinguishesUsersAndQueries() {
        val dedup = RequestDedup(windowMs = 60_000)
        assertTrue(dedup.accept("budi", "Separuh Aku", nowMs = 0))
        assertTrue(dedup.accept("sari", "Separuh Aku", nowMs = 1_000))
        assertTrue(dedup.accept("budi", "Lagu Lain", nowMs = 1_000))
        assertTrue(dedup.accept(null, "Separuh Aku", nowMs = 1_000))
    }
}
