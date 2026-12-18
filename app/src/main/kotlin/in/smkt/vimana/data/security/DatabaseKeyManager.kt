package `in`.smkt.vimana.data.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Provides the database passphrase. A random 32-byte passphrase is generated once and stored on
 * disk only in encrypted form, wrapped by an AES-GCM key held in the Android Keystore.
 * The passphrase never leaves the device and is never logged.
 */
class DatabaseKeyManager(private val context: Context) {

    private val file get() = File(context.noBackupFilesDir, "db.key")

    fun passphrase(): ByteArray {
        val f = file
        if (f.exists()) return unwrap(f.readBytes())
        val secret = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val tmp = File(f.parentFile, "db.key.tmp")
        tmp.writeBytes(wrap(secret))
        check(tmp.renameTo(f)) { "Could not store database key" }
        return secret
    }

    private fun wrappingKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    private fun wrap(plain: ByteArray): ByteArray {
        val c = Cipher.getInstance(TRANSFORM)
        c.init(Cipher.ENCRYPT_MODE, wrappingKey())
        val iv = c.iv
        return byteArrayOf(iv.size.toByte()) + iv + c.doFinal(plain)
    }

    private fun unwrap(blob: ByteArray): ByteArray {
        val ivLen = blob[0].toInt()
        val iv = blob.copyOfRange(1, 1 + ivLen)
        val c = Cipher.getInstance(TRANSFORM)
        c.init(Cipher.DECRYPT_MODE, wrappingKey(), GCMParameterSpec(128, iv))
        return c.doFinal(blob, 1 + ivLen, blob.size - 1 - ivLen)
    }

    companion object {
        /**
         * Renames the database files and the wrapped key to "<name>.unreadable-<time>" in place. Nothing is deleted,
         * so the old files can still be recovered by hand if the key ever comes back.
         */
        fun setAside(context: Context, dbName: String, nowMillis: Long): String {
            val suffix = ".unreadable-$nowMillis"
            val db = context.getDatabasePath(dbName)
            listOf(db, File(db.path + "-wal"), File(db.path + "-shm"), File(db.path + "-journal"),
                File(context.noBackupFilesDir, "db.key"))
                .filter { it.exists() }
                .forEach { f -> check(f.renameTo(File(f.path + suffix))) { "Could not move ${f.name} aside" } }
            return suffix
        }

        private const val KEYSTORE = "AndroidKeyStore"
        private const val ALIAS = "vimana_db_wrap_v1"
        private const val TRANSFORM = "AES/GCM/NoPadding"
    }
}
