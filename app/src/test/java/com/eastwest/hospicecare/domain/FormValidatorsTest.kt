package com.eastwest.hospicecare.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Validators added for the R1 screens: username, typed dates, date of birth, address. */
class FormValidatorsTest {

    private val today = LocalDate.of(2026, 12, 2)

    @Test
    fun username_acceptsTypicalWorkUsernames() {
        listOf("j.smith", "a_b", "nurse-01", "abc").forEach {
            assertTrue("expected valid: $it", Validators.validateUsername(it).isValid)
        }
    }

    @Test
    fun username_rejectsShortLongOrUnsafe() {
        listOf("", "ab", "a".repeat(51), "j smith", "admin'--", "zoë").forEach {
            assertFalse("expected invalid: $it", Validators.validateUsername(it).isValid)
        }
    }

    @Test
    fun parseUkDate_readsDayMonthYear() {
        assertEquals(LocalDate.of(2026, 2, 1), Validators.parseUkDate("01/02/2026"))
        assertEquals(LocalDate.of(2026, 2, 1), Validators.parseUkDate("1/2/2026"))
    }

    @Test
    fun parseUkDate_rejectsImpossibleOrMalformedDates() {
        listOf("31/02/2026", "29/02/2026", "13/13/2026", "2026-02-01", "01/02/26", "", "today").forEach {
            assertNull("expected null: $it", Validators.parseUkDate(it))
        }
        assertEquals(LocalDate.of(2028, 2, 29), Validators.parseUkDate("29/02/2028")) // leap year
    }

    @Test
    fun dateOfBirth_rejectsFutureAndBefore1900() {
        assertTrue(Validators.validateDateOfBirth(LocalDate.of(1941, 3, 14), today).isValid)
        assertTrue(Validators.validateDateOfBirth(today, today).isValid)
        assertFalse(Validators.validateDateOfBirth(today.plusDays(1), today).isValid)
        assertFalse(Validators.validateDateOfBirth(LocalDate.of(1899, 12, 31), today).isValid)
    }

    @Test
    fun address_acceptsNormalAddresses() {
        listOf("1 Sample Street, Leeds", "Flat 2/3, O'Neill House", "Unit #4, Siân Road").forEach {
            assertTrue("expected valid: $it", Validators.validateAddress(it).isValid)
        }
        assertTrue(Validators.validateAddress("a".repeat(200)).isValid)
    }

    @Test
    fun address_rejectsBlankTooLongOrInjection() {
        listOf("", "  ", "a".repeat(201), "<script>alert(1)</script>", "1 Road'; DROP TABLE patient;--")
            .forEach { assertFalse("expected invalid: $it", Validators.validateAddress(it).isValid) }
    }
}
