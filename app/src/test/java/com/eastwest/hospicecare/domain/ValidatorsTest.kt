package com.eastwest.hospicecare.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * White-box unit tests for US-06 (FR-06, SR-09). Every value here is synthetic.
 */
class ValidatorsTest {

    // ---- Names --------------------------------------------------------------

    @Test
    fun name_acceptsLettersSpacesHyphensApostrophes() {
        listOf("Ann", "Mary-Jane", "O'Brien", "Anne Marie", "Zoë", "A").forEach {
            assertTrue("expected valid: $it", Validators.validateName(it).isValid)
        }
    }

    @Test
    fun name_acceptsExactly50Characters() {
        assertTrue(Validators.validateName("A".repeat(50)).isValid)
    }

    @Test
    fun name_rejects51Characters() {
        assertFalse(Validators.validateName("A".repeat(51)).isValid)
    }

    @Test
    fun name_rejectsBlankDigitsSymbolsAndLeadingPunctuation() {
        listOf("", "   ", "Ann2", "Ann!", "-Ann", "'", "<script>").forEach {
            assertFalse("expected invalid: $it", Validators.validateName(it).isValid)
        }
    }

    /** MUC-04: SQL injection payload typed into a name field is refused. */
    @Test
    fun name_rejectsSqlInjectionPayload() {
        assertFalse(Validators.validateName("' OR 1=1 --").isValid)
        assertFalse(Validators.validateName("Robert'); DROP TABLE patient;--").isValid)
    }

    // ---- UK phone -----------------------------------------------------------

    @Test
    fun phone_acceptsUkMobileAndLandlineFormats() {
        listOf("07700900123", "07700 900123", "+447700900123", "020 7946 0000", "0113-496-0000")
            .forEach { assertTrue("expected valid: $it", Validators.validateUkPhone(it).isValid) }
    }

    @Test
    fun phone_rejectsWrongLengthForeignOrLetters() {
        listOf("", "0770090012", "077009001234", "+15551234567", "0770O900123", "08001234567")
            .forEach { assertFalse("expected invalid: $it", Validators.validateUkPhone(it).isValid) }
    }

    // ---- Email --------------------------------------------------------------

    @Test
    fun email_acceptsNormalAddresses() {
        listOf("nurse@example.org", "a.b+tag@hospice.example.co.uk").forEach {
            assertTrue("expected valid: $it", Validators.validateEmail(it).isValid)
        }
    }

    @Test
    fun email_rejectsMalformedAddresses() {
        listOf("", "nurse", "nurse@", "@example.org", "nurse@example", "nu rse@example.org",
            "nurse@@example.org", "a..b@example.org", "<a>@example.org")
            .forEach { assertFalse("expected invalid: $it", Validators.validateEmail(it).isValid) }
    }

    // ---- Dates --------------------------------------------------------------

    private val today = LocalDate.of(2026, 12, 2)

    @Test
    fun dates_acceptAdmissionOnOrAfterReferral() {
        assertTrue(Validators.validateAdmissionDates(today.minusDays(5), today.minusDays(1), today).isValid)
        assertTrue(Validators.validateAdmissionDates(today, today, today).isValid) // same day is allowed
    }

    @Test
    fun dates_rejectAdmissionBeforeReferral() {
        assertFalse(Validators.validateAdmissionDates(today.minusDays(1), today.minusDays(2), today).isValid)
    }

    @Test
    fun dates_rejectFutureDates() {
        assertFalse(Validators.validateAdmissionDates(today, today.plusDays(1), today).isValid)
        assertFalse(Validators.validateAdmissionDates(today.plusDays(1), today.plusDays(2), today).isValid)
    }

    // ---- NHS number (modulus 11) -------------------------------------------

    @Test
    fun nhs_acceptsValidSyntheticNumbers() {
        // 999 0000 018: weighted sum 245, 245 % 11 = 3, 11 - 3 = 8 -> last digit 8.
        assertTrue(Validators.validateNhsNumber("9990000018").isValid)
        assertTrue(Validators.validateNhsNumber("999 000 0018").isValid)
        // 999 000 0050: sum 253, 253 % 11 = 0, 11 - 0 = 11 -> check digit 0.
        assertTrue(Validators.validateNhsNumber("9990000050").isValid)
    }

    @Test
    fun nhs_rejectsWrongCheckDigit() {
        assertFalse(Validators.validateNhsNumber("9990000019").isValid)
    }

    @Test
    fun nhs_rejectsWhenCheckDigitWouldBe10() {
        // 999 000 000x: sum 243, 243 % 11 = 1, 11 - 1 = 10 -> no valid last digit exists.
        (0..9).forEach {
            assertFalse(Validators.validateNhsNumber("999000000$it").isValid)
        }
    }

    @Test
    fun nhs_rejectsWrongLengthOrNonDigits() {
        listOf("", "999000001", "99900000188", "99900000AB", "999-000-0018").forEach {
            assertFalse("expected invalid: $it", Validators.validateNhsNumber(it).isValid)
        }
    }
}
