package net.gschimmel.cryptomako.vault

import net.gschimmel.cryptomako.store.LocalFilesystemObjectStore
import org.junit.Assert.assertArrayEquals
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
    fun linuxVault() = openPlatform("linux")

    @Test
    fun macosVault() = openPlatform("macos")

    @Test
    fun iosVault() = openPlatform("ios-vault")

    @Test
    fun stockCryptomatorVault() = openPlatform("cryptomator")

    @Test
    fun unpaddedLegacyAndroidVault() = openPlatform("unpadded-names")

    private fun openPlatform(platform: String) {
        val root = FixturePaths.interop(platform)
        assumeTrue(
            "missing interop fixture $platform (set CRYPTOMAKO_FIXTURES_DIR or clone guillebot/cryptomako)",
            root != null,
        )
        val passFile = File(root!!.parentFile, "PASSWORD.txt")
        assumeTrue("missing PASSWORD.txt for $platform", passFile.isFile)
        val passphrase = passFile.readText(StandardCharsets.UTF_8).trim()
        val vaultDir = File(root, "vault")
        assumeTrue("missing vault dir for $platform", vaultDir.isDirectory)

        val store = LocalFilesystemObjectStore(vaultDir)
        VaultSession.unlock(store, passphrase).use { session ->
            for ((path, expected) in GoldenFixtures.files) {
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
            val listed = session.listRecursive().filter { !it.endsWith('/') }
            assumeTrue(
                "$platform file count",
                listed.size >= GoldenFixtures.files.size,
            )
        }
    }
}