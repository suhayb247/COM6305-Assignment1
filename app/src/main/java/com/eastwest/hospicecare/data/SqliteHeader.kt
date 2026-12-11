package com.eastwest.hospicecare.data

import java.io.File

/**
 * Every unencrypted SQLite file starts with these 16 bytes. SQLCipher encrypts the
 * whole file, header included, so an encrypted database starts with random-looking
 * bytes instead (US-17 acceptance: "file is not a database").
 */
object SqliteHeader {

    val PLAINTEXT_MAGIC: ByteArray = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

    /** True if [file] exists and is an ordinary, unencrypted SQLite database. */
    fun isPlaintext(file: File): Boolean {
        if (!file.isFile || file.length() < PLAINTEXT_MAGIC.size) return false
        val header = ByteArray(PLAINTEXT_MAGIC.size)
        file.inputStream().use { input ->
            var read = 0
            while (read < header.size) {
                val n = input.read(header, read, header.size - read)
                if (n < 0) return false
                read += n
            }
        }
        return header.contentEquals(PLAINTEXT_MAGIC)
    }
}
