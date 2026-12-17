package com.example.core.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.ByteBuffer
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

sealed interface CryptoEncryptResult {
    data class Success(val cipherText: String) : CryptoEncryptResult
    data class Failure(val reason: String) : CryptoEncryptResult
}

sealed interface CryptoDecryptResult {
    data class Success(val plainText: String) : CryptoDecryptResult
    data class LegacyUnencrypted(val plainText: String) : CryptoDecryptResult
    data class Corrupted(val reason: String) : CryptoDecryptResult
    data class KeyUnavailable(val reason: String) : CryptoDecryptResult
}

interface CryptoEngine {
    fun encrypt(plainText: String): CryptoEncryptResult
    fun decrypt(storedValue: String): CryptoDecryptResult
    fun isEncryptionAvailable(): Boolean
}

/**
 * Hardware-backed Android Keystore AES-256-GCM encryption for sensitive local data.
 *
 * Security invariants:
 * - Never falls back to Base64 or plaintext encoding on encryption failure.
 * - Never logs keys, IVs, or decrypted plaintext.
 * - Recognizes legacy `jvm:v1:` records strictly for controlled migration or user-authorized deletion.
 */
class CryptoManager : CryptoEngine {

    companion object {
        private const val KEY_ALIAS = "lr_local_master_key_v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_LENGTH_BITS = 128
        private const val GCM_TAG_BYTES = 16
        private const val MIN_IV_BYTES = 12
        private const val MAX_IV_BYTES = 16
        const val ENCRYPTED_PREFIX = "enc:v1:"
        const val LEGACY_JVM_PREFIX = "jvm:v1:"
    }

    private enum class KeyLookupStatus {
        READY,
        KEY_INVALIDATED,
        KEYSTORE_UNAVAILABLE
    }

    private data class KeyLookupResult(
        val status: KeyLookupStatus,
        val key: SecretKey? = null
    )

    private fun lookupOrCreateKey(createIfMissing: Boolean): KeyLookupResult {
        return try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = try {
                keyStore.getKey(KEY_ALIAS, null) as? SecretKey
            } catch (_: KeyPermanentlyInvalidatedException) {
                return KeyLookupResult(KeyLookupStatus.KEY_INVALIDATED)
            } catch (_: Exception) {
                null
            }
            if (existing != null) {
                return KeyLookupResult(KeyLookupStatus.READY, existing)
            }
            if (!createIfMissing) {
                return KeyLookupResult(KeyLookupStatus.KEYSTORE_UNAVAILABLE)
            }

            val keyGenerator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES,
                ANDROID_KEYSTORE
            )
            val spec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            keyGenerator.init(spec)
            KeyLookupResult(KeyLookupStatus.READY, keyGenerator.generateKey())
        } catch (_: KeyPermanentlyInvalidatedException) {
            KeyLookupResult(KeyLookupStatus.KEY_INVALIDATED)
        } catch (_: Exception) {
            KeyLookupResult(KeyLookupStatus.KEYSTORE_UNAVAILABLE)
        }
    }

    override fun isEncryptionAvailable(): Boolean {
        return lookupOrCreateKey(createIfMissing = false).status == KeyLookupStatus.READY ||
            lookupOrCreateKey(createIfMissing = true).status == KeyLookupStatus.READY
    }

    override fun encrypt(plainText: String): CryptoEncryptResult {
        if (plainText.isEmpty()) return CryptoEncryptResult.Success("")
        val lookup = lookupOrCreateKey(createIfMissing = true)
        val key = lookup.key ?: return CryptoEncryptResult.Failure(
            when (lookup.status) {
                KeyLookupStatus.KEY_INVALIDATED -> "Device keystore key was invalidated."
                else -> "Hardware keystore encryption is unavailable on this device."
            }
        )
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            if (iv == null || iv.size !in MIN_IV_BYTES..MAX_IV_BYTES) {
                return CryptoEncryptResult.Failure("Unexpected AES-GCM initialization vector length.")
            }
            val cipherBytes = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
            val combined = ByteBuffer.allocate(4 + iv.size + cipherBytes.size)
                .putInt(iv.size)
                .put(iv)
                .put(cipherBytes)
                .array()
            CryptoEncryptResult.Success(
                ENCRYPTED_PREFIX + Base64.encodeToString(combined, Base64.NO_WRAP)
            )
        } catch (_: KeyPermanentlyInvalidatedException) {
            CryptoEncryptResult.Failure("Device keystore key was invalidated.")
        } catch (_: Exception) {
            CryptoEncryptResult.Failure("Unable to encrypt sensitive data securely.")
        }
    }

    override fun decrypt(storedValue: String): CryptoDecryptResult {
        if (storedValue.isEmpty()) return CryptoDecryptResult.Success("")
        if (storedValue.startsWith(LEGACY_JVM_PREFIX)) {
            return try {
                val payload = storedValue.removePrefix(LEGACY_JVM_PREFIX)
                val decoded = Base64.decode(payload, Base64.NO_WRAP)
                CryptoDecryptResult.LegacyUnencrypted(String(decoded, Charsets.UTF_8))
            } catch (_: Exception) {
                CryptoDecryptResult.Corrupted("Malformed legacy record.")
            }
        }
        if (!storedValue.startsWith(ENCRYPTED_PREFIX)) {
            return CryptoDecryptResult.Corrupted("Unrecognized or unencrypted payload format.")
        }

        val payload = try {
            Base64.decode(storedValue.removePrefix(ENCRYPTED_PREFIX), Base64.NO_WRAP)
        } catch (_: Exception) {
            return CryptoDecryptResult.Corrupted("Encrypted payload is not valid Base64.")
        }

        // Minimum valid payload: 4-byte IV length + 12-byte IV + 16-byte GCM authentication tag
        if (payload.size < 4 + MIN_IV_BYTES + GCM_TAG_BYTES) {
            return CryptoDecryptResult.Corrupted("Encrypted payload truncated or malformed.")
        }

        val buffer = ByteBuffer.wrap(payload)
        val ivLen = buffer.int
        if (ivLen !in MIN_IV_BYTES..MAX_IV_BYTES || buffer.remaining() < ivLen + GCM_TAG_BYTES) {
            return CryptoDecryptResult.Corrupted("Invalid AES-GCM header parameters.")
        }

        val iv = ByteArray(ivLen)
        buffer.get(iv)
        val cipherBytes = ByteArray(buffer.remaining())
        buffer.get(cipherBytes)

        val lookup = lookupOrCreateKey(createIfMissing = false)
        val key = lookup.key ?: return CryptoDecryptResult.KeyUnavailable(
            when (lookup.status) {
                KeyLookupStatus.KEY_INVALIDATED -> "Encryption key was invalidated."
                else -> "Encryption key is unavailable."
            }
        )

        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
            val plain = String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
            CryptoDecryptResult.Success(plain)
        } catch (_: KeyPermanentlyInvalidatedException) {
            CryptoDecryptResult.KeyUnavailable("Encryption key was invalidated.")
        } catch (_: Exception) {
            CryptoDecryptResult.Corrupted("Encrypted payload failed authentication or integrity verification.")
        }
    }
}
