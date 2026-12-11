package com.nottik.app.utils

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Keys are device-local and available for background capture after device unlock. */
object KeyVault {
    private const val DB_ALIAS = "nottik.database.wrap.v1"
    private const val MEDIA_ALIAS = "nottik.media.v1"

    @Synchronized
    private fun key(alias: String, mayCreate: () -> Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        check(mayCreate()) { "Existing encrypted data has no corresponding key" }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .build())
        return generator.generateKey()
    }

    @Synchronized
    fun databasePassphrase(context: Context, encryptedExists: Boolean): ByteArray {
        val file = File(context.noBackupFilesDir, "database-key-v1")
        val atomic = AtomicFile(file)
        if (file.exists() || File(file.path + ".bak").exists()) {
            val wrapped = atomic.readFully()
            require(wrapped.size == 60)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(DB_ALIAS) { false },
                GCMParameterSpec(128, wrapped.copyOfRange(0, 12)))
            cipher.updateAAD("nottik-db-v1".toByteArray())
            return cipher.doFinal(wrapped.copyOfRange(12, wrapped.size)).also { require(it.size == 32) }
        }
        check(!encryptedExists) { "Database key is missing; existing encrypted database preserved" }
        val random = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(DB_ALIAS) { true })
        cipher.updateAAD("nottik-db-v1".toByteArray())
        val bytes = cipher.iv + cipher.doFinal(random)
        require(bytes.size == 60)
        val stream = atomic.startWrite()
        try {
            stream.write(bytes)
            atomic.finishWrite(stream)
        } catch (e: Exception) {
            atomic.failWrite(stream)
            random.fill(0)
            throw e
        }
        return random
    }

    fun mediaKey(mayCreate: () -> Boolean): SecretKey = key(MEDIA_ALIAS, mayCreate)
}
