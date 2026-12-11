package `in`.smkt.vimana.data.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Small encrypted store for credentials (e.g. the Upstox Analytics token, the Gemini key).
 * Values are AES-GCM encrypted with a key that never leaves the Android Keystore, stored in
 * no-backup storage, and never logged.
 */
class SecretStore(private val context: Context) {
    private val dir get() = File(context.noBackupFilesDir, "secrets").apply { mkdirs() }

    fun get(name: String): String? {
        val f = File(dir, "$name.bin")
        if (!f.exists()) return null
        return runCatching { String(unwrap(f.readBytes()), Charsets.UTF_8) }.getOrNull()
    }

    fun put(name: String, value: String) {
        val tmp = File(dir, "$name.tmp")
        tmp.writeBytes(wrap(value.toByteArray(Charsets.UTF_8)))
        check(tmp.renameTo(File(dir, "$name.bin"))) { "Could not store secret" }
    }

    fun delete(name: String) { File(dir, "$name.bin").delete() }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        }.generateKey()
    }

    private fun wrap(plain: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        return byteArrayOf(c.iv.size.toByte()) + c.iv + c.doFinal(plain)
    }

    private fun unwrap(blob: ByteArray): ByteArray {
        val n = blob[0].toInt()
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, blob.copyOfRange(1, 1 + n))) }
        return c.doFinal(blob, 1 + n, blob.size - 1 - n)
    }

    companion object {
        private const val ALIAS = "vimana_secrets_v1"
        const val UPSTOX_TOKEN = "upstox_analytics_token"
        const val GEMINI_KEY = "gemini_api_key"
    }
}
