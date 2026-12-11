package com.nottik.app

import com.nottik.app.utils.PortableBackup
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream

class PortableBackupTest {
    @Test fun roundTripAndRejectCorruption() {
        val password = "synthetic-test-password".toCharArray()
        val plain = "synthetic private data — سلام".toByteArray()
        val out = ByteArrayOutputStream()
        PortableBackup.encryptingStream(out, password).use { it.write(plain) }
        val encrypted = out.toByteArray()
        assertArrayEquals(plain, PortableBackup.decrypt(encrypted.inputStream(), password))
        fun rejected(bytes: ByteArray, pw: CharArray) {
            var failed = false
            try { PortableBackup.decrypt(bytes.inputStream(), pw) } catch (_: Exception) { failed = true }
            assertTrue(failed)
        }
        rejected(encrypted, "synthetic-wrong-password".toCharArray())
        rejected(encrypted.copyOf(encrypted.size - 1), password)
        val tampered = encrypted.copyOf()
        tampered[tampered.lastIndex] = (tampered.last().toInt() xor 1).toByte()
        rejected(tampered, password)
        password.fill('\u0000')
    }
}
