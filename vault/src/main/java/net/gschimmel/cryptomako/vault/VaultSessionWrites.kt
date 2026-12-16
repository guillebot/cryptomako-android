package net.gschimmel.cryptomako.vault

import com.google.common.io.BaseEncoding
import net.gschimmel.cryptomako.store.ConditionalPut
import net.gschimmel.cryptomako.store.ObjectStoreException
import net.gschimmel.cryptomako.store.PutCondition
import java.nio.charset.StandardCharsets
import java.time.LocalDateTime
import java.util.UUID

/** Format-8 writers: padded names, encrypted dirid, conditional uploads, trash, conflicts. */
internal class VaultWriteContext(
    private val session: VaultSession,
) {
    private val store get() = session.storeAccessor
    private val cryptor get() = session.cryptorAccessor
    private val prefix get() = session.prefixAccessor
    private val config get() = session.config

    private val nameEncoding = BaseEncoding.base64Url()

    fun encryptFileName(cleartext: String, parentDirId: String): String {
        return cryptor.fileNameCryptor().encryptFilename(
            nameEncoding,
            cleartext,
            DirLayout.associatedData(parentDirId),
        ) + DirLayout.FILE_SUFFIX
    }

    fun put(key: String, data: ByteArray, cond: PutCondition = PutCondition.NONE): String {
        return try {
            ConditionalPut.putIf(store, key, data, cond)
        } catch (_: ObjectStoreException.PreconditionFailed) {
            throw VaultException.Conflict(key)
        }
    }

    fun encryptDirIdBackup(dirId: String): ByteArray {
        return session.encryptContentPublic(dirId.toByteArray(StandardCharsets.UTF_8))
    }

    fun createDirectory(parentDirId: String, cleartextName: String, skipExistsCheck: Boolean): VaultNode {
        val name = cleartextName.trim()
        if (name.isEmpty() || name.contains('/')) {
            throw VaultException.InvalidPath(cleartextName)
        }
        if (!skipExistsCheck) {
            session.list(parentDirId).firstOrNull {
                it.cleartextName == name && it.kind == NodeKind.DIRECTORY
            }?.let { return it }
        }

        val encName = try {
            encryptFileName(name, parentDirId)
        } catch (e: Exception) {
            throw VaultException.Io("encrypt directory name failed", e)
        }

        val parentPrefix = DirLayout.ciphertextDirectoryPrefix(prefix, cryptor.fileNameCryptor(), parentDirId)
        val shortened = encName.length > config.shorteningThreshold
        val displayCipherName = if (shortened) DirLayout.shortenedName(encName) else encName
        val folderKeyPrefix = "$parentPrefix$displayCipherName/"
        val dirMarkerKey = folderKeyPrefix + DirLayout.DIR_FILE
        val childDirId = UUID.randomUUID().toString()
        val idData = childDirId.toByteArray(StandardCharsets.UTF_8)
        val childPrefix = DirLayout.ciphertextDirectoryPrefix(prefix, cryptor.fileNameCryptor(), childDirId)
        val dirIdKey = childPrefix + DirLayout.DIRID_FILE
        val encryptedDirId = encryptDirIdBackup(childDirId)

        val effectiveDirId = try {
            if (shortened) {
                putCreateOrIgnore(folderKeyPrefix + DirLayout.NAME_FILE, encName.toByteArray(StandardCharsets.UTF_8))
            }
            adoptOrCreateDirMarker(dirMarkerKey, idData, childDirId)
        } catch (e: VaultException) {
            throw e
        } catch (e: ObjectStoreException) {
            throw VaultException.Io("createDirectory putObject failed for $name", e)
        }

        try {
            store.headObject(dirIdKey)
        } catch (_: ObjectStoreException.NotFound) {
            put(dirIdKey, encryptDirIdBackup(effectiveDirId))
        }

        return VaultNode(
            cleartextName = name,
            kind = NodeKind.DIRECTORY,
            cipherName = displayCipherName,
            parentDirId = parentDirId,
            dirId = effectiveDirId,
            ciphertextKey = dirMarkerKey,
        )
    }

    /** If `dir.c9r` already exists (race or orphaned marker), reuse its dir id instead of overwriting. */
    private fun adoptOrCreateDirMarker(dirMarkerKey: String, newIdData: ByteArray, fallbackDirId: String): String {
        return try {
            put(dirMarkerKey, newIdData, PutCondition.CREATE_ONLY)
            fallbackDirId
        } catch (_: VaultException.Conflict) {
            val existing = store.getObject(dirMarkerKey)
            val adopted = String(existing, StandardCharsets.UTF_8).trim()
            if (adopted.isEmpty()) {
                throw VaultException.Io("existing dir marker empty at $dirMarkerKey")
            }
            adopted
        }
    }

    private fun putCreateOrIgnore(key: String, data: ByteArray) {
        try {
            put(key, data, PutCondition.CREATE_ONLY)
        } catch (_: VaultException.Conflict) {
            // Another writer (or a previous partial create) already stored the long name.
        }
    }

    fun uploadCleartextFile(
        parentDirId: String,
        cleartextName: String,
        contents: ByteArray,
        cond: PutCondition,
    ): VaultNode {
        val baseName = cleartextName.trim()
        validateNewName(baseName, cleartextName, parentDirId, cond)

        if (cond.ifNoneMatch) {
            val taken = session.list(parentDirId).map { it.cleartextName }.toMutableSet()
            var n = 2
            var attempt = ConflictNaming.uniqueNameInFolder(baseName, taken)
            repeat(20) {
                try {
                    return uploadCleartextFileOnce(parentDirId, attempt, contents, PutCondition.CREATE_ONLY)
                } catch (_: VaultException.Conflict) {
                    taken.add(attempt)
                    attempt = ConflictNaming.numberedName(baseName, n++)
                }
            }
            throw VaultException.AlreadyExists(baseName)
        }

        return uploadCleartextFileOnce(parentDirId, baseName, contents, cond)
    }

    private fun uploadCleartextFileOnce(
        parentDirId: String,
        cleartextName: String,
        contents: ByteArray,
        cond: PutCondition,
    ): VaultNode {
        val name = cleartextName.trim()
        validateNewName(name, cleartextName, parentDirId, cond)

        val encName = try {
            encryptFileName(name, parentDirId)
        } catch (e: Exception) {
            throw VaultException.Io("encrypt filename failed", e)
        }

        val cipherBytes = session.encryptContentPublic(contents)
        val (ciphertextKey, displayCipherName) = resolvePutLocationForNewFile(parentDirId, name, encName)
        val etag = putFileCiphertext(parentDirId, encName, ciphertextKey, displayCipherName, cipherBytes, cond)

        return VaultNode(
            cleartextName = name,
            kind = NodeKind.FILE,
            cipherName = displayCipherName,
            parentDirId = parentDirId,
            ciphertextKey = ciphertextKey,
            size = cipherBytes.size.toLong(),
            eTag = etag,
        )
    }

  fun createOrOverwriteFile(
        parentDirId: String,
        cleartextName: String,
        contents: ByteArray,
        knownEtag: String?,
    ): VaultNode {
        val name = cleartextName.trim()
        if (name.isEmpty() || name.contains('/')) {
            throw VaultException.InvalidPath(cleartextName)
        }

        val encName = try {
            encryptFileName(name, parentDirId)
        } catch (e: Exception) {
            throw VaultException.Io("encrypt filename failed", e)
        }

        val cipherBytes = session.encryptContentPublic(contents)
        val existing = session.list(parentDirId).firstOrNull { it.cleartextName == name && it.kind == NodeKind.FILE }
        val cond = when {
            existing != null -> PutCondition(ifMatch = knownEtag ?: existing.eTag)
            else -> PutCondition.NONE
        }

        val (ciphertextKey, displayCipherName) = if (existing != null) {
            existing.ciphertextKey to existing.cipherName
        } else {
            resolvePutLocationForNewFile(parentDirId, name, encName)
        }

        val etag = try {
            putFileCiphertext(parentDirId, encName, ciphertextKey, displayCipherName, cipherBytes, cond)
        } catch (e: VaultException.Conflict) {
            throw e
        }
        for (shadow in existing?.shadows.orEmpty()) {
            try {
                session.deleteCiphertextEntry(shadow)
            } catch (_: VaultException) {
            }
        }
        return VaultNode(
            cleartextName = name,
            kind = NodeKind.FILE,
            cipherName = displayCipherName,
            parentDirId = parentDirId,
            ciphertextKey = ciphertextKey,
            size = cipherBytes.size.toLong(),
            eTag = etag,
        )
    }

    private fun validateNewName(name: String, raw: String, parentDirId: String, cond: PutCondition) {
        if (name.isEmpty() || name.contains('/')) {
            throw VaultException.InvalidPath(raw)
        }
        // Create-only relies on putIf (If-None-Match), not a separate listing check.
    }

    private fun resolvePutLocationForNewFile(
        parentDirId: String,
        cleartextName: String,
        encName: String,
    ): Pair<String, String> {
        val parentPrefix = DirLayout.ciphertextDirectoryPrefix(prefix, cryptor.fileNameCryptor(), parentDirId)
        return if (encName.length > config.shorteningThreshold) {
            val short = DirLayout.shortenedName(encName)
            val folder = "$parentPrefix$short/"
            (folder + DirLayout.CONTENTS_FILE) to short
        } else {
            (parentPrefix + encName) to encName
        }
    }

    private fun putFileCiphertext(
        parentDirId: String,
        encName: String,
        ciphertextKey: String,
        displayCipherName: String,
        cipherBytes: ByteArray,
        cond: PutCondition,
    ): String {
        val parentPrefix = DirLayout.ciphertextDirectoryPrefix(prefix, cryptor.fileNameCryptor(), parentDirId)
        val altKey = when {
            displayCipherName.endsWith(DirLayout.SHORT_SUFFIX) -> {
                val folder = ciphertextKey.removeSuffix(DirLayout.CONTENTS_FILE)
                NameEncoding.unpaddedC9sContentsKey("$folder/")
            }
            else -> NameEncoding.twinKey(ciphertextKey).ifEmpty { null }
        }
        val keyToUse = if (altKey != null) {
            try {
                store.headObject(altKey)
                altKey
            } catch (_: ObjectStoreException.NotFound) {
                ciphertextKey
            }
        } else {
            ciphertextKey
        }

        val etag = put(keyToUse, cipherBytes, cond)
        if (displayCipherName.endsWith(DirLayout.SHORT_SUFFIX)) {
            val folder = keyToUse.removeSuffix(DirLayout.CONTENTS_FILE)
            put(folder + DirLayout.NAME_FILE, encName.toByteArray(StandardCharsets.UTF_8))
        }
        return etag
    }

    fun saveConflictCopy(
        parentDirId: String,
        originalName: String,
        contents: ByteArray,
        device: String,
        at: LocalDateTime,
    ): VaultNode {
        for (n in 1..20) {
            val cpName = ConflictNaming.conflictName(originalName, device, at, n)
            try {
                return uploadCleartextFile(
                    parentDirId,
                    cpName,
                    contents,
                    PutCondition.CREATE_ONLY,
                )
            } catch (_: VaultException.Conflict) {
                continue
            } catch (_: VaultException.AlreadyExists) {
                continue
            }
        }
        throw VaultException.AlreadyExists(originalName)
    }

    fun moveToVaultTrash(node: VaultNode): VaultNode {
        val trashId = session.trashDirId()
        if (node.parentDirId == trashId || node.dirId == trashId) {
            return node
        }
        val taken = session.list(trashId).map { it.cleartextName }.toSet()
        val name = ConflictNaming.uniqueNameInFolder(node.cleartextName, taken)
        return rename(node, trashId, name)
    }

    fun rename(node: VaultNode, newParentDirId: String, newName: String): VaultNode {
        val name = newName.trim()
        if (name.isEmpty() || name.contains('/')) {
            throw VaultException.InvalidPath(newName)
        }
        if (node.parentDirId == newParentDirId && node.cleartextName == name) {
            return node
        }
        val encName = encryptFileName(name, newParentDirId)
        val parentPrefix = DirLayout.ciphertextDirectoryPrefix(prefix, cryptor.fileNameCryptor(), newParentDirId)
        val shortened = encName.length > config.shorteningThreshold
        val display = if (shortened) DirLayout.shortenedName(encName) else encName
        val folder = "$parentPrefix$display/"

        var moved = node.copy(
            cleartextName = name,
            parentDirId = newParentDirId,
            cipherName = display,
            shadows = emptyList(),
        )

        when (node.kind) {
            NodeKind.FILE, NodeKind.SYMLINK -> {
                val destKey = if (node.kind == NodeKind.FILE) {
                    if (shortened) folder + DirLayout.CONTENTS_FILE else parentPrefix + encName
                } else {
                    if (shortened) folder + DirLayout.SYMLINK_FILE else parentPrefix + encName
                }
                ConditionalPut.copyObject(store, node.ciphertextKey, destKey)
                if (shortened) {
                    put(folder + DirLayout.NAME_FILE, encName.toByteArray(StandardCharsets.UTF_8))
                }
                moved = moved.copy(ciphertextKey = destKey)
                session.deleteOldEntry(node, keepingKey = destKey)
                for (shadow in node.shadows) {
                    try {
                        session.deleteOldEntry(shadow, keepingKey = destKey)
                    } catch (_: VaultException) {
                    }
                }
            }
            NodeKind.DIRECTORY -> {
                val dirId = node.dirId ?: throw VaultException.NotADirectory(node.cleartextName)
                put(folder + DirLayout.DIR_FILE, dirId.toByteArray(StandardCharsets.UTF_8))
                if (shortened) {
                    put(folder + DirLayout.NAME_FILE, encName.toByteArray(StandardCharsets.UTF_8))
                }
                moved = moved.copy(ciphertextKey = folder + DirLayout.DIR_FILE, dirId = dirId)
                session.deleteOldEntry(node, keepingKey = folder + DirLayout.DIR_FILE)
            }
        }
        return moved
    }
}