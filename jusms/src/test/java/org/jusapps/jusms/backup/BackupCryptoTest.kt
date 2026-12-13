package org.jusapps.jusms.backup

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class BackupCryptoTest {
    // Few rounds: the format, not the slowness, is under test.
    private val rounds = 20_000
    private val content = ("Rs. 512.00 debited from a/c. Bal 4321.50\n".repeat(500)).toByteArray()

    private fun backup(password: String): ByteArray {
        val salt = BackupCrypto.newSalt()
        val key = BackupCrypto.deriveKey(password.toCharArray(), salt, rounds)
        val out = ByteArrayOutputStream()
        BackupCrypto.write(out, key, salt, rounds) { it.write(content) }
        return out.toByteArray()
    }

    private fun restore(file: ByteArray, password: String): ByteArray {
        val input = ByteArrayInputStream(file)
        val header = BackupCrypto.readHeader(input)
        val key = BackupCrypto.deriveKey(password.toCharArray(), header.salt, header.rounds)
        return BackupCrypto.open(input, header, key).readBytes()
    }

    @Test fun roundTripAndCompresses() {
        val file = backup("correct horse")
        assertArrayEquals(content, restore(file, "correct horse"))
        assertTrue("compressed: ${file.size} of ${content.size}", file.size < content.size / 5)
    }

    @Test(expected = BackupCrypto.WrongPassword::class)
    fun wrongPassword() { restore(backup("correct horse"), "wrong horse") }

    @Test(expected = BackupCrypto.WrongPassword::class)
    fun tamperedBody() {
        val file = backup("pw")
        file[file.size - 40] = (file[file.size - 40].toInt() xor 1).toByte()
        restore(file, "pw")
    }

    @Test(expected = BackupCrypto.WrongPassword::class)
    fun tamperedHeaderRounds() {
        // The header is authenticated: changing the rounds can't go unnoticed.
        val file = backup("pw")
        file[10] = (file[10].toInt() xor 1).toByte()
        restore(file, "pw")
    }

    @Test(expected = BackupCrypto.NotABackup::class)
    fun notABackup() { restore("hello world, not a backup".toByteArray(), "pw") }

    @Test fun differentSaltsGiveDifferentFiles() {
        assertTrue(!backup("pw").contentEquals(backup("pw")))
    }
}
