package com.eastwest.hospicecare.domain

/**
 * Password policy for SR-02, following NIST SP 800-63B-4:
 *  - at least 15 characters (single-factor password)
 *  - at most 128 characters (see [MAX_LENGTH])
 *  - no composition rules such as "must include a digit and a symbol". NIST
 *    dropped these because people meet them predictably ("Password1!"), and
 *    length adds more strength than complexity rules do.
 *  - reject passwords on a blocklist of common and service-specific passwords
 *
 * Applied when a password is set (first-run admin now, staff accounts in US-08),
 * never at login, so a policy change cannot lock existing users out.
 *
 * Returns the same [ValidationResult] type as [Validators], so a form can show
 * password errors the same way as any other field error.
 */
class PasswordPolicy(private val blocklist: List<CharArray> = loadDefaultBlocklist()) {

    fun check(password: CharArray): ValidationResult {
        // Count Unicode code points, not Java chars. An emoji or some accented
        // letters take two chars, but NIST says each counts as one character.
        val length = Character.codePointCount(password, 0, password.size)
        return when {
            length < MIN_LENGTH ->
                ValidationResult.Invalid("Password must be at least $MIN_LENGTH characters")
            length > MAX_LENGTH ->
                ValidationResult.Invalid("Password must be $MAX_LENGTH characters or fewer")
            isBlocklisted(password) ->
                ValidationResult.Invalid("This password is too common. Choose a different one")
            else -> ValidationResult.Valid
        }
    }

    // Compare char by char instead of building a String from the password, so no
    // copy of the password is left in memory where it cannot be cleared.
    private fun isBlocklisted(password: CharArray): Boolean =
        blocklist.any { entry ->
            entry.size == password.size &&
                entry.indices.all { i -> entry[i].lowercaseChar() == password[i].lowercaseChar() }
        }

    companion object {
        const val MIN_LENGTH = 15

        // NIST requires allowing at least 64 characters. The upper limit exists
        // because PBKDF2 hashes the whole password every iteration, so a huge
        // "password" could be used to make the app burn CPU (denial of service).
        const val MAX_LENGTH = 128

        private const val BLOCKLIST_RESOURCE = "/common-passwords.txt"

        /**
         * Loads the blocklist from src/main/resources/common-passwords.txt. A
         * standard Java resource is packaged into the APK and is also available to
         * plain JVM unit tests, which an Android res/raw file is not.
         */
        fun loadDefaultBlocklist(): List<CharArray> {
            val stream = PasswordPolicy::class.java.getResourceAsStream(BLOCKLIST_RESOURCE)
                ?: error("Password blocklist resource is missing") // fail closed, not silently empty
            return stream.bufferedReader().useLines { lines ->
                lines.map { it.trim() }
                    .filter { it.isNotEmpty() && !it.startsWith("#") }
                    .map { it.lowercase().toCharArray() }
                    .toList()
            }
        }
    }
}
