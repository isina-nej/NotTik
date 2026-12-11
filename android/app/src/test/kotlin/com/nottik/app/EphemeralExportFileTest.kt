package com.nottik.app

import com.nottik.app.utils.EphemeralExportFile
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File

class EphemeralExportFileTest {
    @Test fun roundTripAndTamper() {
        val vault = EphemeralExportFile()
        val file = File.createTempFile("nottik-test", ".tmp")
        val data = ByteArray(131079) { (it % 251).toByte() }
        try {
            vault.writer(file).use { it.write(data) }
            val output = ByteArrayOutputStream()
            vault.copyPlain(file, output)
            assertArrayEquals(data, output.toByteArray())
            assertFalse(file.readBytes().contentEquals(data))
            val tampered = file.readBytes()
            tampered[100] = (tampered[100].toInt() xor 1).toByte()
            file.writeBytes(tampered)
            val rejectedOutput = ByteArrayOutputStream()
            var rejected = false
            try { vault.copyPlain(file, rejectedOutput) } catch (_: Exception) { rejected = true }
            assertTrue(rejected)
            assertEquals(0, rejectedOutput.size())
        } finally { vault.destroy(); file.delete() }
    }
}
