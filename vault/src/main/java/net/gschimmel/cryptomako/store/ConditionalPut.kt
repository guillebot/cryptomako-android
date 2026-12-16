package net.gschimmel.cryptomako.store

import java.security.MessageDigest

/**
 * Upload with optional S3 preconditions; falls back to a HEAD check when the
 * [ObjectStore] has no native conditional PUT (local filesystem, SAF-backed paths).
 *
 * See [docs/conditional-uploads.md](file:../../../docs/conditional-uploads.md).
 */
object ConditionalPut {
    @Throws(ObjectStoreException::class)
    fun putIf(store: ObjectStore, key: String, data: ByteArray, cond: PutCondition): String {
        if (cond == PutCondition.NONE) {
            store.putObject(key, data)
            return etagAfterPut(store, key, data)
        }
        return try {
            store.putObjectIf(key, data, cond)
        } catch (_: ObjectStoreException.Unsupported) {
            checkByHead(store, key, cond)
            store.putObject(key, data)
            etagAfterPut(store, key, data)
        }
    }

    @Throws(ObjectStoreException::class)
    fun checkByHead(store: ObjectStore, key: String, cond: PutCondition) {
        if (cond == PutCondition.NONE) return
        val exists = try {
            store.headObject(key)
            true
        } catch (_: ObjectStoreException.NotFound) {
            false
        }
        if (cond.ifNoneMatch) {
            if (exists) throw ObjectStoreException.PreconditionFailed(key)
            return
        }
        val expected = cond.ifMatch?.let(::normalizeEtag) ?: return
        if (!exists) throw ObjectStoreException.PreconditionFailed(key)
        val actual = normalizeEtag(store.headObject(key).eTag ?: "")
        if (actual != expected) throw ObjectStoreException.PreconditionFailed(key)
    }

    fun normalizeEtag(etag: String): String {
        var t = etag.trim()
        if (t.startsWith("W/")) t = t.substring(2)
        return t.trim('"')
    }

    fun localETag(size: Long, lastModified: Long): String =
        "local-$size-$lastModified"

    fun memETag(data: ByteArray): String {
        val digest = MessageDigest.getInstance("MD5").digest(data)
        return digest.joinToString("") { b -> "%02x".format(b) }
    }

    private fun etagAfterPut(store: ObjectStore, key: String, data: ByteArray): String {
        return try {
            store.headObject(key).eTag ?: memETag(data)
        } catch (_: ObjectStoreException) {
            memETag(data)
        }
    }

    @Throws(ObjectStoreException::class)
    fun copyObject(store: ObjectStore, fromKey: String, toKey: String) {
        try {
            store.copyObject(fromKey, toKey)
        } catch (_: ObjectStoreException.Unsupported) {
            val bytes = store.getObject(fromKey)
            store.putObject(toKey, bytes)
        }
    }
}