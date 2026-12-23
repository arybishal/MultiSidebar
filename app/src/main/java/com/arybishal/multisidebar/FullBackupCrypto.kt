package com.arybishal.multisidebar

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Pure-JVM crypto/zip for the encrypted full backup (unit-testable).
 * Format: magic "MSBK1" | salt(16) | iv(12) | AES-256-GCM ciphertext
 * of a ZIP. Key = PBKDF2-HmacSHA256(password, salt, 120k). The
 * password is entered in-app at export/import and never stored.
 */
object FullBackupCrypto {
    private val MAGIC = "MSBK1".toByteArray(Charsets.US_ASCII)
    private const val ITERATIONS = 120_000

    private fun key(password: CharArray, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, ITERATIONS, 256)
        val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(bytes, "AES")
    }

    fun encrypt(plain: ByteArray, password: CharArray): ByteArray {
        val rnd = SecureRandom()
        val salt = ByteArray(16).also { rnd.nextBytes(it) }
        val iv = ByteArray(12).also { rnd.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(password, salt),
            GCMParameterSpec(128, iv))
        val out = ByteArrayOutputStream()
        out.write(MAGIC); out.write(salt); out.write(iv)
        out.write(cipher.doFinal(plain))
        return out.toByteArray()
    }

    /** Throws on wrong password / corrupt file (GCM auth tag). */
    fun decrypt(data: ByteArray, password: CharArray): ByteArray {
        require(data.size > MAGIC.size + 16 + 12) { "Not a full backup file" }
        require(data.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) {
            "Not a Multi Sidebar full backup file"
        }
        val salt = data.copyOfRange(MAGIC.size, MAGIC.size + 16)
        val iv = data.copyOfRange(MAGIC.size + 16, MAGIC.size + 28)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(password, salt),
            GCMParameterSpec(128, iv))
        return cipher.doFinal(data.copyOfRange(MAGIC.size + 28, data.size))
    }

    /** Streaming variants for large profile data (no whole-file RAM). */
    fun encryptStream(input: java.io.InputStream,
                      output: java.io.OutputStream, password: CharArray) {
        val rnd = SecureRandom()
        val salt = ByteArray(16).also { rnd.nextBytes(it) }
        val iv = ByteArray(12).also { rnd.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(password, salt),
            GCMParameterSpec(128, iv))
        output.write(MAGIC); output.write(salt); output.write(iv)
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf); if (n < 0) break
            cipher.update(buf, 0, n)?.let { output.write(it) }
        }
        output.write(cipher.doFinal())
        output.flush()
    }

    fun decryptStream(input: java.io.InputStream,
                      output: java.io.OutputStream, password: CharArray) {
        val header = ByteArray(MAGIC.size + 28)
        var read = 0
        while (read < header.size) {
            val n = input.read(header, read, header.size - read)
            require(n >= 0) { "Not a full backup file" }
            read += n
        }
        require(header.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) {
            "Not a Multi Sidebar full backup file"
        }
        val salt = header.copyOfRange(MAGIC.size, MAGIC.size + 16)
        val iv = header.copyOfRange(MAGIC.size + 16, MAGIC.size + 28)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(password, salt),
            GCMParameterSpec(128, iv))
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf); if (n < 0) break
            cipher.update(buf, 0, n)?.let { output.write(it) }
        }
        output.write(cipher.doFinal()) // throws on wrong password
        output.flush()
    }

    fun zip(entries: List<Pair<String, ByteArray>>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            for ((name, bytes) in entries) {
                z.putNextEntry(ZipEntry(name)); z.write(bytes); z.closeEntry()
            }
        }
        return out.toByteArray()
    }

    fun unzip(data: ByteArray): List<Pair<String, ByteArray>> {
        val list = mutableListOf<Pair<String, ByteArray>>()
        ZipInputStream(ByteArrayInputStream(data)).use { z ->
            var e = z.nextEntry
            while (e != null) {
                if (!e.isDirectory) list.add(e.name to z.readBytes())
                e = z.nextEntry
            }
        }
        return list
    }
}
