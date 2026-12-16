package net.gschimmel.cryptomako.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LeaveNoTracesEraserTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun relativeVaultDir() {
        assertEquals("cryptomako${File.separator}abc123", LeaveNoTracesEraser.relativeVaultDir("abc123"))
    }

    @Test
    fun deletesVaultScopedTree() {
        val root = temp.newFolder("cache")
        val vaultKey = "deadbeef"
        val vaultDir = File(root, LeaveNoTracesEraser.relativeVaultDir(vaultKey))
        val secret = File(vaultDir, "downloads/secret.txt")
        secret.parentFile!!.mkdirs()
        secret.writeText("cleartext")
        assertTrue(secret.exists())

        val rel = LeaveNoTracesEraser.relativeVaultDir(vaultKey)
        File(root, rel).deleteRecursively()
        assertFalse(vaultDir.exists())
    }
}