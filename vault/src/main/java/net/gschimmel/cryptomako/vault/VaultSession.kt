package net.gschimmel.cryptomako.vault

import com.google.common.io.BaseEncoding
import net.gschimmel.cryptomako.store.ObjectStore
import net.gschimmel.cryptomako.store.ObjectStoreException
import net.gschimmel.cryptomako.store.PutCondition
import net.gschimmel.cryptomako.vault.remote.RemoteChangeDiff
import org.cryptomator.cryptolib.api.Cryptor
import org.cryptomator.cryptolib.api.CryptorProvider
import org.cryptomator.cryptolib.api.Masterkey
import org.cryptomator.cryptolib.common.DecryptingReadableByteChannel
import org.cryptomator.cryptolib.common.EncryptingWritableByteChannel
import org.cryptomator.cryptolib.common.MasterkeyFileAccess
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.channels.Channels
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.time.LocalDateTime
import java.util.UUID

/**
 * Unlocked format-8 Cryptomator vault backed by an [ObjectStore].
 * Passphrase and raw masterkey must never be logged.
 */
class VaultSession private constructor(
    val config: VaultConfig,
    private val store: ObjectStore,
    private val cryptor: Cryptor,
    private val masterkey: Masterkey,
    private val prefix: String,
) : AutoCloseable {

    private val writes = VaultWriteContext(this)

    internal val storeAccessor: ObjectStore get() = store
    internal val cryptorAccessor: Cryptor get() = cryptor
    internal val prefixAccessor: String get() = prefix

    @Volatile
    private var cachedTrashDirId: String? = null

    val rootCipherPrefix: String =
        DirLayout.ciphertextDirectoryPrefix(prefix, cryptor.fileNameCryptor(), ROOT_DIR_ID)

    fun list(dirId: String = ROOT_DIR_ID): List<VaultNode> {
        val dirPrefix = DirLayout.ciphertextDirectoryPrefix(prefix, cryptor.fileNameCryptor(), dirId)
        val listing = store.listImmediate(dirPrefix)
        val nodes = mutableListOf<VaultNode>()

        for (obj in listing.objects) {
            val name = relativeName(obj.key, dirPrefix)
            if (name.contains('/') || name.isEmpty() || name == DirLayout.DIRID_FILE) continue
            if (name.endsWith(DirLayout.FILE_SUFFIX)) {
                nodeForFileObject(name, dirId, obj.key, obj.size)?.let { nodes.add(it) }
            }
        }

        for (common in listing.commonPrefixes) {
            val name = relativeName(common, dirPrefix).trimEnd('/')
            if (name.contains('/') || name.isEmpty()) continue
            when {
                name.endsWith(DirLayout.FILE_SUFFIX) ->
                    nodeForDirectoryLike(name, dirId, common)?.let { nodes.add(it) }
                name.endsWith(DirLayout.SHORT_SUFFIX) ->
                    nodeForShortened(name, dirId, common)?.let { nodes.add(it) }
            }
        }
        return dedupeTwins(nodes).sortedBy { it.cleartextName.lowercase() }
    }

    internal fun trashDirId(): String {
        cachedTrashDirId?.let { return it }
        val existing = list(ROOT_DIR_ID).firstOrNull {
            it.kind == NodeKind.DIRECTORY && it.cleartextName == TRASH_FOLDER_NAME
        }?.dirId
        if (existing != null) {
            cachedTrashDirId = existing
            return existing
        }
        val created = writes.createDirectory(ROOT_DIR_ID, TRASH_FOLDER_NAME, skipExistsCheck = true)
        val id = created.dirId ?: throw VaultException.NotADirectory(TRASH_FOLDER_NAME)
        cachedTrashDirId = id
        return id
    }

    internal fun encryptContentPublic(cleartext: ByteArray): ByteArray = encryptContent(cleartext)

    /** Recursive cleartext paths like `/hello.txt`, `/notes/`, `/notes/todo.md`. */
    fun listRecursive(dirId: String = ROOT_DIR_ID, pathPrefix: String = ""): List<String> {
        val out = mutableListOf<String>()
        val nodes = list(dirId)
        for (node in nodes) {
            val path = "$pathPrefix/${node.cleartextName}"
            when (node.kind) {
                NodeKind.DIRECTORY -> {
                    out.add("$path/")
                    val childId = node.dirId ?: continue
                    out.addAll(listRecursive(childId, path))
                }
                NodeKind.FILE, NodeKind.SYMLINK -> out.add(path)
            }
        }
        return out.sorted()
    }

    private fun nodeForFileObject(name: String, parentDirId: String, key: String, size: Long): VaultNode? {
        val bare = name.removeSuffix(DirLayout.FILE_SUFFIX)
        val clear = decryptName(bare, parentDirId) ?: return null
        val meta = try {
            store.headObject(key)
        } catch (_: ObjectStoreException) {
            null
        }
        return VaultNode(
            cleartextName = clear,
            kind = NodeKind.FILE,
            cipherName = name,
            parentDirId = parentDirId,
            ciphertextKey = key,
            size = size,
            eTag = meta?.eTag,
        )
    }

    private fun nodeForDirectoryLike(name: String, parentDirId: String, folderPrefixRaw: String): VaultNode? {
        val folderPrefix = if (folderPrefixRaw.endsWith("/")) folderPrefixRaw else "$folderPrefixRaw/"
        val bare = name.removeSuffix(DirLayout.FILE_SUFFIX)
        val clear = decryptName(bare, parentDirId) ?: return null
        return classifyFolder(clear, name, parentDirId, folderPrefix)
    }

    private fun nodeForShortened(name: String, parentDirId: String, folderPrefixRaw: String): VaultNode? {
        val folderPrefix = if (folderPrefixRaw.endsWith("/")) folderPrefixRaw else "$folderPrefixRaw/"
        val nameBytes = try {
            store.getObject(folderPrefix + DirLayout.NAME_FILE)
        } catch (_: ObjectStoreException.NotFound) {
            return null
        }
        var longName = String(nameBytes, StandardCharsets.UTF_8).trim()
        if (longName.endsWith(DirLayout.FILE_SUFFIX)) {
            longName = longName.removeSuffix(DirLayout.FILE_SUFFIX)
        }
        val clear = decryptName(longName, parentDirId) ?: return null
        return classifyFolder(clear, name, parentDirId, folderPrefix)
    }

    private fun classifyFolder(
        clear: String,
        cipherName: String,
        parentDirId: String,
        folderPrefix: String,
    ): VaultNode? {
        try {
            val dirBytes = store.getObject(folderPrefix + DirLayout.DIR_FILE)
            val childId = String(dirBytes, StandardCharsets.UTF_8).trim()
            if (childId.isNotEmpty()) {
                return VaultNode(
                    cleartextName = clear,
                    kind = NodeKind.DIRECTORY,
                    cipherName = cipherName,
                    parentDirId = parentDirId,
                    dirId = childId,
                    ciphertextKey = folderPrefix + DirLayout.DIR_FILE,
                )
            }
        } catch (_: ObjectStoreException.NotFound) {
            // not a directory
        }
        try {
            val meta = store.headObject(folderPrefix + DirLayout.CONTENTS_FILE)
            return VaultNode(
                cleartextName = clear,
                kind = NodeKind.FILE,
                cipherName = cipherName,
                parentDirId = parentDirId,
                ciphertextKey = folderPrefix + DirLayout.CONTENTS_FILE,
                size = meta.size,
            )
        } catch (_: ObjectStoreException.NotFound) {
            // not a shortened file
        }
        try {
            store.headObject(folderPrefix + DirLayout.SYMLINK_FILE)
            return VaultNode(
                cleartextName = clear,
                kind = NodeKind.SYMLINK,
                cipherName = cipherName,
                parentDirId = parentDirId,
                ciphertextKey = folderPrefix + DirLayout.SYMLINK_FILE,
            )
        } catch (_: ObjectStoreException.NotFound) {
            return null
        }
    }

    private fun decryptName(cipherBare: String, dirId: String): String? {
        val enc = BaseEncoding.base64Url()
        val ad = DirLayout.associatedData(dirId)
        for (bare in listOf(cipherBare, NameEncoding.padBase64Url(cipherBare))) {
            try {
                return cryptor.fileNameCryptor().decryptFilename(enc, bare, ad)
            } catch (_: Exception) {
                // try next spelling
            }
        }
        return null
    }

    private fun dedupeTwins(nodes: MutableList<VaultNode>): List<VaultNode> {
        val index = LinkedHashMap<String, Int>()
        val out = mutableListOf<VaultNode>()
        for (n in nodes) {
            val key = "${n.kind}/${n.cleartextName}"
            val i = index[key]
            if (i == null) {
                index[key] = out.size
                out.add(n)
                continue
            }
            val keep = out[i]
            val drop = n
            val preferNew = prefersSpelling(n.cipherName, keep.cipherName)
            val (winner, loser) = if (preferNew) drop to keep else keep to drop
            out[i] = winner.copy(shadows = winner.shadows + loser + loser.shadows)
        }
        return out
    }

    /** Prefer padded encrypted spellings when both exist. */
    private fun prefersSpelling(a: String, b: String): Boolean {
        val aPad = a.contains('=')
        val bPad = b.contains('=')
        return when {
            aPad && !bPad -> true
            !aPad && bPad -> false
            else -> false
        }
    }

    private fun relativeName(key: String, prefix: String): String {
        return if (key.startsWith(prefix)) key.substring(prefix.length) else key
    }


    /**
     * Download ciphertext for [node] and decrypt to cleartext bytes.
     * Fail-closed: transport / auth errors propagate; never returns partial garbage as success.
     */
    fun downloadCleartext(node: VaultNode): ByteArray {
        if (node.kind != NodeKind.FILE) {
            throw VaultException.NotAFile(node.cleartextName)
        }
        if (node.ciphertextKey.isEmpty()) {
            throw VaultException.Io("missing ciphertext key for ${node.cleartextName}")
        }
        val ciphertext = try {
            store.getObject(node.ciphertextKey)
        } catch (e: ObjectStoreException) {
            throw VaultException.Io("download failed for ${node.cleartextName}", e)
        }
        return try {
            decryptContent(ciphertext)
        } catch (e: Exception) {
            throw VaultException.Io("decrypt failed for ${node.cleartextName}", e)
        }
    }

    /**
     * Encrypt a small cleartext file and PUT ciphertext via [ObjectStore].
     * Success only after [ObjectStore.putObject] completes (fail-closed).
     * Format-8 layout: `name.c9r`, or shortened `.c9s/` + `name.c9s` + `contents.c9r`.
     */
    fun uploadCleartextFile(
        parentDirId: String,
        cleartextName: String,
        contents: ByteArray,
    ): VaultNode =
        writes.uploadCleartextFile(parentDirId, cleartextName, contents, PutCondition.CREATE_ONLY)

    private fun encryptContent(cleartext: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        Channels.newChannel(out).use { writable ->
            EncryptingWritableByteChannel(writable, cryptor).use { enc ->
                val buf = ByteBuffer.wrap(cleartext)
                while (buf.hasRemaining()) {
                    enc.write(buf)
                }
            }
        }
        return out.toByteArray()
    }

    private fun decryptContent(ciphertext: ByteArray): ByteArray {
        ByteArrayInputStream(ciphertext).use { input ->
            Channels.newChannel(input).use { readable ->
                DecryptingReadableByteChannel(readable, cryptor, true).use { dec ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteBuffer.allocate(64 * 1024)
                    while (true) {
                        buf.clear()
                        val n = dec.read(buf)
                        if (n < 0) break
                        buf.flip()
                        out.write(buf.array(), buf.position(), buf.remaining())
                    }
                    return out.toByteArray()
                }
            }
        }
    }



    /**
     * Creates a directory in the vault. Durable only after remote put of `dir.c9r` + `dirid.c9r`.
     * Fail-closed: both puts must succeed.
     */
    fun createDirectory(
        parentDirId: String,
        cleartextName: String,
        skipExistsCheck: Boolean = false,
    ): VaultNode = writes.createDirectory(parentDirId, cleartextName, skipExistsCheck)

    /**
     * Ensures `/a/b/c` exists as directories; returns the dirId of the leaf.
     * Empty / blank path → root dir id.
     */
    fun ensureDirectoryPath(cleartextPath: String): String {
        val parts = cleartextPath.split('/')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "." }
        var parentDirId = ROOT_DIR_ID
        for (part in parts) {
            val kids = list(parentDirId)
            val existing = kids.firstOrNull { it.kind == NodeKind.DIRECTORY && it.cleartextName == part }
            if (existing?.dirId != null) {
                parentDirId = existing.dirId
                continue
            }
            val created = createDirectory(parentDirId = parentDirId, cleartextName = part)
            parentDirId = created.dirId
                ?: throw VaultException.NotADirectory(part)
        }
        return parentDirId
    }

    /**
     * Encrypt cleartext and PUT ciphertext (overwrites same cleartext name).
     * Success only after [ObjectStore.putObject] completes (fail-closed).
     */
    fun createOrOverwriteFile(
        parentDirId: String,
        cleartextName: String,
        contents: ByteArray,
        knownEtag: String? = null,
    ): VaultNode = writes.createOrOverwriteFile(parentDirId, cleartextName, contents, knownEtag)

    fun saveConflictCopy(
        parentDirId: String,
        originalName: String,
        contents: ByteArray,
        device: String = DeviceName.forTests(),
        at: LocalDateTime = LocalDateTime.now(),
    ): VaultNode = writes.saveConflictCopy(parentDirId, originalName, contents, device, at)

    fun moveToVaultTrash(node: VaultNode): VaultNode = writes.moveToVaultTrash(node)

    /** Rename or move a file, symlink, or directory (folder renames move only the `dir.c9r` marker). */
    fun rename(node: VaultNode, newParentDirId: String, newName: String): VaultNode =
        writes.rename(node, newParentDirId, newName)


    /**
     * Delete a file’s remote ciphertext (ObjectStore only). Never touches SAF/local source.
     * Fail-closed on the primary ciphertext object; shortened `name.c9s` is best-effort.
     */
    /** Moves into [TRASH_FOLDER_NAME]; permanent only when already in trash. */
    fun deleteFile(node: VaultNode) {
        if (node.kind != NodeKind.FILE && node.kind != NodeKind.SYMLINK) {
            throw VaultException.NotAFile(node.cleartextName)
        }
        if (isInTrash(node)) {
            deleteFilePermanently(node)
            return
        }
        moveToVaultTrash(node)
    }

    /** Sync / rename cleanup: removes ciphertext without trash. */
    fun deleteFilePermanently(node: VaultNode) {
        deleteCiphertextEntry(node)
        for (shadow in node.shadows) {
            try {
                deleteCiphertextEntry(shadow)
            } catch (_: VaultException) {
            }
        }
    }

    internal fun deleteCiphertextEntry(node: VaultNode) {
        if (node.kind != NodeKind.FILE && node.kind != NodeKind.SYMLINK) {
            throw VaultException.NotAFile(node.cleartextName)
        }
        if (node.ciphertextKey.isEmpty()) {
            throw VaultException.Io("delete missing ciphertext key for ${node.cleartextName}")
        }
        try {
            if (node.cipherName.endsWith(DirLayout.SHORT_SUFFIX)) {
                val folder = node.ciphertextKey
                    .removeSuffix(DirLayout.CONTENTS_FILE)
                    .removeSuffix(DirLayout.SYMLINK_FILE)
                try {
                    store.deleteObject(folder + DirLayout.NAME_FILE)
                } catch (_: ObjectStoreException.NotFound) {
                } catch (_: ObjectStoreException) {
                }
                store.deleteObject(node.ciphertextKey)
            } else {
                store.deleteObject(node.ciphertextKey)
            }
        } catch (e: ObjectStoreException) {
            throw VaultException.Io("delete failed for ${node.cleartextName}", e)
        }
    }

    internal fun deleteOldEntry(node: VaultNode, keepingKey: String) {
        if (node.ciphertextKey == keepingKey) return
        try {
            deleteCiphertextEntry(node)
        } catch (_: VaultException) {
        }
        if (node.cipherName.endsWith(DirLayout.SHORT_SUFFIX)) {
            val folder = node.ciphertextKey.substringBeforeLast('/')
            try {
                store.deleteObject("$folder/${DirLayout.NAME_FILE}")
            } catch (_: ObjectStoreException) {
            }
        }
    }

    private fun isInTrash(node: VaultNode): Boolean {
        val trashId = try {
            cachedTrashDirId ?: list(ROOT_DIR_ID).firstOrNull {
                it.cleartextName == TRASH_FOLDER_NAME && it.kind == NodeKind.DIRECTORY
            }?.dirId
        } catch (_: VaultException) {
            null
        }
        return trashId != null && node.parentDirId == trashId
    }

    /**
     * Delete a directory marker (and optionally children) from the remote ObjectStore.
     * Never touches SAF/local source. Fail-closed on required deletes.
     */
    fun deleteDirectory(node: VaultNode, recursive: Boolean = false) {
        if (node.kind != NodeKind.DIRECTORY || node.dirId == null) {
            throw VaultException.NotADirectory(node.cleartextName)
        }
        if (node.cleartextName == TRASH_FOLDER_NAME && node.parentDirId == ROOT_DIR_ID) {
            throw VaultException.DirectoryNotEmpty(TRASH_FOLDER_NAME)
        }
        val dirId = node.dirId
        if (!recursive && list(dirId).isNotEmpty()) {
            throw VaultException.DirectoryNotEmpty(node.cleartextName)
        }
        if (isInTrash(node)) {
            deleteDirectoryPermanently(node, recursive = true)
            return
        }
        moveToVaultTrash(node)
    }

    fun deleteDirectoryPermanently(node: VaultNode, recursive: Boolean = false) {
        if (node.kind != NodeKind.DIRECTORY || node.dirId == null) {
            throw VaultException.NotADirectory(node.cleartextName)
        }
        val dirId = node.dirId
        val children = list(dirId)
        if (children.isNotEmpty()) {
            if (!recursive) {
                throw VaultException.DirectoryNotEmpty(node.cleartextName)
            }
            for (child in children) {
                when (child.kind) {
                    NodeKind.FILE, NodeKind.SYMLINK -> deleteFilePermanently(child)
                    NodeKind.DIRECTORY -> deleteDirectoryPermanently(child, recursive = true)
                }
            }
        }
        try {
            if (node.ciphertextKey.isNotEmpty()) {
                store.deleteObject(node.ciphertextKey)
                if (node.cipherName.endsWith(DirLayout.SHORT_SUFFIX)) {
                    val folder = node.ciphertextKey.removeSuffix(DirLayout.DIR_FILE)
                    try {
                        store.deleteObject(folder + DirLayout.NAME_FILE)
                    } catch (_: ObjectStoreException.NotFound) {
                    } catch (_: ObjectStoreException) {
                    }
                }
            }
            for (shadow in node.shadows) {
                try {
                    deleteOldEntry(shadow, keepingKey = node.ciphertextKey)
                } catch (_: VaultException) {
                }
            }
            val childPrefix = DirLayout.ciphertextDirectoryPrefix(prefix, cryptor.fileNameCryptor(), dirId)
            try {
                store.deleteObject(childPrefix + DirLayout.DIRID_FILE)
            } catch (_: ObjectStoreException.NotFound) {
            }
        } catch (e: ObjectStoreException) {
            throw VaultException.Io("deleteDirectory failed for ${node.cleartextName}", e)
        }
    }

    /**
     * Read-only fingerprint of `vault.cryptomator` (ETag|size) for connectivity probes.
     */
    fun vaultMetadataFingerprint(): String {
        val head = store.headObject(prefix + VAULT_CONFIG_NAME)
        return "${head.eTag ?: ""}|${head.size}"
    }

    /**
     * Stable digest of remote listing state (metadata + recursive cleartext paths with versions).
     */
    fun remoteListingFingerprint(): String {
        val lines = mutableListOf("meta=${vaultMetadataFingerprint()}")
        fun walk(dirId: String, pathPrefix: String) {
            for (node in list(dirId)) {
                val path = if (pathPrefix.isEmpty()) {
                    "/${node.cleartextName}"
                } else {
                    "$pathPrefix/${node.cleartextName}"
                }
                when (node.kind) {
                    NodeKind.DIRECTORY -> {
                        lines.add(
                            "$path=${RemoteChangeDiff.directoryVersion(node.cleartextName)}",
                        )
                        node.dirId?.let { walk(it, path) }
                    }
                    NodeKind.FILE -> {
                        lines.add(
                            "$path=${
                                RemoteChangeDiff.fileVersion(
                                    node.cleartextName,
                                    node.eTag,
                                    node.size,
                                )
                            }",
                        )
                    }
                    NodeKind.SYMLINK -> {}
                }
            }
        }
        walk(ROOT_DIR_ID, "")
        return lines.sorted().joinToString("\n")
    }

    @Volatile
    private var closed: Boolean = false

    override fun close() {
        if (closed) return
        closed = true
        try {
            cryptor.destroy()
        } finally {
            masterkey.destroy()
        }
    }

    companion object {
        const val TRASH_FOLDER_NAME: String = "CryptoMako Trash"
        const val ROOT_DIR_ID: String = ""
        const val REQUIRED_FORMAT: Int = 8
        private const val VAULT_CONFIG_NAME = "vault.cryptomator"
        private const val MASTERKEY_NAME = "masterkey.cryptomator"

        /**
         * Unlock a format-8 vault. Rejects other formats. Wrong passphrase and corrupt vault
         * both surface as [VaultException.UnlockFailed] (fail closed; do not distinguish in logs).
         */
        @JvmStatic
        fun unlock(
            store: ObjectStore,
            passphrase: CharSequence,
            prefix: String = "",
        ): VaultSession {
            val normalizedPrefix = when {
                prefix.isEmpty() -> ""
                prefix.endsWith("/") -> prefix
                else -> "$prefix/"
            }

            val jwtData = try {
                store.getObject(normalizedPrefix + VAULT_CONFIG_NAME)
            } catch (_: ObjectStoreException.NotFound) {
                throw VaultException.MissingVaultConfig()
            }
            val jwt = String(jwtData, StandardCharsets.UTF_8).trim()
            if (jwt.isEmpty()) throw VaultException.MissingVaultConfig()

            val unverified = try {
                VaultJwt.decodeUnverified(jwt).second
            } catch (e: VaultException) {
                throw VaultException.UnlockFailed(e)
            }
            if (unverified.format != REQUIRED_FORMAT) {
                throw VaultException.UnsupportedFormat(unverified.format)
            }

            val masterData = try {
                store.getObject(normalizedPrefix + MASTERKEY_NAME)
            } catch (_: ObjectStoreException.NotFound) {
                throw VaultException.MissingMasterkey()
            }

            val masterkeyFileAccess = MasterkeyFileAccess(ByteArray(0), SecureRandom())
            val masterkey: Masterkey = try {
                masterkeyFileAccess.load(ByteArrayInputStream(masterData), passphrase)
            } catch (e: Exception) {
                throw VaultException.UnlockFailed(e)
            }

            try {
                val headerKid = VaultJwt.decodeUnverified(jwt).first.kid
                val payload = try {
                    VaultJwt.verify(jwt, masterkey.encoded)
                } catch (e: Exception) {
                    masterkey.destroy()
                    throw VaultException.UnlockFailed(e)
                }
                if (payload.format != REQUIRED_FORMAT) {
                    masterkey.destroy()
                    throw VaultException.UnsupportedFormat(payload.format)
                }

                val scheme = try {
                    CryptorProvider.Scheme.valueOf(payload.cipherCombo)
                } catch (_: IllegalArgumentException) {
                    masterkey.destroy()
                    throw VaultException.UnsupportedCipherCombo(payload.cipherCombo)
                }

                val cryptor = try {
                    CryptorProvider.forScheme(scheme).provide(masterkey, SecureRandom())
                } catch (e: Exception) {
                    masterkey.destroy()
                    throw VaultException.UnlockFailed(e)
                }

                val config = VaultConfig(
                    format = payload.format,
                    shorteningThreshold = payload.shorteningThreshold ?: 220,
                    cipherCombo = payload.cipherCombo,
                    jti = payload.jti,
                    kid = headerKid,
                )
                return VaultSession(config, store, cryptor, masterkey, normalizedPrefix)
            } catch (e: VaultException) {
                throw e
            } catch (e: Exception) {
                masterkey.destroy()
                throw VaultException.UnlockFailed(e)
            }
        }
    }
}
