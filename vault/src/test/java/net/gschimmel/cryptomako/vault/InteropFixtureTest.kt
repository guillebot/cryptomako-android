package net.gschimmel.cryptomako.vault

import net.gschimmel.cryptomako.store.LocalFilesystemObjectStore
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.charset.StandardCharsets

/**
 * Opens vaults written by other CryptoMako platforms and stock Cryptomator.
 * Fixture roots: [FixturePaths].
 */
class InteropFixtureTest {

    @Test
    fun linuxVault() = openCryptoMakoGolden("linux")

    @Test
    fun macosVault() = openCryptoMakoGolden("macos")

    @Test
    fun iosVault() = openCryptoMakoGolden("ios-vault")

    @Test
    fun unpaddedLegacyAndroidVault() = openCryptoMakoGolden("unpadded-names")

    @Test
    fun stockCryptomatorVault() = openStockCryptomator()

    private fun openCryptoMakoGolden(platform: String) {
        openWithExpectations(platform, GoldenFixtures.files, minFileCount = GoldenFixtures.files.size)
    }

    private fun openStockCryptomator() {
        val platform = "cryptomator"
        unlockFixture(platform).use { s ->
            assertFiles(s, platform, StockCryptomatorFixtures.files)
            for (dirPath in StockCryptomatorFixtures.directoryPaths) {
                val id = s.ensureDirectoryPath(dirPath.trimStart('/'))
                assertTrue("$platform dir $dirPath", id.isNotEmpty())
            }
            val longDirEntry = s.list(VaultSession.ROOT_DIR_ID)
                .first { it.cleartextName == StockCryptomatorFixtures.longDirLeaf && it.kind == NodeKind.DIRECTORY }
            assertTrue(
                "$platform long-dir .c9s padding",
                longDirEntry.cipherName.endsWith("=.c9s"),
            )
        }
    }

    private fun openWithExpectations(
        platform: String,
        expectedFiles: List<Pair<String, ByteArray>>,
        minFileCount: Int,
    ) {
        unlockFixture(platform).use { session ->
            assertFiles(session, platform, expectedFiles)
            val listed = session.listRecursive().filter { !it.endsWith('/') }
            assumeTrue(
                "$platform file count",
                listed.size >= minFileCount,
            )
        }
    }

    private fun assertFiles(
        session: VaultSession,
        platform: String,
        expectedFiles: List<Pair<String, ByteArray>>,
    ) {
        for ((path, expected) in expectedFiles) {
            val name = path.trimStart('/')
            val parts = name.split('/')
            val parentId = if (parts.size == 1) {
                VaultSession.ROOT_DIR_ID
            } else {
                session.ensureDirectoryPath(parts.dropLast(1).joinToString("/"))
            }
            val leaf = parts.last()
            val node = session.list(parentId).first { it.cleartextName == leaf && it.kind == NodeKind.FILE }
            assertArrayEquals("$platform $path", expected, session.downloadCleartext(node))
        }
    }

    private fun unlockFixture(platform: String): VaultSession {
        val root = FixturePaths.interop(platform)
        assumeTrue(
            "missing interop fixture $platform (set CRYPTOMAKO_FIXTURES_DIR or clone guillebot/cryptomako)",
            root != null,
        )
        val passFile = FixturePaths.interopPasswordFile(platform)
        assumeTrue("missing PASSWORD.txt for $platform", passFile != null)
        val passphrase = passFile!!.readText(StandardCharsets.UTF_8).trim()
        val vaultDir = File(root, "vault")
        assumeTrue("missing vault dir for $platform", vaultDir.isDirectory)
        val store = LocalFilesystemObjectStore(vaultDir)
        return VaultSession.unlock(store, passphrase)
    }
}