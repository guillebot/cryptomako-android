package net.gschimmel.cryptomako.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.util.UUID

/**
 * Persists [VaultProfile] list in plain prefs and per-vault secrets in EncryptedSharedPreferences.
 * Migrates the legacy single-vault [SettingsStore] layout on first load.
 */
class VaultProfilesStore(context: Context) {
    private val appContext = context.applicationContext
    private val gson = Gson()
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val secretPrefs: SharedPreferences by lazy {
        val masterKey = MasterKey.Builder(appContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            appContext,
            SECRET_PREFS_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    fun loadProfiles(): List<VaultProfile> {
        migrateLegacyIfNeeded()
        val json = prefs.getString(KEY_VAULTS_JSON, null) ?: return emptyList()
        return parseProfiles(json)
    }

    fun saveProfiles(profiles: List<VaultProfile>) {
        val arr = JsonArray()
        for (p in profiles) {
            val o = JsonObject()
            o.addProperty("id", p.id)
            o.addProperty("name", p.name)
            o.add("settings", gson.toJsonTree(p.settings.toJsonMap()))
            arr.add(o)
        }
        prefs.edit().putString(KEY_VAULTS_JSON, arr.toString()).apply()
    }

    fun addProfile(profile: VaultProfile) {
        val list = loadProfiles().toMutableList()
        list.add(profile)
        saveProfiles(list)
    }

    fun removeProfile(id: String) {
        val list = loadProfiles().filterNot { it.id == id }
        saveProfiles(list)
        clearSecrets(id)
    }

    fun saveSecretKey(vaultId: String, secret: CharArray) {
        secretPrefs.edit().putString(secretKeyAccount(vaultId), String(secret)).apply()
    }

    fun loadSecretKey(vaultId: String): CharArray {
        val s = secretPrefs.getString(secretKeyAccount(vaultId), "") ?: ""
        return s.toCharArray()
    }

    fun saveVaultPassword(vaultId: String, password: CharArray) {
        secretPrefs.edit().putString(vaultPasswordAccount(vaultId), String(password)).apply()
    }

    fun loadVaultPassword(vaultId: String): CharArray {
        val s = secretPrefs.getString(vaultPasswordAccount(vaultId), "") ?: ""
        return s.toCharArray()
    }

    fun clearSecrets(vaultId: String) {
        secretPrefs.edit()
            .remove(secretKeyAccount(vaultId))
            .remove(vaultPasswordAccount(vaultId))
            .apply()
    }

    private fun migrateLegacyIfNeeded() {
        if (prefs.contains(KEY_VAULTS_JSON)) return
        val legacy = SettingsStore(appContext).load()
        if (!legacy.isComplete && legacy.endpoint.isBlank() && legacy.localVaultPath.isBlank()) {
            return
        }
        val legacySecret = SettingsStore(appContext).loadSecretKey()
        val name = legacy.bucket.ifBlank { legacy.localVaultPath.substringAfterLast('/') }.ifBlank { "Vault" }
        val id = UUID.randomUUID().toString()
        val profile = VaultProfile(id = id, name = name, settings = legacy)
        saveProfiles(listOf(profile))
        if (legacySecret.isNotEmpty()) {
            saveSecretKey(id, legacySecret)
        }
    }

    private fun parseProfiles(json: String): List<VaultProfile> {
        val arr = JsonParser.parseString(json).asJsonArray
        return arr.map { el ->
            val o = el.asJsonObject
            val id = o.get("id").asString
            val name = o.get("name").asString
            val settingsMap = gson.fromJson(o.get("settings"), Map::class.java) as Map<*, *>
            @Suppress("UNCHECKED_CAST")
            val settings = VaultSettings.fromJsonMap(settingsMap as Map<String, Any?>)
            VaultProfile(id = id, name = name, settings = settings)
        }
    }

    private fun secretKeyAccount(vaultId: String) = "s3_secret_$vaultId"
    private fun vaultPasswordAccount(vaultId: String) = "vault_password_$vaultId"

    companion object {
        private const val PREFS_NAME = "cryptomako_settings"
        private const val SECRET_PREFS_NAME = "cryptomako_secrets"
        private const val KEY_VAULTS_JSON = "vaults_json"
    }
}