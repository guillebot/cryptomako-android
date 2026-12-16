package net.gschimmel.cryptomako.share

import net.gschimmel.cryptomako.settings.VaultSettings

/**
 * Cleartext vault connection bundle encoded in `cryptomako-vault:1:` QR / paste strings.
 * Always S3-oriented (matches macOS / iOS share vault).
 */
data class VaultSharePayload(
    val name: String,
    val endpoint: String,
    val region: String,
    val bucket: String,
    val prefix: String,
    val pathStyle: Boolean,
    val accessKeyId: String,
    val secretAccessKey: String,
    val vaultPassword: String,
) {
    fun toVaultSettings(): VaultSettings = VaultSettings(
        storageMode = VaultSettings.StorageMode.S3,
        endpoint = endpoint,
        region = region,
        bucket = bucket,
        prefix = prefix,
        accessKey = accessKeyId,
        pathStyle = pathStyle,
        localVaultPath = "",
        autoReconnect = false,
    )
}