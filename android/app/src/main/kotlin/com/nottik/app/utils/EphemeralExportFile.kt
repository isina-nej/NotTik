package com.nottik.app.utils

import java.io.*
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** A private temporary snapshot: AES-CTR + encrypt-then-MAC, separate ephemeral keys.
 * The file has no recoverable key on disk; verify its MAC before streaming plaintext to SAF.
 */
class EphemeralExportFile {
    private val random = SecureRandom()
    private val encryptionKey = ByteArray(32).also { random.nextBytes(it) }
    private val authenticationKey = ByteArray(32).also { random.nextBytes(it) }
    private val iv = ByteArray(16).also { random.nextBytes(it) }
    private fun cipher(mode: Int) = Cipher.getInstance("AES/CTR/NoPadding").apply {
        init(mode, SecretKeySpec(encryptionKey, "AES"), IvParameterSpec(this@EphemeralExportFile.iv))
    }
    private fun mac() = Mac.getInstance("HmacSHA256").apply {
        init(SecretKeySpec(authenticationKey, "HmacSHA256"))
        update(iv)
    }

    fun writer(file: File): OutputStream {
        val raw = file.outputStream()
        val tag = mac()
        val sink = object : OutputStream() {
            private var closed = false
            override fun write(b: Int) {
                raw.write(b)
                tag.update(b.toByte())
            }
            override fun write(b: ByteArray, off: Int, len: Int) {
                raw.write(b, off, len)
                tag.update(b, off, len)
            }
            override fun flush() = raw.flush()
            override fun close() {
                if (closed) return
                closed = true
                try { raw.write(tag.doFinal()) } finally { raw.close() }
            }
        }
        return CipherOutputStream(sink, cipher(Cipher.ENCRYPT_MODE))
    }

    fun copyPlain(file: File, output: OutputStream) {
        val length = file.length() - 32L
        require(length >= 0)
        val tag = mac()
        file.inputStream().use { source ->
            var remaining = length
            val buffer = ByteArray(8192)
            while (remaining > 0) {
                val n = source.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
                require(n > 0)
                tag.update(buffer, 0, n)
                remaining -= n
            }
            val expected = ByteArray(32)
            DataInputStream(source).readFully(expected)
            require(source.read() < 0 && MessageDigest.isEqual(expected, tag.doFinal())) {
                "Temporary export failed authentication"
            }
        }
        val bounded = object : InputStream() {
            private val source = file.inputStream()
            private var remaining = length
            override fun read(): Int {
                if (remaining == 0L) return -1
                val value = source.read()
                if (value >= 0) remaining--
                return value
            }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (len == 0) return 0
                if (remaining == 0L) return -1
                val n = source.read(b, off, minOf(remaining, len.toLong()).toInt())
                if (n > 0) remaining -= n
                return n
            }
            override fun close() = source.close()
        }
        CipherInputStream(bounded, cipher(Cipher.DECRYPT_MODE)).use { it.copyTo(output) }
    }

    fun destroy() { encryptionKey.fill(0); authenticationKey.fill(0); iv.fill(0) }
}
