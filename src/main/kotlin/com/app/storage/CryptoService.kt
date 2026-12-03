package com.app.storage

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class CryptoService(
    private val appDir: Path = Paths.get(System.getProperty("user.home"), ".dbclient")
) {
    private val keyFile: Path = appDir.resolve("master.key")
    private val random = SecureRandom()
    private val secretKey: SecretKey by lazy { loadOrCreateKey() }

    fun encrypt(plainText: String): String {
        if (plainText.isEmpty()) return ""
        val iv = ByteArray(IV_LENGTH_BYTES).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))

        val combined = ByteArray(iv.size + encrypted.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(encrypted, 0, combined, iv.size, encrypted.size)

        return PREFIX + Base64.getEncoder().encodeToString(combined)
    }

    fun decrypt(cipherText: String): String {
        if (cipherText.isEmpty()) return ""
        if (!cipherText.startsWith(PREFIX)) {
            return cipherText
        }
        val payload = Base64.getDecoder().decode(cipherText.removePrefix(PREFIX))
        require(payload.size > IV_LENGTH_BYTES) { "Invalid encrypted payload" }

        val iv = payload.copyOfRange(0, IV_LENGTH_BYTES)
        val encrypted = payload.copyOfRange(IV_LENGTH_BYTES, payload.size)

        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        val decrypted = cipher.doFinal(encrypted)
        return String(decrypted, Charsets.UTF_8)
    }

    @Synchronized
    private fun loadOrCreateKey(): SecretKey {
        Files.createDirectories(appDir)
        if (Files.exists(keyFile)) {
            val encoded = Files.readString(keyFile, Charsets.UTF_8).trim()
            val keyBytes = Base64.getDecoder().decode(encoded)
            return SecretKeySpec(keyBytes, ALGORITHM)
        }
        val generator = KeyGenerator.getInstance(ALGORITHM)
        generator.init(KEY_SIZE_BITS, random)
        val generated = generator.generateKey()
        val encoded = Base64.getEncoder().encodeToString(generated.encoded)
        Files.writeString(keyFile, encoded, Charsets.UTF_8)
        keyFile.toFile().apply {
            setReadable(false, false)
            setWritable(false, false)
            setReadable(true, true)
            setWritable(true, true)
        }
        return generated
    }

    companion object {
        private const val ALGORITHM = "AES"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val KEY_SIZE_BITS = 256
        private const val IV_LENGTH_BYTES = 12
        private const val GCM_TAG_LENGTH_BITS = 128
        private const val PREFIX = "v1:"
    }
}
