package net.gschimmel.cryptomako.settings

import java.security.MessageDigest

/** Stable per-vault key for on-device cache paths (never contains secrets). */
object VaultIdentity {
    fun key(settings: VaultSettings): String {
        val raw = if (settings.isLocal) {
            settings.localVaultPath.trim()
        } else {
            "${settings.endpoint.trim()}|${settings.bucket.trim()}|${settings.normalizedPrefix}"
        }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}