package net.gschimmel.cryptomako.share

import com.google.gson.Gson
import com.google.gson.JsonObject
import net.gschimmel.cryptomako.vault.FixturePaths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Cross-platform share strings from the monorepo `fixtures/vault-share/v1.json`.
 * Skips when [FixturePaths.vaultShareVectorsJson] is absent (set CRYPTOMAKO_FIXTURES_DIR).
 */
class VaultShareFixtureVectorsTest {

    private data class VectorFile(
        val vectors: List<Vector>,
    )

    private data class Vector(
        val name: String,
        val payload: String,
        val fields: FieldExpectation,
    )

    private data class FieldExpectation(
        val v: Int,
        val name: String,
        val endpoint: String,
        val region: String,
        val bucket: String,
        val prefix: String,
        val pathStyle: Boolean,
        val accessKeyId: String,
        val secretAccessKey: String,
        val vaultPassword: String,
    )

    @Test
    fun monorepoCanonicalVectors() {
        val file = FixturePaths.vaultShareVectorsJson()
        assumeTrue(
            "missing fixtures/vault-share/v1.json (set CRYPTOMAKO_FIXTURES_DIR to monorepo fixtures root)",
            file != null,
        )
        val parsed = Gson().fromJson(file!!.readText(), VectorFile::class.java)
        assumeTrue("expected at least one vector", parsed.vectors.isNotEmpty())

        for (vector in parsed.vectors) {
            val decoded = VaultShareCodec.decode(vector.payload)
            val f = vector.fields
            assertEquals("${vector.name} name", f.name, decoded.name)
            assertEquals("${vector.name} endpoint", f.endpoint, decoded.endpoint)
            assertEquals("${vector.name} region", f.region, decoded.region)
            assertEquals("${vector.name} bucket", f.bucket, decoded.bucket)
            assertEquals("${vector.name} prefix", f.prefix, decoded.prefix)
            assertEquals("${vector.name} pathStyle", f.pathStyle, decoded.pathStyle)
            assertEquals("${vector.name} accessKeyId", f.accessKeyId, decoded.accessKeyId)
            assertEquals("${vector.name} secretAccessKey", f.secretAccessKey, decoded.secretAccessKey)
            assertEquals("${vector.name} vaultPassword", f.vaultPassword, decoded.vaultPassword)
            assertTrue(
                "${vector.name} payload",
                vector.payload.startsWith(VaultShareCodec.URI_PREFIX),
            )
            assertFalse("${vector.name} padding", vector.payload.contains("="))
        }
    }

    @Test
    fun fullVectorDecodesToExpectedFieldsWhenFixturePresent() {
        val file = FixturePaths.vaultShareVectorsJson() ?: return
        assumeTrue(file.isFile)
        val root = Gson().fromJson(file.readText(), JsonObject::class.java)
        val full = root.getAsJsonArray("vectors")
            .map { it.asJsonObject }
            .first { it.get("name").asString == "full" }
        val payload = full.get("payload").asString
        val decoded = VaultShareCodec.decode(payload)
        val expected = VaultSharePayload(
            name = "Test Vault",
            endpoint = "https://s3.example.invalid:9000",
            region = "us-east-1",
            bucket = "test-bucket",
            prefix = "photos/",
            pathStyle = true,
            accessKeyId = "TESTACCESSKEY0000000",
            secretAccessKey = "TEST-SECRET-NOT-REAL",
            vaultPassword = "dummy-vault-password",
        )
        assertEquals(expected, decoded)
        assertEquals(expected, VaultShareCodec.decode(VaultShareCodec.encode(expected)))
    }
}