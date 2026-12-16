package net.gschimmel.cryptomako.vault.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteChangeSchedulerTest {

    @Test
    fun firstPassCapturesBaseline() {
        val scheduler = RemoteChangeScheduler()
        val result = scheduler.runPassIfDue(
            nowMillis = 1_000,
            force = true,
            suspended = false,
        ) { "fp-v1" }
        assertNotNull(result)
        assertEquals(RemotePollPolicy.Outcome.UNCHANGED, result!!.outcome)
        assertFalse(result.remoteChanged)
    }

    @Test
    fun detectsFingerprintChange() {
        val scheduler = RemoteChangeScheduler()
        scheduler.runPassIfDue(1_000, force = true, suspended = false) { "fp-v1" }
        val second = scheduler.runPassIfDue(20_000, force = true, suspended = false) { "fp-v2" }
        assertNotNull(second)
        assertEquals(RemotePollPolicy.Outcome.CHANGED, second!!.outcome)
        assertTrue(second.remoteChanged)
    }

    @Test
    fun suspendedSkipsPass() {
        val scheduler = RemoteChangeScheduler()
        assertNull(scheduler.runPassIfDue(0, force = true, suspended = true) { "x" })
    }

    @Test
    fun delayWhenLockedOrBackground() {
        val scheduler = RemoteChangeScheduler()
        assertEquals(300_000L, scheduler.delayMillis(
            vaultLocked = true,
            treatAsOffline = false,
            appInForeground = true,
            backupSyncActive = false,
        ))
        assertEquals(Long.MAX_VALUE, scheduler.delayMillis(
            vaultLocked = false,
            treatAsOffline = false,
            appInForeground = false,
            backupSyncActive = false,
        ))
        assertEquals(30_000L, scheduler.delayMillis(
            vaultLocked = false,
            treatAsOffline = false,
            appInForeground = false,
            backupSyncActive = true,
        ))
    }
}