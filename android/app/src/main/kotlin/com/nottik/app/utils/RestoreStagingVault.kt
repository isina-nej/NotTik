package com.nottik.app.utils

import java.io.File
import java.io.OutputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.CipherOutputStream
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Temporary ZIP extraction files are encrypted with an in-memory ephemeral key. */
class RestoreStagingVault {
    private val raw = ByteArray(32).also { SecureRandom().nextBytes(it) }
    fun writer(file: File): OutputStream {
        val nonce = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(raw, "AES"), GCMParameterSpec(128, nonce))
        val out = file.outputStream()
        out.write(nonce)
        return CipherOutputStream(out, cipher)
    }
    fun read(file: File, max: Long): ByteArray {
        require(file.length() in 28L..(max + 28L))
        val bytes = file.readBytes()
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(raw, "AES"), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
            cipher.doFinal(bytes.copyOfRange(12, bytes.size))
        } finally { bytes.fill(0) }
    }
    fun destroy() { raw.fill(0) }
}
