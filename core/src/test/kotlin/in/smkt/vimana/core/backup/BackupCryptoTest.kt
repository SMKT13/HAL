package `in`.smkt.vimana.core.backup

import kotlin.test.*

class BackupCryptoTest {
    private val pw = "correct horse".toCharArray()
    private val data = """{"tables":{"transactions":[1,2,3]}}""".toByteArray()

    @Test fun roundTrip() {
        val enc = BackupCrypto.encrypt(data, pw, iterations = 20_000)
        assertFalse(String(enc).contains("transactions"), "ciphertext must not contain plaintext")
        assertContentEquals(data, BackupCrypto.decrypt(enc, pw))
    }

    @Test fun wrongPasswordRejected() {
        val enc = BackupCrypto.encrypt(data, pw, iterations = 20_000)
        val e = assertFailsWith<BackupException> { BackupCrypto.decrypt(enc, "wrong password".toCharArray()) }
        assertContains(e.message!!, "Wrong password")
    }

    @Test fun tamperingDetected() {
        val enc = BackupCrypto.encrypt(data, pw, iterations = 20_000)
        enc[enc.size - 5] = (enc[enc.size - 5].toInt() xor 1).toByte()
        assertFailsWith<BackupException> { BackupCrypto.decrypt(enc, pw) }
        val enc2 = BackupCrypto.encrypt(data, pw, iterations = 20_000)
        enc2[20] = (enc2[20].toInt() xor 1).toByte() // salt byte in the authenticated header
        assertFailsWith<BackupException> { BackupCrypto.decrypt(enc2, pw) }
    }

    @Test fun notABackup() { assertFailsWith<BackupException> { BackupCrypto.decrypt(ByteArray(100), pw) } }
    @Test fun shortPasswordRefused() { assertFailsWith<BackupException> { BackupCrypto.encrypt(data, "short".toCharArray()) } }
}
