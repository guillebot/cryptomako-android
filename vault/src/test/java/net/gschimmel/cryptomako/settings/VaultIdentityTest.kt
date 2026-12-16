package net.gschimmel.cryptomako.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class VaultIdentityTest {

    @Test
    fun stableKeyForSameSettings() {
        val a = VaultSettings(localVaultPath = "/data/vault", storageMode = VaultSettings.StorageMode.LOCAL)
        val b = a.copy()
        assertEquals(VaultIdentity.key(a), VaultIdentity.key(b))
    }

    @Test
    fun differentPathsDifferentKeys() {
        val a = VaultSettings(localVaultPath = "/a", storageMode = VaultSettings.StorageMode.LOCAL)
        val b = VaultSettings(localVaultPath = "/b", storageMode = VaultSettings.StorageMode.LOCAL)
        assertNotEquals(VaultIdentity.key(a), VaultIdentity.key(b))
    }
}