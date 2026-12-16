package net.gschimmel.cryptomako.security

import android.content.Context
import net.gschimmel.cryptomako.vault.VaultNode
import java.io.File
import java.security.MessageDigest

/** Writes decrypted downloads under the vault-scoped cache (erased on lock when enabled). */
class VaultLocalCache(
    private val context: Context,
    private val vaultKey: String,
) {
    private val base: File
        get() = File(context.cacheDir, LeaveNoTracesEraser.relativeVaultDir(vaultKey))

    fun downloadFile(parentPath: String, node: VaultNode): File {
        val dir = File(base, "downloads/${sanitized(parentPath)}")
        dir.mkdirs()
        return File(dir, node.cleartextName)
    }

    fun writeDecrypted(parentPath: String, node: VaultNode, bytes: ByteArray): File {
        val file = downloadFile(parentPath, node)
        file.parentFile?.mkdirs()
        file.writeBytes(bytes)
        return file
    }

    private fun sanitized(path: String): String {
        val clean = path.ifEmpty { "/" }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(clean.toByteArray(Charsets.UTF_8))
        return digest.take(16).joinToString("") { "%02x".format(it) }
    }
}