package net.gschimmel.cryptomako.security

import android.content.Context
import java.io.File

/** Removes this vault's decrypted copies and temp data from app storage roots. */
object LeaveNoTracesEraser {

    fun relativeVaultDir(vaultKey: String): String = "cryptomako${File.separator}$vaultKey"

    fun vaultStorageRoots(context: Context, vaultKey: String): List<File> {
        val rel = relativeVaultDir(vaultKey)
        return listOfNotNull(
            context.cacheDir,
            context.filesDir,
            context.externalCacheDir,
        ).map { File(it, rel) }
    }

    fun erase(context: Context, vaultKey: String): Int {
        var removed = 0
        for (dir in vaultStorageRoots(context, vaultKey)) {
            if (dir.exists()) {
                removed += dir.walkBottomUp().count { it.delete() }
            }
        }
        removed += sweepCryptoMakoTemps(context, vaultKey)
        return removed
    }

    private fun sweepCryptoMakoTemps(context: Context, vaultKey: String): Int {
        val marker = vaultKey.take(12)
        var n = 0
        for (root in listOfNotNull(context.cacheDir, context.externalCacheDir)) {
            for (child in root.listFiles().orEmpty()) {
                val name = child.name
                if (
                    (name.startsWith("cryptomako-") && name.contains(marker)) ||
                    name == "cryptomako-$vaultKey"
                ) {
                    if (child.deleteRecursively()) n++
                }
            }
        }
        return n
    }
}