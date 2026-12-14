package `in`.smkt.vimana.core.backup

import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class BackupException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Password-based backup encryption: PBKDF2-HMAC-SHA256 → AES-256-GCM.
 * Layout: magic "VMNBAK01" | iterations (int) | salt (16) | iv (12) | ciphertext+tag.
 * The header is authenticated as associated data, so tampering with it fails decryption.
 */
object BackupCrypto {
    private val MAGIC = "VMNBAK01".toByteArray()
    const val ITERATIONS = 310_000
    const val MIN_PASSWORD = 8
    private const val SALT = 16
    private const val IV = 12

    fun encrypt(plain: ByteArray, password: CharArray, iterations: Int = ITERATIONS, random: SecureRandom = SecureRandom()): ByteArray {
        if (password.size < MIN_PASSWORD) throw BackupException("Password must be at least $MIN_PASSWORD characters")
        val salt = ByteArray(SALT).also(random::nextBytes)
        val iv = ByteArray(IV).also(random::nextBytes)
        val header = ByteBuffer.allocate(MAGIC.size + 4 + SALT + IV).put(MAGIC).putInt(iterations).put(salt).put(iv).array()
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key(password, salt, iterations), GCMParameterSpec(128, iv))
        c.updateAAD(header)
        return header + c.doFinal(plain)
    }

    fun decrypt(data: ByteArray, password: CharArray): ByteArray {
        val headerLen = MAGIC.size + 4 + SALT + IV
        if (data.size < headerLen + 16 || !data.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) throw BackupException("This is not a Vimana backup file")
        val b = ByteBuffer.wrap(data)
        b.position(MAGIC.size)
        val iterations = b.int
        if (iterations !in 10_000..10_000_000) throw BackupException("Backup header is damaged")
        val salt = ByteArray(SALT).also { b.get(it) }
        val iv = ByteArray(IV).also { b.get(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(password, salt, iterations), GCMParameterSpec(128, iv))
        c.updateAAD(data, 0, headerLen)
        return try { c.doFinal(data, headerLen, data.size - headerLen) } catch (e: AEADBadTagException) {
            throw BackupException("Wrong password, or the file is damaged", e)
        } catch (e: GeneralSecurityException) { throw BackupException("Could not decrypt the backup", e) }
    }

    private fun key(password: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        try { return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES") } finally { spec.clearPassword() }
    }
}
