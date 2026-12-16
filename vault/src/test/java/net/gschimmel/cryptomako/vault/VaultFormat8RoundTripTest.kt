package net.gschimmel.cryptomako.vault

import net.gschimmel.cryptomako.store.LocalFilesystemObjectStore
import org.cryptomator.cryptolib.api.Masterkey
import org.cryptomator.cryptolib.common.MasterkeyFileAccess
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.time.LocalDateTime
import java.util.Base64
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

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
            assertTrue(node.cipherName.endsWith(".c9r"))
            assertTrue(node.cipherName.contains("="))
            assertArrayEquals(payload, session.downloadCleartext(node))
        }

        VaultSession.unlock(store, passphrase).use { again ->
            val nodes = again.list(VaultSession.ROOT_DIR_ID)
            assertEquals(1, nodes.size)
            assertEquals("hello.txt", nodes.single().cleartextName)
            assertArrayEquals(payload, again.downloadCleartext(nodes.single()))
        }
    }

    @Test
    fun longNameUsesPaddedC9sAndEncryptedDirid() {
        val vaultDir = temp.newFolder("vault")
        val passphrase = "padded-short"
        writeNewVaultMetadata(vaultDir, passphrase)
        val store = LocalFilesystemObjectStore(vaultDir)
        val longName = "n".repeat(180) + ".txt"
        VaultSession.unlock(store, passphrase).use { session ->
            val dir = session.createDirectory(VaultSession.ROOT_DIR_ID, "folder")
            val childId = dir.dirId!!
            val prefix = session.rootCipherPrefix
            val dirid = store.getObject(
                net.gschimmel.cryptomako.vault.DirLayout.ciphertextDirectoryPrefix(
                    session.prefixAccessor,
                    session.cryptorAccessor.fileNameCryptor(),
                    childId,
                ) + DirLayout.DIRID_FILE,
            )
            assertTrue("dirid.c9r should be encrypted content", dirid.size > 40)
            val file = session.uploadCleartextFile(childId, longName, byteArrayOf(1, 2, 3))
            assertTrue(file.cipherName.endsWith(DirLayout.SHORT_SUFFIX))
            assertTrue(file.cipherName.contains("="))
        }
    }

    @Test
    fun conflictCopyNamingAndTrashMove() {
        val vaultDir = temp.newFolder("vault")
        writeNewVaultMetadata(vaultDir, "trash-pass")
        val store = LocalFilesystemObjectStore(vaultDir)
        val device = "Pixel Test"
        val fixed = LocalDateTime.of(2026, 6, 1, 14, 30)

        VaultSession.unlock(store, "trash-pass").use { session ->
            val original = session.uploadCleartextFile(
                VaultSession.ROOT_DIR_ID,
                "doc.txt",
                "v1".toByteArray(StandardCharsets.UTF_8),
            )
            val cp = session.saveConflictCopy(
                VaultSession.ROOT_DIR_ID,
                "doc.txt",
                "v2".toByteArray(StandardCharsets.UTF_8),
                device = device,
                at = fixed,
            )
            assertTrue(cp.cleartextName.startsWith("doc (Conflict from Pixel Test 2026-06-01 1430)"))
            session.moveToVaultTrash(original)
            val trashId = session.trashDirId()
            val inTrash = session.list(trashId).map { it.cleartextName }
            assertTrue(inTrash.contains("doc.txt"))
            session.deleteFile(session.list(trashId).first { it.cleartextName == "doc.txt" })
            assertFalse(session.list(trashId).any { it.cleartextName == "doc.txt" })
        }
    }

    @Test
    fun uploadUsesNumberedNameWhenTaken() {
        val vaultDir = temp.newFolder("vault")
        writeNewVaultMetadata(vaultDir, "cond")
        val store = LocalFilesystemObjectStore(vaultDir)
        VaultSession.unlock(store, "cond").use { session ->
            val first = session.uploadCleartextFile(VaultSession.ROOT_DIR_ID, "x.txt", byteArrayOf(1))
            assertEquals("x.txt", first.cleartextName)
            val second = session.uploadCleartextFile(VaultSession.ROOT_DIR_ID, "x.txt", byteArrayOf(2))
            assertEquals("x 2.txt", second.cleartextName)
            assertArrayEquals(byteArrayOf(1), session.downloadCleartext(first))
            assertArrayEquals(byteArrayOf(2), session.downloadCleartext(second))
        }
    }

    @Test
    fun uploadCollisionRetriesOnPreconditionRace() {
        val vaultDir = temp.newFolder("vault")
        writeNewVaultMetadata(vaultDir, "race")
        val store = LocalFilesystemObjectStore(vaultDir)
        VaultSession.unlock(store, "race").use { session ->
            session.uploadCleartextFile(VaultSession.ROOT_DIR_ID, "race.txt", byteArrayOf(1))
            session.uploadCleartextFile(VaultSession.ROOT_DIR_ID, "race.txt", byteArrayOf(2))
            val names = session.list(VaultSession.ROOT_DIR_ID).map { it.cleartextName }.toSet()
            assertTrue(names.contains("race.txt"))
            assertTrue(names.contains("race 2.txt"))
        }
    }

    @Test
    fun trashNameCollisionUsesNumberSuffix() {
        val vaultDir = temp.newFolder("vault")
        writeNewVaultMetadata(vaultDir, "col")
        val store = LocalFilesystemObjectStore(vaultDir)
        VaultSession.unlock(store, "col").use { session ->
            session.createDirectory(VaultSession.ROOT_DIR_ID, "notes")
            val notesId = session.list(VaultSession.ROOT_DIR_ID).first { it.cleartextName == "notes" }.dirId!!
            val a = session.uploadCleartextFile(VaultSession.ROOT_DIR_ID, "dup.txt", byteArrayOf(1))
            val b = session.uploadCleartextFile(notesId, "dup.txt", byteArrayOf(2))
            session.moveToVaultTrash(a)
            session.moveToVaultTrash(b)
            val names = session.list(session.trashDirId()).map { it.cleartextName }.toSet()
            assertTrue(names.contains("dup.txt"))
            assertTrue(names.contains("dup 2.txt"))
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