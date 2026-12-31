package app.music.pluck.player

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When a song whose lookup failed is looked up again. */
class LookupFailureTest {
    @Test fun theErrorIsGivenEveryTimeThePlayerAsks() {
        val failure = LookupFailure(IOException("No connection"), failedAt = 1_000)
        // Every 10 ms while it waits for the song; every second while another plays.
        assertEquals(0, (1_000L..5_000L step 10).count { failure.isNewTry(it) })
        assertFalse(failure.isNewTry(6_000))
        assertFalse(failure.isNewTry(7_000))
    }

    @Test fun playPressedAfterItStoppedIsANewTry() {
        val failure = LookupFailure(IOException("No connection"), failedAt = 1_000)
        assertFalse(failure.isNewTry(1_010))
        assertTrue(failure.isNewTry(4_000))
    }

    @Test fun aSongStillToComeIsTriedAgainNowAndThen() {
        val failure = LookupFailure(IOException("No connection"), failedAt = 0)
        assertEquals(16_000L, (0L..20_000L step 1_000).first { failure.isNewTry(it) })
    }
}
