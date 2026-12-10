package com.eastwest.hospicecare.audit

import com.eastwest.hospicecare.data.dao.AuditLogDao
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * SR-18 / MUC-08: the audit DAO can add entries and read them, nothing else.
 *
 * Two independent checks, because Room's annotations (@Update, @Delete, @Query)
 * are not kept at runtime, so reflection alone cannot see them:
 *  1. Reflection: every method is an insert or a read (observe/find/count).
 *  2. Source scan: the DAO file has no @Update, @Delete, @Upsert, REPLACE, or SQL
 *     that changes rows.
 * If someone adds a delete method, this test fails and the change cannot merge.
 */
class AuditLogDaoAppendOnlyTest {

    @Test
    fun everyMethodIsAnInsertOrARead() {
        val names = AuditLogDao::class.java.declaredMethods.map { it.name }
        assertTrue(names.isNotEmpty())
        val allowed = Regex("^(insert|observe|find|count)[A-Za-z]*$")
        names.forEach { assertTrue("unexpected DAO method: $it", allowed.matches(it)) }
        assertEquals("exactly one way in", 1, names.count { it.startsWith("insert") })
    }

    @Test
    fun sourceHasNoUpdateDeleteOrReplace() {
        val source = daoSource()
        listOf("@Update", "@Delete", "@Upsert", "@RawQuery", "REPLACE").forEach {
            assertFalse("AuditLogDao must not contain $it", source.contains(it))
        }
        // Every SQL statement in a @Query must be a SELECT.
        val queries = Regex("@Query\\(\\s*\"\"\"(.*?)\"\"\"|@Query\\(\\s*\"(.*?)\"", RegexOption.DOT_MATCHES_ALL)
            .findAll(source).map { (it.groupValues[1] + it.groupValues[2]).trim() }.toList()
        assertTrue("found the queries", queries.isNotEmpty())
        queries.forEach { sql ->
            assertTrue("not a SELECT: $sql", sql.startsWith("SELECT", ignoreCase = true))
            listOf("UPDATE ", "DELETE ", "INSERT ", "DROP ").forEach { verb ->
                assertFalse("$verb in: $sql", sql.uppercase().contains(verb))
            }
        }
    }

    /**
     * The DAO's code with comments removed, so the KDoc explaining that there is
     * "no @Update or @Delete" does not trip the check.
     * Gradle runs unit tests from the module folder (app/); the repo root works too.
     */
    private fun daoSource(): String {
        val path = "src/main/java/com/eastwest/hospicecare/data/dao/AuditLogDao.kt"
        val file = listOf(File(path), File("app/$path")).first { it.exists() }
        return file.readText()
            .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "") // block and KDoc comments
            .replace(Regex("//[^\n]*"), "") // line comments
    }
}
