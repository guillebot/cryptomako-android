package net.gschimmel.cryptomako.security

import java.util.concurrent.atomic.AtomicInteger

/** Tracks in-flight vault PUTs so lock can wait before erasing local copies. */
object PendingUploads {
    private val inFlight = AtomicInteger(0)

    fun count(): Int = inFlight.get()

    fun <T> track(block: () -> T): T {
        inFlight.incrementAndGet()
        try {
            return block()
        } finally {
            inFlight.decrementAndGet()
        }
    }
}