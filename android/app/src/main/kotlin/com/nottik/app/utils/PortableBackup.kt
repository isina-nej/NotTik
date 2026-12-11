package com.nottik.app.utils

import java.io.*
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.CipherOutputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** NTBK1 = magic | 16-byte salt | 12-byte nonce | AES-256-GCM ciphertext/tag.
 * The header is authenticated. The version fixes PBKDF2-HMAC-SHA256 at 600,000 rounds.
 * Limit compressed plaintext to 32 MiB to bound memory during authenticated restore.
 */
object PortableBackup {
    const val MAX_BYTES = 32 * 1024 * 1024
    private val magic = "NTBK1".toByteArray(Charsets.US_ASCII)
    private const val ROUNDS = 600_000

    private fun cipher(mode: Int, password: CharArray, salt: ByteArray, nonce: ByteArray): Cipher {
        require(password.size in 12..128)
        val spec = PBEKeySpec(password, salt, ROUNDS, 256)
        val key = try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
            finally { spec.clearPassword() }
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
                updateAAD(magic + salt + nonce)
            }
        } finally { key.fill(0) }
    }

    fun encryptingStream(output: OutputStream, password: CharArray): OutputStream {
        val random = SecureRandom()
        val salt = ByteArray(16).also { random.nextBytes(it) }
        val nonce = ByteArray(12).also { random.nextBytes(it) }
        val cipher = cipher(Cipher.ENCRYPT_MODE, password, salt, nonce)
        output.write(magic + salt + nonce)
        val encrypted = CipherOutputStream(output, cipher)
        return object : OutputStream() {
            private var written = 0L
            private fun reserve(length: Int) {
                require(length >= 0 && written + length <= MAX_BYTES) { "Encrypted backup exceeds 32 MiB" }
                written += length
            }
            override fun write(b: Int) { reserve(1); encrypted.write(b) }
            override fun write(b: ByteArray, off: Int, len: Int) {
                reserve(len); encrypted.write(b, off, len)
            }
            override fun flush() = encrypted.flush()
            override fun close() = encrypted.close()
        }
    }

    fun decrypt(source: InputStream, password: CharArray): ByteArray {
        val input = DataInputStream(source)
        val header = ByteArray(magic.size)
        input.readFully(header)
        require(header.contentEquals(magic)) { "Unsupported encrypted backup" }
        val salt = ByteArray(16).also { input.readFully(it) }
        val nonce = ByteArray(12).also { input.readFully(it) }
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            require(out.size().toLong() + n <= MAX_BYTES + 16L) { "Encrypted backup too large" }
            out.write(buffer, 0, n)
        }
        val ciphertext = out.toByteArray()
        require(ciphertext.size >= 16)
        return try {
            cipher(Cipher.DECRYPT_MODE, password, salt, nonce).doFinal(ciphertext)
        } finally { ciphertext.fill(0) }
    }
}
