package net.gschimmel.cryptomako.vault.remote

import net.gschimmel.cryptomako.vault.NodeKind
import net.gschimmel.cryptomako.vault.VaultNode

/** Version strings for remote-change fingerprints (aligned with CryptoMakoShared). */
object RemoteChangeDiff {
    fun fileVersion(name: String, eTag: String?, size: Long?): String =
        "f|${eTag ?: "-"}|${size?.toString() ?: "-"}|${nameHash(name)}"

    fun directoryVersion(name: String): String = "d|${nameHash(name)}"

    fun nameHash(name: String): String {
        var h = 0xcbf29ce484222325UL
        for (b in name.toByteArray(Charsets.UTF_8)) {
            h = h xor b.toULong()
            h = h * 0x00000100000001b3UL
        }
        return h.toString(16)
    }

    fun childVersions(nodes: List<VaultNode>): Map<String, String> = buildMap {
        for (node in nodes) {
            val id = when (node.kind) {
                NodeKind.DIRECTORY -> "d:${node.dirId ?: node.ciphertextKey}"
                NodeKind.FILE -> "f:${node.ciphertextKey}"
                NodeKind.SYMLINK -> continue
            }
            val version = when (node.kind) {
                NodeKind.DIRECTORY -> directoryVersion(node.cleartextName)
                NodeKind.FILE -> fileVersion(node.cleartextName, node.eTag, node.size)
                else -> continue
            }
            put(id, version)
        }
    }
}