package com.eastwest.hospicecare.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.SecureRandom

/** US-17: how the app tells a plaintext R1/R2 database from an encrypted one. */
class SqliteHeaderTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun file(bytes: ByteArray) = tmp.newFile().apply { writeBytes(bytes) }

    @Test
    fun plainSqliteHeader_isPlaintext() {
        assertTrue(SqliteHeader.isPlaintext(file(SqliteHeader.PLAINTEXT_MAGIC + ByteArray(4080))))
    }

    @Test
    fun randomBytes_likeAnEncryptedFile_isNotPlaintext() {
        assertFalse(SqliteHeader.isPlaintext(file(ByteArray(4096).also(SecureRandom()::nextBytes))))
    }

    @Test
    fun missingEmptyOrShortFile_isNotPlaintext() {
        assertFalse(SqliteHeader.isPlaintext(File(tmp.root, "absent.db")))
        assertFalse(SqliteHeader.isPlaintext(file(ByteArray(0))))
        assertFalse(SqliteHeader.isPlaintext(file(SqliteHeader.PLAINTEXT_MAGIC.copyOf(10))))
    }
}
