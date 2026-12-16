package net.gschimmel.cryptomako.vaultimport

import net.gschimmel.cryptomako.settings.VaultProfile
import net.gschimmel.cryptomako.settings.VaultProfilesStore
import net.gschimmel.cryptomako.share.UniqueVaultName
import net.gschimmel.cryptomako.share.VaultShareCodec
import net.gschimmel.cryptomako.share.VaultSharePayload
import java.util.UUID

object VaultImport {
    fun importPayload(raw: String, store: VaultProfilesStore): VaultProfile {
        val payload = VaultShareCodec.decode(raw)
        return addFromPayload(payload, store)
    }

    fun addFromPayload(payload: VaultSharePayload, store: VaultProfilesStore): VaultProfile {
        val existing = store.loadProfiles().map { it.name }
        val name = UniqueVaultName.allocate(payload.name, existing)
        val id = UUID.randomUUID().toString()
        val profile = VaultProfile(
            id = id,
            name = name,
            settings = payload.toVaultSettings(),
        )
        store.addProfile(profile)
        store.saveSecretKey(id, payload.secretAccessKey.toCharArray())
        store.saveVaultPassword(id, payload.vaultPassword.toCharArray())
        return profile
    }
}