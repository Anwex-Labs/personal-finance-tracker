package dev.imagh.pft.app.data.diagnostics

import java.io.DataInputStream
import java.io.File
import java.io.IOException

/** The first 16 bytes of every unencrypted SQLite database file (https://www.sqlite.org/fileformat.html). */
private val PLAIN_SQLITE_HEADER = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

/**
 * Whether the database [file] is encrypted, as its header says (slice H, plan HD10): false when it starts with
 * SQLite's plain header, true when it has 16 other bytes there (SQLCipher starts with a random salt), and **null when
 * they cannot be read** (no file, fewer than 16 bytes, or a read that fails), so that nothing unknown ever reads as
 * encrypted. It says the file is not a plain SQLite one, not which cipher or key protects it.
 *
 * SQLCipher's `PRAGMA cipher_version` cannot answer this: it names the library, on a plaintext file too.
 *
 * Closing the stream drops this process's POSIX locks on the file (https://www.sqlite.org/howtocorrupt.html §2.2).
 * That is harmless only while no other process opens the database; keep it so, or stop reading the live file.
 */
fun isEncryptedDatabaseFile(file: File): Boolean? =
    try {
        val header = ByteArray(PLAIN_SQLITE_HEADER.size)
        DataInputStream(file.inputStream()).use { it.readFully(header) }
        !header.contentEquals(PLAIN_SQLITE_HEADER)
    } catch (_: IOException) {
        null
    }
