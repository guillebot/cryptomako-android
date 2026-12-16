package net.gschimmel.cryptomako.vault.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemotePollPolicyTest {

    @Test
    fun pollPolicyIntervals() {
        var p = RemotePollPolicy()
        assertEquals(30, p.intervalSeconds)
        p.note(RemotePollPolicy.Outcome.UNCHANGED)
        assertEquals(30, p.intervalSeconds)
        p.note(RemotePollPolicy.Outcome.UNCHANGED)
        assertEquals(60, p.intervalSeconds)
        p.note(RemotePollPolicy.Outcome.UNCHANGED)
        assertEquals(60, p.intervalSeconds)
        p.note(RemotePollPolicy.Outcome.CHANGED)
        assertEquals(30, p.intervalSeconds)
        p.note(RemotePollPolicy.Outcome.FAILED)
        assertEquals(60, p.intervalSeconds)
        p.note(RemotePollPolicy.Outcome.FAILED)
        assertEquals(120, p.intervalSeconds)
        p.note(RemotePollPolicy.Outcome.FAILED)
        assertEquals(240, p.intervalSeconds)
        p.note(RemotePollPolicy.Outcome.FAILED)
        assertEquals(300, p.intervalSeconds)
        p.note(RemotePollPolicy.Outcome.FAILED)
        assertEquals(300, p.intervalSeconds)
        p.noteActivity()
        assertEquals(30, p.intervalSeconds)
    }

    @Test
    fun passThrottle() {
        assertTrue(RemotePollPolicy.shouldRun(null, false))
        assertFalse(RemotePollPolicy.shouldRun(5, false))
        assertTrue(RemotePollPolicy.shouldRun(5, true))
        assertTrue(RemotePollPolicy.shouldRun(15, false))
        assertTrue(RemotePollPolicy.APP_KEEP_ALIVE_SECONDS <= RemotePollPolicy.IDLE_INTERVAL_SECONDS)
    }
}