package net.gschimmel.cryptomako.vault.remote

/**
 * Poll cadence while a vault stays unlocked (parity with macOS `RemotePollPolicy`).
 * 30 s after activity, stretching to 60 s while nothing changes; errors back off to 5 min.
 */
class RemotePollPolicy {
    var intervalSeconds: Int = BASE_INTERVAL_SECONDS
        private set

    private var unchangedStreak = 0

    enum class Outcome { CHANGED, UNCHANGED, FAILED }

    fun note(outcome: Outcome) {
        when (outcome) {
            Outcome.CHANGED -> {
                unchangedStreak = 0
                intervalSeconds = BASE_INTERVAL_SECONDS
            }
            Outcome.UNCHANGED -> {
                unchangedStreak++
                intervalSeconds = if (unchangedStreak >= 2) {
                    IDLE_INTERVAL_SECONDS
                } else {
                    BASE_INTERVAL_SECONDS
                }
            }
            Outcome.FAILED -> {
                intervalSeconds = minOf(
                    maxOf(intervalSeconds, BASE_INTERVAL_SECONDS) * 2,
                    ERROR_CEILING_SECONDS,
                )
            }
        }
    }

    fun noteActivity() {
        unchangedStreak = 0
        intervalSeconds = BASE_INTERVAL_SECONDS
    }

    companion object {
        const val BASE_INTERVAL_SECONDS = 30
        const val IDLE_INTERVAL_SECONDS = 60
        const val ERROR_CEILING_SECONDS = 300
        const val MINIMUM_GAP_SECONDS = 15
        const val APP_KEEP_ALIVE_SECONDS = 60

        fun shouldRun(elapsedSinceLastPassSeconds: Long?, force: Boolean): Boolean {
            if (force) return true
            if (elapsedSinceLastPassSeconds == null) return true
            return elapsedSinceLastPassSeconds >= MINIMUM_GAP_SECONDS
        }
    }
}