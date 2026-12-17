package com.example

import android.util.Base64
import com.example.core.security.CryptoDecryptResult
import com.example.core.security.CryptoEngine
import com.example.core.security.CryptoEncryptResult
import com.example.core.security.CryptoManager
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Test-only JVM AES-256-GCM implementation of [CryptoEngine].
 * Strictly resides under src/test/ and is never shipped in production artifacts.
 */
class TestCryptoEngine(
    var simulateFailure: Boolean = false
) : CryptoEngine {

    private val secretKey: SecretKey = KeyGenerator.getInstance("AES").apply {
        init(256)
    }.generateKey()

    private val random = SecureRandom()

    override fun isEncryptionAvailable(): Boolean = !simulateFailure

    override fun encrypt(plainText: String): CryptoEncryptResult {
        if (plainText.isEmpty()) return CryptoEncryptResult.Success("")
        if (simulateFailure) {
            return CryptoEncryptResult.Failure("Simulated keystore failure in unit test.")
        }
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
        val cipherBytes = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val combined = ByteBuffer.allocate(4 + iv.size + cipherBytes.size)
            .putInt(iv.size)
            .put(iv)
            .put(cipherBytes)
            .array()
        return CryptoEncryptResult.Success(
            CryptoManager.ENCRYPTED_PREFIX + Base64.encodeToString(combined, Base64.NO_WRAP)
        )
    }

    override fun decrypt(storedValue: String): CryptoDecryptResult {
        if (storedValue.isEmpty()) return CryptoDecryptResult.Success("")
        if (storedValue.startsWith(CryptoManager.LEGACY_JVM_PREFIX)) {
            return try {
                val decoded = Base64.decode(
                    storedValue.removePrefix(CryptoManager.LEGACY_JVM_PREFIX),
                    Base64.NO_WRAP
                )
                CryptoDecryptResult.LegacyUnencrypted(String(decoded, Charsets.UTF_8))
            } catch (_: Exception) {
                CryptoDecryptResult.Corrupted("Malformed legacy payload")
            }
        }
        if (simulateFailure) {
            return CryptoDecryptResult.KeyUnavailable("Simulated unavailable test key.")
        }
        if (!storedValue.startsWith(CryptoManager.ENCRYPTED_PREFIX)) {
            return CryptoDecryptResult.Corrupted("Missing encrypted prefix")
        }
        return try {
            val payload = Base64.decode(
                storedValue.removePrefix(CryptoManager.ENCRYPTED_PREFIX),
                Base64.NO_WRAP
            )
            if (payload.size < 4 + 12 + 16) {
                return CryptoDecryptResult.Corrupted("Truncated ciphertext")
            }
            val buf = ByteBuffer.wrap(payload)
            val ivLen = buf.int
            if (ivLen !in 12..16 || buf.remaining() < ivLen + 16) {
                return CryptoDecryptResult.Corrupted("Invalid IV header")
            }
            val iv = ByteArray(ivLen).also { buf.get(it) }
            val cipherBytes = ByteArray(buf.remaining()).also { buf.get(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
            CryptoDecryptResult.Success(String(cipher.doFinal(cipherBytes), Charsets.UTF_8))
        } catch (_: Exception) {
            CryptoDecryptResult.Corrupted("Integrity check failed")
        }
    }
}
