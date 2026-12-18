package com.vizzy.usagereminder.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores provider credentials (Codex OAuth tokens and API keys) in an encrypted blob using an
 * AES/GCM key that never leaves the Android Keystore. Older app versions stored a single Codex
 * credential directly in the blob; that format is migrated transparently on read.
 */
class AuthStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()

    fun load(provider: Provider): StoredCredential? = synchronized(lock) { readAll()[provider] }

    fun loadAll(): Map<Provider, StoredCredential> = synchronized(lock) { readAll() }

    fun save(credential: StoredCredential) = synchronized(lock) {
        val all = readAll().toMutableMap()
        all[credential.provider] = credential
        writeAll(all)
    }

    fun clear(provider: Provider) = synchronized(lock) {
        val all = readAll().toMutableMap()
        if (all.remove(provider) != null) {
            if (all.isEmpty()) {
                prefs.edit().remove(KEY_BLOB).apply()
            } else {
                writeAll(all)
            }
        }
    }

    fun clearAll() = synchronized(lock) {
        prefs.edit().remove(KEY_BLOB).apply()
    }

    private fun readAll(): Map<Provider, StoredCredential> {
        val blob = prefs.getString(KEY_BLOB, null) ?: return emptyMap()
        return try {
            val bytes = Base64.decode(blob, Base64.NO_WRAP)
            if (bytes.size <= IV_LENGTH) return emptyMap()
            val iv = bytes.copyOfRange(0, IV_LENGTH)
            val ciphertext = bytes.copyOfRange(IV_LENGTH, bytes.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            val plain = cipher.doFinal(ciphertext)
            val json = JSONObject(String(plain, Charsets.UTF_8))
            val envelope = json.optJSONObject("credentials")
            if (envelope == null) {
                // Legacy blob: a single Codex credential at the root.
                val legacy = codexCredentialFromJson(json) ?: return emptyMap()
                val migrated = mapOf(Provider.CODEX to legacy)
                writeAll(migrated)
                migrated
            } else {
                val result = LinkedHashMap<Provider, StoredCredential>()
                for (provider in Provider.entries) {
                    val obj = envelope.optJSONObject(provider.key) ?: continue
                    val credential = when (provider) {
                        Provider.CODEX -> codexCredentialFromJson(obj)
                        Provider.OPENCODE_GO -> openCodeGoCredentialFromJson(obj)
                    } ?: continue
                    result[provider] = credential
                }
                result
            }
        } catch (_: Exception) {
            // Key was invalidated or data is corrupt: drop it so the user can connect again.
            prefs.edit().remove(KEY_BLOB).apply()
            emptyMap()
        }
    }

    private fun writeAll(credentials: Map<Provider, StoredCredential>) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val envelope = JSONObject()
        credentials.forEach { (provider, credential) ->
            envelope.put(provider.key, credentialToJson(credential))
        }
        val json = JSONObject().apply {
            put("version", 2)
            put("credentials", envelope)
        }
        val plaintext = json.toString().toByteArray(Charsets.UTF_8)
        val ciphertext = cipher.doFinal(plaintext)
        val combined = cipher.iv + ciphertext
        prefs.edit()
            .putString(KEY_BLOB, Base64.encodeToString(combined, Base64.NO_WRAP))
            .apply()
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun credentialToJson(c: StoredCredential): JSONObject = when (c) {
        is CodexCredential -> JSONObject().apply {
            put("type", "codex")
            put("accessToken", c.accessToken)
            put("refreshToken", c.refreshToken)
            put("expiresAtMs", c.expiresAtMs)
            c.accountId?.let { put("accountId", it) }
            c.email?.let { put("email", it) }
            c.planType?.let { put("planType", it) }
        }

        is OpenCodeGoCredential -> JSONObject().apply {
            put("type", "opencode_go")
            put("apiKey", c.apiKey)
        }
    }

    private fun codexCredentialFromJson(json: JSONObject): CodexCredential? {
        val access = json.optStringOrNull("accessToken") ?: return null
        val refresh = json.optStringOrNull("refreshToken") ?: return null
        if (!json.has("expiresAtMs")) return null
        return CodexCredential(
            accessToken = access,
            refreshToken = refresh,
            expiresAtMs = json.longOrNull("expiresAtMs") ?: return null,
            accountId = json.optStringOrNull("accountId"),
            email = json.optStringOrNull("email"),
            planType = json.optStringOrNull("planType"),
        )
    }

    private fun openCodeGoCredentialFromJson(json: JSONObject): OpenCodeGoCredential? {
        val apiKey = json.optStringOrNull("apiKey") ?: return null
        return OpenCodeGoCredential(apiKey)
    }

    private companion object {
        const val PREFS_NAME = "auth_state"
        const val KEY_BLOB = "credential_blob"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "usage_reminder_auth_key"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_LENGTH = 12
        const val GCM_TAG_BITS = 128
    }
}
