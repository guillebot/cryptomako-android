package net.gschimmel.cryptomako.vault

import net.gschimmel.cryptomako.store.LocalFilesystemObjectStore
import net.gschimmel.cryptomako.store.ObjectStore
import org.cryptomator.cryptolib.api.Masterkey
import org.cryptomator.cryptolib.common.MasterkeyFileAccess
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.time.LocalDateTime
import java.util.Base64
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object VaultTestFixtures {
    fun writeNewVaultMetadata(vaultDir: File, passphrase: String) {
        val masterkey = Masterkey.generate(SecureRandom())
        val access = MasterkeyFileAccess(ByteArray(0), SecureRandom())
        val masterkeyFile = File(vaultDir, "masterkey.cryptomator")
        access.persist(masterkey, masterkeyFile.toPath(), passphrase, VaultSession.REQUIRED_FORMAT)

        val jti = UUID.randomUUID().toString()
        val payloadJson =
            """{"format":8,"shorteningThreshold":220,"cipherCombo":"SIV_CTRMAC","jti":"$jti"}"""
        val rawKey = masterkey.encoded
        val kid = Base64.getUrlEncoder().withoutPadding().encodeToString(rawKey.copyOfRange(0, 8))
        val headerJson = """{"alg":"HS256","kid":"$kid"}"""
        val jwt = signVaultJwt(headerJson, payloadJson, rawKey)
        File(vaultDir, "vault.cryptomator").writeText(jwt, StandardCharsets.UTF_8)
        masterkey.destroy()
    }

    fun openLocalSession(vaultDir: File, passphrase: String): VaultSession {
        val store = LocalFilesystemObjectStore(vaultDir)
        return VaultSession.unlock(store, passphrase)
    }

    fun openInMemorySession(passphrase: String = "test-pass"): VaultSession {
        val store = net.gschimmel.cryptomako.store.InMemoryObjectStore()
        writeVaultToStore(store, passphrase)
        return VaultSession.unlock(store, passphrase)
    }

    /** Writes vault metadata into any [ObjectStore] (unlock reads from there). */
    fun writeVaultToStore(store: ObjectStore, passphrase: String) {
        val vaultDir = File.createTempFile("cm-vault-meta-", null).apply { delete(); mkdirs() }
        try {
            writeNewVaultMetadata(vaultDir, passphrase)
            store.putObject("vault.cryptomator", File(vaultDir, "vault.cryptomator").readBytes())
            store.putObject("masterkey.cryptomator", File(vaultDir, "masterkey.cryptomator").readBytes())
        } finally {
            vaultDir.deleteRecursively()
        }
    }

    val fixedConflictTime: LocalDateTime = LocalDateTime.of(2026, 6, 1, 14, 30)

    private fun signVaultJwt(headerJson: String, payloadJson: String, rawKey: ByteArray): String {
        val signingInput = "${b64Url(headerJson)}.${b64Url(payloadJson)}"
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(rawKey, "HmacSHA256"))
        val sig = mac.doFinal(signingInput.toByteArray(StandardCharsets.US_ASCII))
        return "$signingInput.${b64Url(sig)}"
    }

    private fun b64Url(text: String): String = b64Url(text.toByteArray(StandardCharsets.UTF_8))

    private fun b64Url(bytes: ByteArray): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

}