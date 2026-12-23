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
 * AES/GCM key that never leaves the Android Keystore. Each connected account has its own local
 * [AccountId]. Older formats (a single Codex credential at the root, and provider-keyed v2
 * credentials) are migrated transparently on read.
 */
class AuthStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()

    fun load(accountId: AccountId): StoredCredential? = synchronized(lock) { readAll()[accountId] }

    fun loadAll(): Map<AccountId, StoredCredential> = synchronized(lock) { readAll() }

    fun save(credential: StoredCredential) = synchronized(lock) {
        val all = readAll().toMutableMap()
        all[credential.id] = credential
        writeAll(all)
    }

    fun clear(accountId: AccountId) = synchronized(lock) {
        val all = readAll().toMutableMap()
        if (all.remove(accountId) != null) {
            if (all.isEmpty()) {
                prefs.edit().remove(KEY_BLOB).apply()
            } else {
                writeAll(all)
            }
        }
    }

    private fun readAll(): Map<AccountId, StoredCredential> {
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
                val legacyId = AccountId.legacy(Provider.CODEX)
                val legacy = codexCredentialFromJson(json, legacyId) ?: return emptyMap()
                val migrated = mapOf(legacyId to legacy)
                writeAll(migrated)
                migrated
            } else {
                val version = json.optInt("version", 2)
                val result = LinkedHashMap<AccountId, StoredCredential>()
                val keys = envelope.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val obj = envelope.optJSONObject(key) ?: continue
                    val provider = Provider.fromKey(obj.optStringOrNull("provider"))
                        ?: (if (version < 3) Provider.fromKey(key) else null)
                        ?: continue
                    val accountId = AccountId(key)
                    val credential = when (provider) {
                        Provider.CODEX -> codexCredentialFromJson(obj, accountId)
                        Provider.OPENCODE_GO -> openCodeGoCredentialFromJson(obj, accountId)
                        Provider.CLAUDE -> claudeCredentialFromJson(obj, accountId)
                        Provider.ANTIGRAVITY -> antigravityCredentialFromJson(obj, accountId)
                    } ?: continue
                    result[accountId] = credential
                }
                if (version < 3) writeAll(result)
                result
            }
        } catch (_: Exception) {
            // Key was invalidated or data is corrupt: drop it so the user can connect again.
            prefs.edit().remove(KEY_BLOB).apply()
            emptyMap()
        }
    }

    private fun writeAll(credentials: Map<AccountId, StoredCredential>) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val envelope = JSONObject()
        credentials.forEach { (accountId, credential) ->
            envelope.put(accountId.value, credentialToJson(credential))
        }
        val json = JSONObject().apply {
            put("version", 3)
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
            put("provider", c.provider.key)
            put("accessToken", c.accessToken)
            put("refreshToken", c.refreshToken)
            put("expiresAtMs", c.expiresAtMs)
            c.accountId?.let { put("accountId", it) }
            c.email?.let { put("email", it) }
            c.planType?.let { put("planType", it) }
        }

        is OpenCodeGoCredential -> JSONObject().apply {
            put("type", "opencode_go")
            put("provider", c.provider.key)
            put("apiKey", c.apiKey)
        }

        is ClaudeCredential -> JSONObject().apply {
            put("type", "claude")
            put("provider", c.provider.key)
            put("accessToken", c.accessToken)
            put("refreshToken", c.refreshToken)
            put("expiresAtMs", c.expiresAtMs)
            c.accountId?.let { put("accountId", it) }
            c.email?.let { put("email", it) }
            c.organizationId?.let { put("organizationId", it) }
            c.organizationName?.let { put("organizationName", it) }
            c.planType?.let { put("planType", it) }
            c.scope?.let { put("scope", it) }
            c.refreshExpiresAtMs?.let { put("refreshExpiresAtMs", it) }
        }

        is AntigravityCredential -> JSONObject().apply {
            put("type", "antigravity")
            put("provider", c.provider.key)
            c.email?.let { put("email", it) }
        }
    }

    private fun codexCredentialFromJson(json: JSONObject, accountId: AccountId): CodexCredential? {
        val access = json.optStringOrNull("accessToken") ?: return null
        val refresh = json.optStringOrNull("refreshToken") ?: return null
        if (!json.has("expiresAtMs")) return null
        return CodexCredential(
            id = accountId,
            accessToken = access,
            refreshToken = refresh,
            expiresAtMs = json.longOrNull("expiresAtMs") ?: return null,
            accountId = json.optStringOrNull("accountId"),
            email = json.optStringOrNull("email"),
            planType = json.optStringOrNull("planType"),
        )
    }

    private fun openCodeGoCredentialFromJson(json: JSONObject, accountId: AccountId): OpenCodeGoCredential? {
        val apiKey = json.optStringOrNull("apiKey") ?: return null
        return OpenCodeGoCredential(id = accountId, apiKey = apiKey)
    }

    private fun antigravityCredentialFromJson(json: JSONObject, accountId: AccountId): AntigravityCredential? =
        AntigravityCredential(
            id = accountId,
            email = json.optStringOrNull("email"),
        )

    private fun claudeCredentialFromJson(json: JSONObject, accountId: AccountId): ClaudeCredential? {
        val access = json.optStringOrNull("accessToken") ?: return null
        val refresh = json.optStringOrNull("refreshToken") ?: return null
        if (!json.has("expiresAtMs")) return null
        return ClaudeCredential(
            id = accountId,
            accessToken = access,
            refreshToken = refresh,
            expiresAtMs = json.longOrNull("expiresAtMs") ?: return null,
            accountId = json.optStringOrNull("accountId"),
            email = json.optStringOrNull("email"),
            organizationId = json.optStringOrNull("organizationId"),
            organizationName = json.optStringOrNull("organizationName"),
            planType = json.optStringOrNull("planType"),
            scope = json.optStringOrNull("scope"),
            refreshExpiresAtMs = json.longOrNull("refreshExpiresAtMs"),
        )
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
