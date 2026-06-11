package com.lanchat.utils

import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * AES-128 CBC encryption for LanChat messages.
 * Provides end-to-end encryption simulation for the LAN environment.
 *
 * Each session can use a derived key (default: shared app key).
 * In production, a proper key exchange (e.g., ECDH) would be used.
 */
object EncryptionUtils {

    private const val ALGORITHM   = "AES"
    private const val CIPHER_MODE = "AES/CBC/PKCS5Padding"
    private const val KEY_SIZE    = 16 // AES-128

    // Static IV for simplicity; in production use a random IV per message
    private val STATIC_IV = byteArrayOf(0x00, 0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x07,
                                         0x08, 0x09, 0x0A, 0x0B, 0x0C, 0x0D, 0x0E, 0x0F)

    private val defaultKeySpec: SecretKeySpec by lazy {
        val keyBytes = Constants.AES_KEY_BASE.toByteArray(Charsets.UTF_8)
            .copyOf(KEY_SIZE)
        SecretKeySpec(keyBytes, ALGORITHM)
    }

    /**
     * Encrypts a plaintext string → Base64-encoded ciphertext.
     */
    fun encrypt(plaintext: String, key: String = Constants.AES_KEY_BASE): String {
        return try {
            val keySpec = buildKeySpec(key)
            val ivSpec  = IvParameterSpec(STATIC_IV)
            val cipher  = Cipher.getInstance(CIPHER_MODE)
            cipher.init(Cipher.ENCRYPT_MODE, keySpec, ivSpec)
            val encrypted = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
            Base64.getEncoder().encodeToString(encrypted)
        } catch (e: Exception) {
            Logger.error("EncryptionUtils", "Encrypt failed", e)
            plaintext // fallback: return plaintext unmodified
        }
    }

    /**
     * Decrypts a Base64-encoded ciphertext → plaintext string.
     */
    fun decrypt(ciphertext: String, key: String = Constants.AES_KEY_BASE): String {
        return try {
            val keySpec   = buildKeySpec(key)
            val ivSpec    = IvParameterSpec(STATIC_IV)
            val cipher    = Cipher.getInstance(CIPHER_MODE)
            cipher.init(Cipher.DECRYPT_MODE, keySpec, ivSpec)
            val decoded   = Base64.getDecoder().decode(ciphertext)
            val decrypted = cipher.doFinal(decoded)
            String(decrypted, Charsets.UTF_8)
        } catch (e: Exception) {
            Logger.error("EncryptionUtils", "Decrypt failed", e)
            "[Decryption failed]"
        }
    }

    /**
     * Wraps a protocol command with encryption.
     * Format: ENCRYPT:<base64_ciphertext>
     */
    fun wrapEncrypted(rawCommand: String): String {
        val enc = encrypt(rawCommand)
        return "${Constants.CMD_ENCRYPT}${Constants.SEP}$enc"
    }

    /**
     * Unwraps an ENCRYPT command, returning the inner command.
     */
    fun unwrapEncrypted(line: String): String? {
        if (!line.startsWith("${Constants.CMD_ENCRYPT}${Constants.SEP}")) return null
        val payload = line.removePrefix("${Constants.CMD_ENCRYPT}${Constants.SEP}")
        return decrypt(payload)
    }

    fun isEncrypted(line: String) = line.startsWith("${Constants.CMD_ENCRYPT}${Constants.SEP}")

    private fun buildKeySpec(key: String): SecretKeySpec {
        val keyBytes = key.toByteArray(Charsets.UTF_8).copyOf(KEY_SIZE)
        return SecretKeySpec(keyBytes, ALGORITHM)
    }
}
