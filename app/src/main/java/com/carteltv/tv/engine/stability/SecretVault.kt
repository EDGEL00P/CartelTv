package com.carteltv.tv.engine.stability

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import android.util.Base64
import android.util.Log
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Secrets vault (Keystore AES-256-GCM envelope):
 * - `enc1:` envelope without AAD, from builds before scopes. Nothing writes it any more; it is
 *   read until its field is next saved, as `enc2:`.
 * - `enc2:` AAD-bound envelope (`$alias:$aad`) preventing cross-field or cross-profile
 *   ciphertext substitution.
 * - Failure mode on [decrypt]: returns null and leaves the stored value untouched, so a transient
 *   keystore error does not wipe tokens.
 * - [encrypt] fails closed: when the keystore is unavailable it returns null rather than writing
 *   the plaintext value. Callers that persist the result drop the stale preference instead of
 *   leaking a secret at rest.
 */
object SecretVault {
    private const val PREFIX_V1 = "enc1:"
    private const val PREFIX_V2 = "enc2:"
    private const val ALIAS = "carteltv_secrets"

    /** Enough for a screenful of fields without holding every secret ever decrypted. */
    private const val MEMO_LIMIT = 8
    /**
     * Decrypted values already unsealed this session, bounded and scope-keyed. A fresh IV per envelope makes
     * every ciphertext unique, so an unbounded cache would keep one plaintext entry per save for the life of
     * the process.
     */
    private val memo =
        object : LinkedHashMap<String, String>(8, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>): Boolean = size > MEMO_LIMIT
        }

    private val memoLock = Any()

    private fun memoGet(key: String): String? = synchronized(memoLock) { memo[key] }

    private fun memoPut(
        key: String,
        value: String,
    ) = synchronized(memoLock) { memo[key] = value }

    /** A field was rewritten: its old plaintext must not stay cached. */
    private fun memoClear() = synchronized(memoLock) { memo.clear() }

    private fun buildAad(
        alias: String,
        scope: String,
    ): ByteArray = "$alias:$scope".toByteArray(Charsets.UTF_8)

    private fun encodeBase64(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)

    private fun decodeBase64(encoded: String): ByteArray = Base64.decode(encoded, Base64.NO_WRAP)

    /** Get-or-create a non-exportable AES-256-GCM key in AndroidKeyStore. */
    @Synchronized
    private fun key(alias: String = ALIAS): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        return try {
            generate(alias, strongBox = true)
        } catch (_: StrongBoxUnavailableException) {
            generate(alias, strongBox = false)
        }
    }

    /** StrongBox keeps the key in a dedicated secure element where the device has one. */
    private fun generate(
        alias: String,
        strongBox: Boolean,
    ): SecretKey =
        KeyGenerator
            .getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply {
                init(
                    KeyGenParameterSpec
                        .Builder(
                            alias,
                            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                        ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .setRandomizedEncryptionRequired(true)
                        .setIsStrongBoxBacked(strongBox)
                        .build(),
                )
            }.generateKey()

    private fun sealWithKey(
        plain: String,
        secretKey: SecretKey,
        alias: String,
        aadScope: String,
    ): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        cipher.updateAAD(buildAad(alias, aadScope))
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return "$PREFIX_V2${encodeBase64(cipher.iv)}.${encodeBase64(ct)}"
    }

    private fun unsealWithKey(
        stored: String,
        secretKey: SecretKey,
        alias: String,
        aadScope: String,
    ): String {
        require(stored.startsWith(PREFIX_V2)) { "Not an enc2 payload" }
        val parts = stored.removePrefix(PREFIX_V2).split('.', limit = 2)
        require(parts.size == 2) { "Malformed enc2 payload" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, decodeBase64(parts[0])))
        cipher.updateAAD(buildAad(alias, aadScope))
        return String(cipher.doFinal(decodeBase64(parts[1])), Charsets.UTF_8)
    }

    /** Encrypts with AAD bound to [aadScope] under `enc2:`. Returns null if KeyStore is unavailable. */
    fun encrypt(
        plain: String?,
        aadScope: String,
    ): String? {
        if (plain.isNullOrBlank()) return plain
        if (plain.startsWith(PREFIX_V2)) return plain
        return runCatching {
            sealWithKey(plain, key(), ALIAS, aadScope)
        }.onSuccess { memoClear() }
            .onFailure { Log.w("Vault", "enc2 encrypt failed for scope=$aadScope; refusing to store plaintext") }
            .getOrNull()
    }

    /** Opens a `enc1:` envelope written before scopes existed. It carries no AAD, so it cannot be checked against a field. */
    private fun decryptLegacy(stored: String): String? {
        memoGet(stored)?.let { return it }
        return runCatching {
            val all = decodeBase64(stored.removePrefix(PREFIX_V1))
            val iv = all.copyOfRange(0, 12)
            val ct = all.copyOfRange(12, all.size)
            val c =
                Cipher.getInstance("AES/GCM/NoPadding").apply {
                    init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
                }
            String(c.doFinal(ct), Charsets.UTF_8)
        }.onSuccess { memoPut(stored, it) }
            .onFailure { Log.w("Vault", "decrypt failed; stored value left untouched, caller sees no secret") }
            .getOrNull()
    }

    /**
     * Decrypts an AAD-bound `enc2:` payload, or reads a legacy `enc1:` / plaintext value so an upgrade keeps
     * working tokens; each is sealed under its scope the next time its field is written.
     * Rejects `enc2:` payloads whose AAD fails authentication (returns null so cross-profile
     * substitution can never silently succeed).
     */
    fun decrypt(
        stored: String?,
        aadScope: String,
    ): String? {
        if (stored.isNullOrBlank()) return stored
        if (stored.startsWith(PREFIX_V1)) return decryptLegacy(stored)
        if (!stored.startsWith(PREFIX_V2)) return stored
        val cacheKey = "$aadScope|$stored"
        memoGet(cacheKey)?.let { return it }
        return runCatching {
            unsealWithKey(stored, key(), ALIAS, aadScope)
        }.onSuccess { memoPut(cacheKey, it) }
            .onFailure { Log.w("Vault", "enc2 decrypt failed for scope=$aadScope") }
            .getOrNull()
    }
}
