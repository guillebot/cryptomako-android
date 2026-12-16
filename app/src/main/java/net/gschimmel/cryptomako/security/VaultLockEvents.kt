package net.gschimmel.cryptomako.security

import java.util.concurrent.CopyOnWriteArrayList

/** Notified when the user locks the app / all vaults. */
object VaultLockEvents {
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    fun addListener(listener: () -> Unit): () -> Unit {
        listeners.add(listener)
        return { listeners.remove(listener) }
    }

    fun notifyLocked() {
        for (l in listeners) {
            runCatching { l() }
        }
    }
}