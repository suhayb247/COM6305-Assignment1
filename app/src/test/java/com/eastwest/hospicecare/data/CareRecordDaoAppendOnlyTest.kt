package com.eastwest.hospicecare.data

import com.eastwest.hospicecare.data.dao.CareRecordDao
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * US-15 / MUC-08 / threat T03: the care record DAO can add versions and read
 * them, nothing else, so an earlier version cannot be changed or removed.
 *
 * Same two checks as AuditLogDaoAppendOnlyTest, because Room's annotations are
 * not kept at runtime:
 *  1. Reflection: every method is an insert or a read (find/observe).
 *  2. Source scan: no @Update, @Delete, @Upsert, @RawQuery, REPLACE, and every
 *     @Query is a SELECT.
 */
class CareRecordDaoAppendOnlyTest {

    @Test
    fun everyMethodIsAnInsertOrARead() {
        // The default method insertAmendment makes Kotlin add helpers with names like
        // "insertAmendment\$suspendImpl" and "access\$insertAmendment\$jd". Each one is
        // reduced to the method it belongs to ("insertAmendment") before the check.
        val names = CareRecordDao::class.java.declaredMethods.map { method ->
            method.name.split('$').first { it.isNotEmpty() && it != "access" }
        }.distinct()
        assertTrue(names.isNotEmpty())
        val allowed = Regex("^(insert|find|observe)[A-Za-z]*$")
        names.forEach { assertTrue("unexpected DAO method: $it", allowed.matches(it)) }
        listOf("update", "delete", "upsert", "replace", "remove").forEach { verb ->
            assertFalse("DAO has a $verb method", names.any { it.contains(verb, ignoreCase = true) })
        }
    }

    @Test
    fun sourceHasNoUpdateDeleteOrReplace() {
        val source = daoSource()
        listOf("@Update", "@Delete", "@Upsert", "@RawQuery", "REPLACE").forEach {
            assertFalse("CareRecordDao must not contain $it", source.contains(it))
        }
        val queries = Regex("@Query\\(\\s*\"\"\"(.*?)\"\"\"|@Query\\(\\s*\"(.*?)\"\\s*\\)", RegexOption.DOT_MATCHES_ALL)
            .findAll(source).map { (it.groupValues[1] + it.groupValues[2]).trim() }.toList()
        assertTrue("found the queries", queries.size >= 4)
        queries.forEach { sql ->
            assertTrue("not a SELECT: $sql", sql.startsWith("SELECT", ignoreCase = true))
            listOf("UPDATE ", "DELETE ", "INSERT ", "DROP ").forEach { verb ->
                assertFalse("$verb in: $sql", sql.uppercase().contains(verb))
            }
        }
    }

    /** The DAO source with comments removed. Gradle runs unit tests from app/; the repo root works too. */
    private fun daoSource(): String {
        val path = "src/main/java/com/eastwest/hospicecare/data/dao/CareRecordDao.kt"
        val file = listOf(File(path), File("app/$path")).first { it.exists() }
        return file.readText()
            .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
            .replace(Regex("//[^\n]*"), "")
    }
}
