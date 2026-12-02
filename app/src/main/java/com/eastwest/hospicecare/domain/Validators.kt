package com.eastwest.hospicecare.domain

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle

/**
 * Result of validating one input. A sealed interface forces callers to handle
 * both cases, so a form cannot accidentally treat "not checked" as "valid".
 */
sealed interface ValidationResult {
    data object Valid : ValidationResult
    data class Invalid(val message: String) : ValidationResult

    val isValid: Boolean get() = this is Valid
}

/**
 * Input validation rules for US-06 (FR-06, SR-09).
 *
 * This lives in the domain layer, not the UI, so the same rules run whether data
 * arrives from a Compose form, a test or any future entry point (SR-09: the
 * "server-side equivalent"). Validation is an allow-list: we describe what good
 * input looks like and reject everything else, which is also what blocks
 * injection payloads such as `' OR 1=1 --` (MUC-04). Room's parameterised DAOs
 * (SR-08) are the second, independent defence against SQL injection.
 *
 * Error messages never echo the user's input back, so patient data cannot leak
 * into logs or crash reports through an error string.
 *
 * Plain Kotlin (no android.* classes such as android.util.Patterns), so it runs
 * in fast JVM unit tests.
 */
object Validators {

    const val NAME_MAX_LENGTH = 50
    const val EMAIL_MAX_LENGTH = 254 // practical limit from RFC 5321

    // \p{L} = any Unicode letter, so names such as "Zoë" or "Siân" are accepted.
    // The first character must be a letter, then up to 49 letters, spaces,
    // hyphens or apostrophes. That gives 1–50 characters in total and rejects
    // input that is only punctuation, such as "---".
    private val NAME_REGEX = Regex("^\\p{L}[\\p{L} '\\-]{0,49}$")

    // After spaces and hyphens are removed: a UK number starts with 0 or +44, then
    //  - mobile:   7 followed by exactly 9 digits (07700 900123), or
    //  - landline: 1, 2 or 3 followed by 8 or 9 digits (a few old area codes are
    //    one digit shorter).
    // Examples use Ofcom's reserved drama/test ranges, never real numbers.
    private val UK_PHONE_REGEX = Regex("^(?:0|\\+44)(?:7\\d{9}|[123]\\d{8,9})$")

    // Pragmatic "RFC-style" pattern: local part @ domain . top-level domain
    // (at least 2 letters). Full RFC 5322 allows far more, but this matches
    // real work emails and rejects spaces, quotes and angle brackets.
    private val EMAIL_REGEX = Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")

    fun validateName(input: String): ValidationResult = when {
        input.isBlank() -> ValidationResult.Invalid("Name is required")
        input.length > NAME_MAX_LENGTH ->
            ValidationResult.Invalid("Name must be $NAME_MAX_LENGTH characters or fewer")
        !NAME_REGEX.matches(input) ->
            ValidationResult.Invalid("Use letters, spaces, hyphens and apostrophes only")
        else -> ValidationResult.Valid
    }

    fun validateUkPhone(input: String): ValidationResult {
        if (input.isBlank()) return ValidationResult.Invalid("Phone number is required")
        // People type numbers with spaces or hyphens, so remove them before the check.
        val compact = input.replace(" ", "").replace("-", "")
        return if (UK_PHONE_REGEX.matches(compact)) {
            ValidationResult.Valid
        } else {
            ValidationResult.Invalid("Enter a UK phone number, for example 07700 900123")
        }
    }

    fun validateEmail(input: String): ValidationResult = when {
        input.isBlank() -> ValidationResult.Invalid("Email is required")
        input.length > EMAIL_MAX_LENGTH -> ValidationResult.Invalid("Email is too long")
        // The regex allows dots, so ".." is rejected separately (not valid in a real address).
        !EMAIL_REGEX.matches(input) || input.contains("..") ->
            ValidationResult.Invalid("Enter a valid email address")
        else -> ValidationResult.Valid
    }

    /**
     * Referral and admission dates: neither may be in the future, and admission
     * cannot come before referral.
     *
     * [today] is a parameter rather than calling LocalDate.now() inside, so unit
     * tests can fix the date and stay repeatable.
     */
    fun validateAdmissionDates(
        referral: LocalDate,
        admission: LocalDate,
        today: LocalDate,
    ): ValidationResult = when {
        referral.isAfter(today) -> ValidationResult.Invalid("Referral date cannot be in the future")
        admission.isAfter(today) -> ValidationResult.Invalid("Admission date cannot be in the future")
        admission.isBefore(referral) ->
            ValidationResult.Invalid("Admission date cannot be before the referral date")
        else -> ValidationResult.Valid
    }

    // ---- Added for the R1 screens (first-run setup and patient form) --------

    const val ADDRESS_MAX_LENGTH = 200
    private val EARLIEST_DATE_OF_BIRTH: LocalDate = LocalDate.of(1900, 1, 1)

    // 3 to 50 letters, digits, dots, underscores or hyphens, such as "j.smith".
    private val USERNAME_REGEX = Regex("^[A-Za-z0-9._-]{3,50}$")

    // Letters, digits, spaces and the punctuation real addresses use. Rejects
    // characters such as < > ; = " that only appear in injection attempts.
    private val ADDRESS_REGEX = Regex("^[\\p{L}0-9 ,.'\\-/#]+$")

    // UK order, day/month/year. STRICT rejects impossible dates such as 31/02/2026
    // instead of quietly rolling them over to 3 March. "uuuu" is the ISO year,
    // which STRICT mode needs; "d/M" accepts both 1/2/2026 and 01/02/2026.
    private val UK_DATE: DateTimeFormatter =
        DateTimeFormatter.ofPattern("d/M/uuuu").withResolverStyle(ResolverStyle.STRICT)

    fun validateUsername(input: String): ValidationResult = when {
        input.isBlank() -> ValidationResult.Invalid("Username is required")
        !USERNAME_REGEX.matches(input) ->
            ValidationResult.Invalid("3 to 50 letters, digits, dots, hyphens or underscores")
        else -> ValidationResult.Valid
    }

    /** Turns "DD/MM/YYYY" into a date, or returns null if it is not a real date. */
    fun parseUkDate(input: String): LocalDate? =
        try {
            LocalDate.parse(input.trim(), UK_DATE)
        } catch (e: DateTimeParseException) {
            null
        }

    fun validateDateText(input: String): ValidationResult = when {
        input.isBlank() -> ValidationResult.Invalid("Date is required")
        parseUkDate(input) == null -> ValidationResult.Invalid("Enter a real date as DD/MM/YYYY")
        else -> ValidationResult.Valid
    }

    fun validateDateOfBirth(dateOfBirth: LocalDate, today: LocalDate): ValidationResult = when {
        dateOfBirth.isAfter(today) -> ValidationResult.Invalid("Date of birth cannot be in the future")
        dateOfBirth.isBefore(EARLIEST_DATE_OF_BIRTH) -> ValidationResult.Invalid("Enter a date after 1900")
        else -> ValidationResult.Valid
    }

    fun validateAddress(input: String): ValidationResult = when {
        input.isBlank() -> ValidationResult.Invalid("Address is required")
        input.length > ADDRESS_MAX_LENGTH ->
            ValidationResult.Invalid("Address must be $ADDRESS_MAX_LENGTH characters or fewer")
        !ADDRESS_REGEX.matches(input) ->
            ValidationResult.Invalid("Use letters, numbers, spaces and , . ' - / # only")
        else -> ValidationResult.Valid
    }

    /**
     * NHS-format number: 10 digits whose last digit is a modulus 11 check digit.
     * Spaces are allowed for display ("999 000 0018"). Use synthetic numbers only;
     * the 999 range is never issued to real patients.
     *
     * Algorithm (NHS Data Dictionary):
     *  1. Multiply the first 9 digits by weights 10, 9, 8 … 2 and add them up.
     *  2. check = 11 - (sum % 11).
     *  3. If check is 11 it becomes 0. If check is 10 the number is invalid.
     *  4. check must equal the 10th digit.
     */
    fun validateNhsNumber(input: String): ValidationResult {
        val digits = input.replace(" ", "")
        if (digits.length != 10 || !digits.all { it in '0'..'9' }) {
            return ValidationResult.Invalid("NHS number must be 10 digits")
        }

        val sum = (0 until 9).sumOf { i -> (digits[i] - '0') * (10 - i) }
        val check = when (val raw = 11 - (sum % 11)) {
            11 -> 0
            10 -> return ValidationResult.Invalid("Not a valid NHS number")
            else -> raw
        }

        return if (check == digits[9] - '0') {
            ValidationResult.Valid
        } else {
            ValidationResult.Invalid("Not a valid NHS number")
        }
    }
}
