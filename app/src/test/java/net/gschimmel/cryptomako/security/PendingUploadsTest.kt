package net.gschimmel.cryptomako.security

import org.junit.Assert.assertEquals
import org.junit.Test

class PendingUploadsTest {

    @Test
    fun trackIncrementsWhileRunning() {
        var seenMax = 0
        PendingUploads.track {
            seenMax = maxOf(seenMax, PendingUploads.count())
        }
        assertEquals(1, seenMax)
        assertEquals(0, PendingUploads.count())
    }
}