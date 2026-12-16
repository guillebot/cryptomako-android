package net.gschimmel.cryptomako.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class VaultShareCodecTest {
    private val sample = VaultSharePayload(
        name = "Family photos",
        endpoint = "https://minio.example:9000",
        region = "us-east-1",
        bucket = "backup",
        prefix = "cryptomako/",
        pathStyle = true,
        accessKeyId = "AKIAIOSFODNN7EXAMPLE",
        secretAccessKey = "wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY",
        vaultPassword = "correct horse battery staple",
    )

    @Test
    fun encodeDecodeRoundTrip() {
        val uri = VaultShareCodec.encode(sample)
        assertTrue(uri.startsWith(VaultShareCodec.URI_PREFIX))
        assertFalse(uri.contains("="))
        val decoded = VaultShareCodec.decode(uri)
        assertEquals(sample, decoded)
    }

    @Test
    fun unknownJsonFieldsIgnored() {
        val inner = """{"v":1,"name":"X","endpoint":"https://h","region":"r","bucket":"b","prefix":"","pathStyle":false,"accessKeyId":"a","secretAccessKey":"s","vaultPassword":"p","extra":"ignored"}"""
        val b64 = Base64.getUrlEncoder().withoutPadding().encodeToString(inner.toByteArray())
        val decoded = VaultShareCodec.decode(VaultShareCodec.URI_PREFIX + b64)
        assertEquals("X", decoded.name)
        assertEquals("p", decoded.vaultPassword)
    }

    @Test
    fun defaultsForMissingOptionalFields() {
        val inner =
            """{"v":1,"name":"X","endpoint":"https://h","bucket":"b"}"""
        val b64 = Base64.getUrlEncoder().withoutPadding().encodeToString(inner.toByteArray())
        val decoded = VaultShareCodec.decode(VaultShareCodec.URI_PREFIX + b64)
        assertEquals(VaultShareDefaults.REGION, decoded.region)
        assertEquals(VaultShareDefaults.PREFIX, decoded.prefix)
        assertEquals(VaultShareDefaults.PATH_STYLE, decoded.pathStyle)
        assertEquals("", decoded.accessKeyId)
        assertEquals("", decoded.secretAccessKey)
        assertEquals("", decoded.vaultPassword)
    }

    @Test
    fun acceptsPaddedBase64() {
        val unpaddedUri = VaultShareCodec.encode(sample)
        val decodedUnpadded = VaultShareCodec.decode(unpaddedUri)
        assertEquals(sample, decodedUnpadded)

        val inner = unpaddedUri.removePrefix(VaultShareCodec.URI_PREFIX)
        val jsonBytes = VaultShareCodec.decodeBase64UrlLenient(inner)
        val padded = Base64.getUrlEncoder().encodeToString(jsonBytes)
        val decodedPadded = VaultShareCodec.decode(VaultShareCodec.URI_PREFIX + padded)
        assertEquals(sample, decodedPadded)
    }

    @Test
    fun rejectsWrongPrefix() {
        try {
            VaultShareCodec.decode("cryptomako-vault:2:aaaa")
            error("expected failure")
        } catch (e: VaultShareException) {
            assertTrue(e.message!!.contains("prefix"))
        }
    }

    @Test
    fun rejectsUnsupportedVersion() {
        val inner =
            """{"v":2,"name":"X","endpoint":"https://h","bucket":"b","accessKeyId":"a","secretAccessKey":"s","vaultPassword":"p"}"""
        val b64 = Base64.getUrlEncoder().withoutPadding().encodeToString(inner.toByteArray())
        try {
            VaultShareCodec.decode(VaultShareCodec.URI_PREFIX + b64)
            error("expected failure")
        } catch (e: VaultShareException) {
            assertTrue(e.message!!.contains("version"))
        }
    }

    @Test
    fun uniqueVaultNameCollision() {
        val names = listOf("Photos", "photos 2", "Other")
        assertEquals("Photos 3", UniqueVaultName.allocate("Photos", names))
        assertEquals("New 3", UniqueVaultName.allocate("New", listOf("New", "New 2")))
    }

    @Test
    fun rejectsEmptyPayloadAfterPrefix() {
        try {
            VaultShareCodec.decode(VaultShareCodec.URI_PREFIX)
            error("expected failure")
        } catch (e: VaultShareException) {
            assertTrue(e.message!!.contains("payload"))
        }
    }

    @Test
    fun rejectsInvalidBase64Payload() {
        try {
            VaultShareCodec.decode(VaultShareCodec.URI_PREFIX + "%%%not-base64%%%")
            error("expected failure")
        } catch (e: VaultShareException) {
            assertTrue(e.message!!.contains("base64"))
        }
    }

    @Test
    fun rejectsNonObjectJsonPayload() {
        val b64 = java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString("[]".toByteArray())
        try {
            VaultShareCodec.decode(VaultShareCodec.URI_PREFIX + b64)
            error("expected failure")
        } catch (e: VaultShareException) {
            assertTrue(e.message!!.contains("JSON object"))
        }
    }

}