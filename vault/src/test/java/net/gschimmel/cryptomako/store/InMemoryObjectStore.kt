package net.gschimmel.cryptomako.store

import java.util.concurrent.ConcurrentHashMap

/**
 * Map-backed [ObjectStore] for unit tests (no network). Honors [PutCondition] like S3
 * If-Match / If-None-Match on [putObjectIf].
 */
class InMemoryObjectStore : ObjectStore {
    private data class Entry(val bytes: ByteArray, val eTag: String)

    private val objects = ConcurrentHashMap<String, Entry>()

    override fun getObject(key: String): ByteArray =
        objects[key]?.bytes?.copyOf() ?: throw ObjectStoreException.NotFound(key)

    override fun headObject(key: String): ListedObject {
        val e = objects[key] ?: throw ObjectStoreException.NotFound(key)
        return ListedObject(key = key, size = e.bytes.size.toLong(), eTag = e.eTag)
    }

    override fun listImmediate(prefix: String): PrefixListing {
        val normalized = if (prefix.isEmpty() || prefix.endsWith("/")) prefix else "$prefix/"
        val objs = mutableListOf<ListedObject>()
        val prefixes = mutableSetOf<String>()
        for ((key, entry) in objects) {
            if (!key.startsWith(normalized)) continue
            val rest = key.removePrefix(normalized)
            if (rest.isEmpty()) continue
            val slash = rest.indexOf('/')
            if (slash < 0) {
                objs.add(ListedObject(key, entry.bytes.size.toLong(), entry.eTag))
            } else {
                prefixes.add(normalized + rest.substring(0, slash + 1))
            }
        }
        return PrefixListing(objects = objs, commonPrefixes = prefixes.sorted())
    }

    override fun putObject(key: String, data: ByteArray) {
        putObjectIf(key, data, PutCondition.NONE)
    }

    override fun putObjectIf(key: String, data: ByteArray, condition: PutCondition): String {
        if (condition != PutCondition.NONE) {
            ConditionalPut.checkByHead(this, key, condition)
        }
        val tag = ConditionalPut.memETag(data)
        objects[key] = Entry(data.copyOf(), tag)
        return tag
    }

    override fun copyObject(fromKey: String, toKey: String) {
        val bytes = getObject(fromKey)
        putObject(toKey, bytes)
    }

    override fun deleteObject(key: String) {
        if (objects.remove(key) == null) {
            throw ObjectStoreException.NotFound(key)
        }
    }

    fun seed(key: String, data: ByteArray) {
        putObject(key, data)
    }
}