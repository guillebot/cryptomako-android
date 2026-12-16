package net.gschimmel.cryptomako.vault

import java.io.File

object FixturePaths {
    fun interop(platform: String): File? {
        val roots = listOfNotNull(
            System.getenv("CRYPTOMAKO_FIXTURES_DIR")?.let { File(it, "interop/$platform") },
            System.getProperty("cryptomako.fixtures.dir")?.let { File(it, "interop/$platform") },
            File("/tmp/cryptomako/fixtures/interop/$platform"),
        )
        return roots.firstOrNull { File(it, "vault").isDirectory }
    }

    /** `fixtures/interop/<platform>/PASSWORD.txt` (see monorepo interop README). */
    fun interopPasswordFile(platform: String): File? {
        val root = interop(platform) ?: return null
        val candidate = File(root, "PASSWORD.txt")
        return candidate.takeIf { it.isFile }
    }

    /** Monorepo `fixtures/vault-share/v1.json` (see docs/vault-share-format.md). */
    fun vaultShareVectorsJson(): File? {
        val roots = listOfNotNull(
            System.getenv("CRYPTOMAKO_FIXTURES_DIR")?.let { File(it, "vault-share/v1.json") },
            System.getProperty("cryptomako.fixtures.dir")?.let { File(it, "vault-share/v1.json") },
            File("/tmp/cryptomako/fixtures/vault-share/v1.json"),
        )
        return roots.firstOrNull { it.isFile }
    }
}