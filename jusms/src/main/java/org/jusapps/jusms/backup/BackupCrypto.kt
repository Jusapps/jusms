package org.jusapps.jusms.backup

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import java.util.zip.Deflater
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.CipherOutputStream
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * The backup file: a short header, then the payload gzip-compressed and
 * encrypted with AES-256-GCM. The key comes from the password with
 * PBKDF2-HMAC-SHA256; the header (salt, rounds, nonce) is authenticated
 * too, so a changed file or a wrong password fails rather than restoring
 * garbage.
 *
 *     "SMSBAK" | version (1 byte) | rounds (int) | salt (16) | nonce (12) | ciphertext + tag
 */
object BackupCrypto {
    private val MAGIC = "SMSBAK".toByteArray(Charsets.US_ASCII)
    private const val VERSION: Byte = 1
    /** OWASP's figure for PBKDF2-HMAC-SHA256 (2023). */
    const val ROUNDS = 600_000
    private const val SALT = 16
    private const val NONCE = 12
    private const val TAG_BITS = 128

    class Header(val rounds: Int, val salt: ByteArray, val nonce: ByteArray) {
        fun bytes(): ByteArray = java.io.ByteArrayOutputStream().also { b ->
            DataOutputStream(b).apply { write(MAGIC); writeByte(VERSION.toInt()); writeInt(rounds); write(salt); write(nonce) }
        }.toByteArray()
    }

    /** Not a backup file, or one from a newer version of the app. */
    class NotABackup(message: String) : IOException(message)

    /** Wrong password, or the file was changed or cut short. */
    class WrongPassword : IOException("Wrong password, or the file is damaged")

    fun newSalt(): ByteArray = ByteArray(SALT).also { SecureRandom().nextBytes(it) }

    /** The key for [password] and [salt]. Slow on purpose (about a second on a phone). */
    fun deriveKey(password: CharArray, salt: ByteArray, rounds: Int = ROUNDS): SecretKey {
        val spec = PBEKeySpec(password, salt, rounds, 256)
        try {
            val raw = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            return SecretKeySpec(raw, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    /**
     * Writes a backup to [out]: [payload] writes the plain content into the
     * stream it's given (compressed and encrypted on the way). Closes [out].
     */
    fun write(out: OutputStream, key: SecretKey, salt: ByteArray, rounds: Int, payload: (OutputStream) -> Unit) {
        val nonce = ByteArray(NONCE).also { SecureRandom().nextBytes(it) }
        val header = Header(rounds, salt, nonce).bytes()
        out.write(header)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, nonce))
            updateAAD(header)
        }
        // Text compresses about five to ten times; the best level costs little on this size.
        val gzip = object : GZIPOutputStream(CipherOutputStream(out, cipher), 64 * 1024) {
            init { def.setLevel(Deflater.BEST_COMPRESSION) }
        }
        gzip.use { payload(it) }
    }

    /** Reads the header of a backup in [input], leaving the stream at the encrypted part. */
    fun readHeader(input: InputStream): Header {
        val d = DataInputStream(input)
        val magic = ByteArray(MAGIC.size)
        try { d.readFully(magic) } catch (e: IOException) { throw NotABackup("Not a Jusms backup") }
        if (!magic.contentEquals(MAGIC)) throw NotABackup("Not a Jusms backup")
        val version = d.readByte()
        if (version != VERSION) throw NotABackup("Made by a newer version of the app: update it to restore this backup")
        val rounds = d.readInt()
        if (rounds !in 10_000..10_000_000) throw NotABackup("Not a Jusms backup")
        val salt = ByteArray(SALT).also { d.readFully(it) }
        val nonce = ByteArray(NONCE).also { d.readFully(it) }
        return Header(rounds, salt, nonce)
    }

    /**
     * The plain content of the backup whose [header] was just read from
     * [input]. The whole file is checked before anything is returned, so a
     * wrong password throws [WrongPassword] here, not halfway through.
     */
    fun open(input: InputStream, header: Header, key: SecretKey): InputStream {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, header.nonce))
            updateAAD(header.bytes())
        }
        val plain = try {
            cipher.doFinal(input.readBytes())
        } catch (e: javax.crypto.AEADBadTagException) {
            throw WrongPassword()
        } catch (e: java.security.GeneralSecurityException) {
            throw WrongPassword()
        }
        return GZIPInputStream(plain.inputStream(), 64 * 1024)
    }
}
