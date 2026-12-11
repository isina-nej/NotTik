package com.nottik.app.utils

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.InputStream
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec

/** AES-256-GCM per file with a fresh IV and the relative name as authenticated data. */
object MediaVault {
    private val magic = byteArrayOf(78, 84, 77, 49) // NTM1
    private const val MAX_READ = 16 * 1024 * 1024
    private val directories = setOf("media", "app_icons")

    private fun checked(context: Context, file: File): File {
        val canonical = file.canonicalFile
        val parent = requireNotNull(canonical.parentFile)
        require(parent.parentFile == context.filesDir.canonicalFile && parent.name in directories)
        require(canonical.name.matches(Regex("[A-Za-z0-9_.-]{1,180}")))
        return canonical
    }

    private fun aad(file: File): ByteArray = (file.parentFile!!.name + "/" + file.name).toByteArray(Charsets.UTF_8)

    private fun encrypted(file: File): Boolean = file.isFile && file.inputStream().use { input ->
        val header = ByteArray(magic.size)
        input.read(header) == header.size && header.contentEquals(magic)
    }

    private fun hasEncrypted(context: Context): Boolean = directories.any { dir ->
        File(context.filesDir, dir).listFiles()?.any { encrypted(it) } == true
    }

    private fun encrypt(context: Context, file: File, source: InputStream) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, KeyVault.mediaKey { !hasEncrypted(context) })
        require(cipher.iv.size == 12)
        cipher.updateAAD(aad(file))
        val atomic = AtomicFile(file)
        val output = atomic.startWrite()
        try {
            output.write(magic)
            output.write(cipher.iv)
            val buffer = ByteArray(8192)
            while (true) {
                val n = source.read(buffer)
                if (n < 0) break
                cipher.update(buffer, 0, n)?.let { output.write(it) }
            }
            output.write(cipher.doFinal())
            atomic.finishWrite(output)
        } catch (e: Exception) {
            atomic.failWrite(output)
            throw e
        }
    }

    @Synchronized
    fun write(context: Context, file: File, bytes: ByteArray) {
        require(bytes.size <= MAX_READ)
        val target = checked(context, file)
        bytes.inputStream().use { encrypt(context, target, it) }
    }

    @Synchronized
    fun migrateLegacyFiles(context: Context) {
        for (dir in directories) {
            val folder = File(context.filesDir, dir)
            val names = folder.listFiles()?.filter { it.isFile }?.map {
                it.name.removeSuffix(".new").removeSuffix(".bak")
            }?.distinct().orEmpty()
            for (name in names) {
                val target = checked(context, File(folder, name))
                // Recover a prior interrupted AtomicFile write before examining its header.
                try { AtomicFile(target).openRead().close() } catch (_: java.io.FileNotFoundException) { continue }
                if (!encrypted(target)) target.inputStream().use { encrypt(context, target, it) }
            }
        }
    }

    @Synchronized
    fun read(context: Context, path: String): ByteArray? {
        val file = checked(context, File(path))
        try { AtomicFile(file).openRead().close() } catch (_: java.io.FileNotFoundException) { return null }
        if (!encrypted(file)) file.inputStream().use { encrypt(context, file, it) }
        require(file.length() in 32L..(MAX_READ + 32L))
        val bytes = AtomicFile(file).readFully()
        require(bytes.copyOfRange(0, 4).contentEquals(magic))
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, KeyVault.mediaKey { false }, GCMParameterSpec(128, bytes.copyOfRange(4, 16)))
        cipher.updateAAD(aad(file))
        return cipher.doFinal(bytes.copyOfRange(16, bytes.size))
    }
}
