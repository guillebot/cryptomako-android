package net.gschimmel.cryptomako.vault.remote

/**
 * When to run remote-change passes and how to update [RemotePollPolicy] from outcomes.
 * Unit-tested without Android lifecycle or network I/O.
 */
class RemoteChangeScheduler(
    var policy: RemotePollPolicy = RemotePollPolicy(),
) {
    var remoteChanged: Boolean = false
        private set

    private var baselineFingerprint: String? = null

    var lastPassAtMillis: Long? = null
        private set

    fun captureBaseline(fingerprint: String, nowMillis: Long) {
        baselineFingerprint = fingerprint
        remoteChanged = false
        policy = RemotePollPolicy()
        lastPassAtMillis = nowMillis
    }

    fun clear() {
        baselineFingerprint = null
        remoteChanged = false
        lastPassAtMillis = null
        policy = RemotePollPolicy()
    }

    data class PassResult(
        val outcome: RemotePollPolicy.Outcome,
        val remoteChanged: Boolean,
    )

    /**
     * @param suspended when true (vault locked, offline backoff, or app background without backup),
     *   no pass runs.
     */
    fun runPassIfDue(
        nowMillis: Long,
        force: Boolean,
        suspended: Boolean,
        fingerprintProvider: () -> String,
    ): PassResult? {
        if (suspended) return null
        val elapsedSec = lastPassAtMillis?.let { (nowMillis - it) / 1000 }
        if (!RemotePollPolicy.shouldRun(elapsedSec, force)) return null

        val outcome = try {
            val fingerprint = fingerprintProvider()
            val baseline = baselineFingerprint
            if (baseline == null) {
                captureBaseline(fingerprint, nowMillis)
                RemotePollPolicy.Outcome.UNCHANGED
            } else if (fingerprint == baseline) {
                RemotePollPolicy.Outcome.UNCHANGED
            } else {
                remoteChanged = true
                RemotePollPolicy.Outcome.CHANGED
            }
        } catch (_: Exception) {
            RemotePollPolicy.Outcome.FAILED
        }

        policy.note(outcome)
        lastPassAtMillis = nowMillis
        return PassResult(outcome, remoteChanged)
    }

    /** Delay until the next poll attempt. [Long.MAX_VALUE] means do not schedule wakeups. */
    fun delayMillis(
        vaultLocked: Boolean,
        treatAsOffline: Boolean,
        appInForeground: Boolean,
        backupSyncActive: Boolean,
    ): Long {
        if (vaultLocked || treatAsOffline) {
            return RemotePollPolicy.ERROR_CEILING_SECONDS * 1000L
        }
        if (!appInForeground && !backupSyncActive) {
            return Long.MAX_VALUE
        }
        return policy.intervalSeconds * 1000L
    }
}