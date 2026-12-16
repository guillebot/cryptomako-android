package net.gschimmel.cryptomako.share

import com.google.gson.Gson
import java.util.Base64
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import java.nio.charset.StandardCharsets

/**
 * `cryptomako-vault:1:` + base64url (no padding) of UTF-8 JSON.
 *
 * JSON keys are written in a fixed order for cross-platform byte compatibility with
 * macOS / iOS CryptoMako.
 */
object VaultShareCodec {
    const val URI_PREFIX = "cryptomako-vault:1:"

    private val gson = Gson()

    fun encode(payload: VaultSharePayload): String {
        val json = linkedJson(payload)
        val bytes = gson.toJson(json).toByteArray(StandardCharsets.UTF_8)
        val b64 = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        return URI_PREFIX + b64
    }

    fun decode(
        raw: String,
        defaultRegion: String = VaultShareDefaults.REGION,
        defaultPathStyle: Boolean = VaultShareDefaults.PATH_STYLE,
        defaultPrefix: String = VaultShareDefaults.PREFIX,
    ): VaultSharePayload {
        val trimmed = raw.trim()
        if (!trimmed.startsWith(URI_PREFIX)) {
            throw VaultShareException("Not a CryptoMako vault share link (expected prefix $URI_PREFIX)")
        }
        val b64 = trimmed.removePrefix(URI_PREFIX)
        if (b64.isEmpty()) {
            throw VaultShareException("Share link is missing the encoded payload")
        }
        val jsonBytes = decodeBase64UrlLenient(b64)
        val root = JsonParser.parseString(String(jsonBytes, StandardCharsets.UTF_8))
        if (!root.isJsonObject) {
            throw VaultShareException("Share payload must be a JSON object")
        }
        val obj = root.asJsonObject

        val version = intField(obj, "v") ?: throw VaultShareException("Missing version field \"v\"")
        if (version != 1) {
            throw VaultShareException("Unsupported share version $version (require 1)")
        }

        val name = stringField(obj, "name") ?: throw VaultShareException("Missing vault name")
        val endpoint = stringField(obj, "endpoint") ?: throw VaultShareException("Missing endpoint")
        val bucket = stringField(obj, "bucket") ?: throw VaultShareException("Missing bucket")
        val accessKeyId = stringField(obj, "accessKeyId") ?: throw VaultShareException("Missing access key id")
        val secretAccessKey =
            stringField(obj, "secretAccessKey") ?: throw VaultShareException("Missing secret access key")
        val vaultPassword =
            stringField(obj, "vaultPassword") ?: throw VaultShareException("Missing vault password")

        val region = stringField(obj, "region")?.takeIf { it.isNotEmpty() } ?: defaultRegion
        val prefix = stringField(obj, "prefix") ?: defaultPrefix
        val pathStyle = when (val el = obj.get("pathStyle")) {
            null, com.google.gson.JsonNull.INSTANCE -> defaultPathStyle
            is JsonPrimitive -> when {
                el.isBoolean -> el.asBoolean
                el.isString -> el.asString.equals("true", ignoreCase = true)
                else -> defaultPathStyle
            }
            else -> defaultPathStyle
        }

        return VaultSharePayload(
            name = name,
            endpoint = endpoint,
            region = region,
            bucket = bucket,
            prefix = prefix,
            pathStyle = pathStyle,
            accessKeyId = accessKeyId,
            secretAccessKey = secretAccessKey,
            vaultPassword = vaultPassword,
        )
    }

    private fun linkedJson(p: VaultSharePayload): JsonObject {
        val o = JsonObject()
        o.add("v", JsonPrimitive(1))
        o.addProperty("name", p.name)
        o.addProperty("endpoint", p.endpoint)
        o.addProperty("region", p.region)
        o.addProperty("bucket", p.bucket)
        o.addProperty("prefix", p.prefix)
        o.addProperty("pathStyle", p.pathStyle)
        o.addProperty("accessKeyId", p.accessKeyId)
        o.addProperty("secretAccessKey", p.secretAccessKey)
        o.addProperty("vaultPassword", p.vaultPassword)
        return o
    }

    private fun stringField(obj: JsonObject, key: String): String? {
        val el = obj.get(key) ?: return null
        if (el.isJsonNull) return null
        return el.asString
    }

    private fun intField(obj: JsonObject, key: String): Int? {
        val el = obj.get(key) ?: return null
        if (el.isJsonNull) return null
        return el.asInt
    }

    /** Accepts standard or URL-safe base64, with or without `=` padding. */
    fun decodeBase64UrlLenient(b64: String): ByteArray {
        val trimmed = b64.trim()
        val pad = (4 - trimmed.length % 4) % 4
        val padded = trimmed + "=".repeat(pad)
        val urlSafe = trimmed.contains('-') || trimmed.contains('_')
        return try {
            if (urlSafe) {
                Base64.getUrlDecoder().decode(padded)
            } else {
                Base64.getDecoder().decode(padded)
            }
        } catch (_: IllegalArgumentException) {
            throw VaultShareException("Invalid base64 in share link")
        }
    }
}