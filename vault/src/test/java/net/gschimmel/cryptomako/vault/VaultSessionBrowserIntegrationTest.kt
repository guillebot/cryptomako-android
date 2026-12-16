package net.gschimmel.cryptomako.vault

import net.gschimmel.cryptomako.store.InMemoryObjectStore
import net.gschimmel.cryptomako.store.LocalFilesystemObjectStore
import net.gschimmel.cryptomako.store.ObjectStore
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.UUID

/**
 * File-browser / [VaultSession] layer (no DocumentsProvider on Android yet).
 * Uses [LocalFilesystemObjectStore] and [InMemoryObjectStore] only — no network.
 */
class VaultSessionBrowserIntegrationTest {

    @get:Rule
    val temp = TemporaryFolder()

    // --- Listing (root + nested, spaces, unicode, long .c9s) ---

    @Test
    fun listRootAndNestedFoldersThreeLevelsDeep() {
        withLocalSession { session ->
            val level1 = session.createDirectory(VaultSession.ROOT_DIR_ID, "projects")
            val level2 = session.createDirectory(level1.dirId!!, "2026")
            val level3 = session.createDirectory(level2.dirId!!, "release")
            session.uploadCleartextFile(
                level3.dirId!!,
                "notes.txt",
                "deep".toByteArray(StandardCharsets.UTF_8),
            )

            assertEquals(listOf("projects"), rootNames(session))
            assertEquals(listOf("2026"), childNames(session, level1.dirId!!))
            assertEquals(listOf("release"), childNames(session, level2.dirId!!))
            assertEquals(listOf("notes.txt"), childNames(session, level3.dirId!!))

            val paths = session.listRecursive()
            assertTrue(paths.contains("/projects/"))
            assertTrue(paths.contains("/projects/2026/"))
            assertTrue(paths.contains("/projects/2026/release/"))
            assertTrue(paths.contains("/projects/2026/release/notes.txt"))
        }
    }

    @Test
    fun listingIncludesSpacesUnicodeAndLongC9sNames() {
        withLocalSession { session ->
            val spaced = session.createDirectory(VaultSession.ROOT_DIR_ID, "my docs")
            session.uploadCleartextFile(
                spaced.dirId!!,
                "café résumé.pdf",
                byteArrayOf(0x01),
            )
            val unicodeDir = session.createDirectory(VaultSession.ROOT_DIR_ID, "日本語")
            session.uploadCleartextFile(unicodeDir.dirId!!, "file.txt", byteArrayOf(0x02))

            val longName = "x".repeat(200) + ".dat"
            session.uploadCleartextFile(VaultSession.ROOT_DIR_ID, longName, byteArrayOf(0x03))

            val longNode = session.list(VaultSession.ROOT_DIR_ID).first { it.cleartextName == longName }
            assertTrue(longNode.cipherName.endsWith(DirLayout.SHORT_SUFFIX))
            assertTrue(longNode.cipherName.contains("="))

            assertTrue(childNames(session, spaced.dirId!!).contains("café résumé.pdf"))
            assertEquals(listOf("file.txt"), childNames(session, unicodeDir.dirId!!))
        }
    }

    // --- Create / adopt existing ---

    @Test
    fun createDirectoryAdoptsExistingListedFolder() {
        withInMemorySession { session ->
            val first = session.createDirectory(VaultSession.ROOT_DIR_ID, "shared")
            val second = session.createDirectory(VaultSession.ROOT_DIR_ID, "shared")
            assertEquals(first.dirId, second.dirId)
            assertEquals(1, session.list(VaultSession.ROOT_DIR_ID).count { it.cleartextName == "shared" })
        }
    }

    @Test
    fun createDirectoryAdoptsExistingDirMarkerOnPreconditionConflict() {
        withInMemorySession { session ->
            val store = session.storeAccessor as InMemoryObjectStore
            val prepared = session.createDirectory(VaultSession.ROOT_DIR_ID, "marker-only")
            val markerKey = prepared.ciphertextKey
            val existingId = prepared.dirId!!
            session.deleteDirectoryPermanently(prepared, recursive = true)
            store.seed(markerKey, existingId.toByteArray(StandardCharsets.UTF_8))

            val adopted = session.createDirectory(VaultSession.ROOT_DIR_ID, "marker-only")
            assertEquals(existingId, adopted.dirId)
            assertEquals(markerKey, adopted.ciphertextKey)
        }
    }

    @Test
    fun ensureDirectoryPathReusesExistingSegments() {
        withLocalSession { session ->
            val id1 = session.ensureDirectoryPath("alpha/beta/gamma")
            val id2 = session.ensureDirectoryPath("alpha/beta/gamma")
            assertEquals(id1, id2)
        }
    }

    @Test
    fun uploadIfNoneMatchRaceUsesNumberedName() {
        withInMemorySession { session ->
            val first = session.uploadCleartextFile(VaultSession.ROOT_DIR_ID, "race.bin", byteArrayOf(1))
            val second = session.uploadCleartextFile(VaultSession.ROOT_DIR_ID, "race.bin", byteArrayOf(2))
            assertEquals("race 2.bin", second.cleartextName)
            assertArrayEquals(byteArrayOf(1), session.downloadCleartext(first))
            assertArrayEquals(byteArrayOf(2), session.downloadCleartext(second))
        }
    }

    // --- Rename ---

    @Test
    fun renameFileWithinRootAndIntoNestedFolder() {
        withLocalSession { session ->
            val original = session.uploadCleartextFile(
                VaultSession.ROOT_DIR_ID,
                "draft.txt",
                "body".toByteArray(StandardCharsets.UTF_8),
            )
            val renamed = session.rename(original, VaultSession.ROOT_DIR_ID, "final.txt")
            assertArrayEquals("body".toByteArray(StandardCharsets.UTF_8), session.downloadCleartext(renamed))
            assertFalse(rootNames(session).contains("draft.txt"))
            assertTrue(rootNames(session).contains("final.txt"))

            val folder = session.createDirectory(VaultSession.ROOT_DIR_ID, "inbox")
            val moved = session.rename(renamed, folder.dirId!!, "final.txt")
            assertEquals(folder.dirId, moved.parentDirId)
            assertEquals(listOf("final.txt"), childNames(session, folder.dirId!!))
        }
    }

    @Test
    fun renameDirectoryMovesOnlyDirMarkerKeepingChildren() {
        withLocalSession { session ->
            val notes = session.createDirectory(VaultSession.ROOT_DIR_ID, "notes")
            val todo = session.uploadCleartextFile(
                notes.dirId!!,
                "todo.md",
                "t".toByteArray(StandardCharsets.UTF_8),
            )
            val oldMarker = notes.ciphertextKey
            val renamed = session.rename(notes, VaultSession.ROOT_DIR_ID, "archive")
            assertEquals(notes.dirId, renamed.dirId)
            assertNotEquals(oldMarker, renamed.ciphertextKey)
            val still = session.list(renamed.dirId!!).first { it.cleartextName == "todo.md" }
            assertEquals(todo.ciphertextKey, still.ciphertextKey)
        }
    }

    // --- Delete / trash ---

    @Test
    fun deleteMovesFilesToCryptoMakoTrashWithNumberingOnCollision() {
        withLocalSession { session ->
            val a = session.uploadCleartextFile(VaultSession.ROOT_DIR_ID, "same.txt", byteArrayOf(1))
            val folder = session.createDirectory(VaultSession.ROOT_DIR_ID, "bin")
            val b = session.uploadCleartextFile(folder.dirId!!, "same.txt", byteArrayOf(2))
            session.deleteFile(a)
            session.deleteFile(b)
            val trashId = session.trashDirId()
            val trashNames = session.list(trashId).map { it.cleartextName }.toSet()
            assertTrue(trashNames.contains("same.txt"))
            assertTrue(trashNames.contains("same 2.txt"))
            assertTrue(rootNames(session).contains(VaultSession.TRASH_FOLDER_NAME))
        }
    }

    @Test
    fun deleteInsideTrashIsPermanent() {
        withLocalSession { session ->
            val file = session.uploadCleartextFile(VaultSession.ROOT_DIR_ID, "gone.txt", byteArrayOf(1))
            session.deleteFile(file)
            val trashId = session.trashDirId()
            val trashed = session.list(trashId).first { it.cleartextName == "gone.txt" }
            session.deleteFile(trashed)
            assertFalse(session.list(trashId).any { it.cleartextName == "gone.txt" })
        }
    }

    @Test
    fun deleteEmptyDirectoryMovesToTrash() {
        withLocalSession { session ->
            val dir = session.createDirectory(VaultSession.ROOT_DIR_ID, "empty-pkg")
            session.deleteDirectory(dir, recursive = false)
            val trashId = session.trashDirId()
            assertTrue(session.list(trashId).any { it.cleartextName == "empty-pkg" })
        }
    }

    @Test(expected = VaultException.DirectoryNotEmpty::class)
    fun deleteNonEmptyDirectoryWithoutRecursiveThrows() {
        withLocalSession { session ->
            val dir = session.createDirectory(VaultSession.ROOT_DIR_ID, "pkg")
            session.uploadCleartextFile(dir.dirId!!, "inside.txt", byteArrayOf(1))
            session.deleteDirectory(dir, recursive = false)
        }
    }

    // --- Conflict copies ---

    @Test
    fun conflictCopyNamingUsesDeviceAndTimestamp() {
        withLocalSession { session ->
            val device = "Pixel Test"
            session.uploadCleartextFile(
                VaultSession.ROOT_DIR_ID,
                "doc.txt",
                "v1".toByteArray(StandardCharsets.UTF_8),
            )
            val cp = session.saveConflictCopy(
                VaultSession.ROOT_DIR_ID,
                "doc.txt",
                "v2".toByteArray(StandardCharsets.UTF_8),
                device = device,
                at = VaultTestFixtures.fixedConflictTime,
            )
            assertEquals(
                "doc (Conflict from Pixel Test 2026-06-01 1430).txt",
                cp.cleartextName,
            )
        }
    }

    @Test
    fun noOverwriteUploadUsesNumberedNameWhenTaken() {
        withInMemorySession { session ->
            session.uploadCleartextFile(VaultSession.ROOT_DIR_ID, "x.txt", byteArrayOf(1))
            val second = session.uploadCleartextFile(VaultSession.ROOT_DIR_ID, "x.txt", byteArrayOf(2))
            assertEquals("x 2.txt", second.cleartextName)
        }
    }

    private fun withLocalSession(block: (VaultSession) -> Unit) {
        val vaultDir = temp.newFolder("vault")
        val pass = "browser-local-${UUID.randomUUID()}"
        VaultTestFixtures.writeNewVaultMetadata(vaultDir, pass)
        VaultTestFixtures.openLocalSession(vaultDir, pass).use(block)
    }

    private fun withInMemorySession(block: (VaultSession) -> Unit) {
        VaultTestFixtures.openInMemorySession().use(block)
    }

    private fun rootNames(session: VaultSession): List<String> =
        session.list(VaultSession.ROOT_DIR_ID).map { it.cleartextName }

    private fun childNames(session: VaultSession, dirId: String): List<String> =
        session.list(dirId).map { it.cleartextName }
}