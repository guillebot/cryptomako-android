package net.gschimmel.cryptomako.vault

import net.gschimmel.cryptomako.store.LocalFilesystemObjectStore
import org.cryptomator.cryptolib.api.Masterkey
import org.cryptomator.cryptolib.common.MasterkeyFileAccess
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Proves format-8 unlock, encrypt, and re-read still work after cryptolib / siv-mode upgrades.
 * Layout matches Cryptomator vault.cryptomator JWT + masterkey.cryptomator version 8.
 */
class VaultFormat8RoundTripTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun unlockUploadDownloadAndSecondSession() {
        val vaultDir = temp.newFolder("vault")
        val passphrase = "format8-round-trip"
        writeNewVaultMetadata(vaultDir, passphrase)

        val store = LocalFilesystemObjectStore(vaultDir)
        val payload = "CryptoMako format-8 round-trip".toByteArray(StandardCharsets.UTF_8)

        VaultSession.unlock(store, passphrase).use { session ->
            assertEquals(8, session.config.format)
            val node = session.uploadCleartextFile(
                parentDirId = VaultSession.ROOT_DIR_ID,
                cleartextName = "hello.txt",
                contents = payload,
            )
            assertArrayEquals(payload, session.downloadCleartext(node))
        }

        VaultSession.unlock(store, passphrase).use { again ->
            val nodes = again.list(VaultSession.ROOT_DIR_ID)
            assertEquals(1, nodes.size)
            assertEquals("hello.txt", nodes.single().cleartextName)
            assertArrayEquals(payload, again.downloadCleartext(nodes.single()))
        }
    }

    private fun writeNewVaultMetadata(vaultDir: File, passphrase: String) {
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

    private fun signVaultJwt(headerJson: String, payloadJson: String, rawKey: ByteArray): String {
        val signingInput =
            "${b64Url(headerJson)}.${b64Url(payloadJson)}"
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(rawKey, "HmacSHA256"))
        val sig = mac.doFinal(signingInput.toByteArray(StandardCharsets.US_ASCII))
        return "$signingInput.${b64Url(sig)}"
    }

    private fun b64Url(text: String): String =
        b64Url(text.toByteArray(StandardCharsets.UTF_8))

    private fun b64Url(bytes: ByteArray): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}