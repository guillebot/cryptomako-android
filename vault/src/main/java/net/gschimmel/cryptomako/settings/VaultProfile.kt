package net.gschimmel.cryptomako.settings

import java.util.UUID

/** One saved vault entry (non-secrets); see [VaultSettings] and app secret store. */
data class VaultProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val settings: VaultSettings,
) {
    init {
        require(name.isNotBlank()) { "vault name required" }
    }
}