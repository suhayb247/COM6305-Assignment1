package com.eastwest.hospicecare.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** SR-02 tests (NIST SP 800-63B-4). Uses the real blocklist resource file. */
class PasswordPolicyTest {

    private val policy = PasswordPolicy()

    private fun ok(p: String) = policy.check(p.toCharArray()).isValid

    @Test
    fun accepts15CharactersExactly() = assertTrue(ok("a".repeat(5) + "bcdefghij0"))

    @Test
    fun rejects14Characters() = assertFalse(ok("abcdefghijklmn"))

    @Test
    fun accepts128Characters() = assertTrue(ok("xk".repeat(64)))

    @Test
    fun rejects129Characters() = assertFalse(ok("xk".repeat(64) + "z"))

    @Test
    fun noCompositionRules_lowercasePassphraseIsFine() {
        assertTrue(ok("purple tractor sings loudly"))
    }

    @Test
    fun acceptsUnicodeAndCountsCodePointsNotChars() {
        // 14 letters + 1 emoji = 15 characters, although the emoji takes 2 Java chars.
        assertTrue(ok("abcdefghijklmn😀"))
        // 13 letters + 1 emoji = 14 characters (15 chars), so it must be rejected.
        assertFalse(ok("abcdefghijklm😀"))
    }

    @Test
    fun rejectsBlocklistedPasswords_ignoringCase() {
        listOf("password1234567", "PASSWORD1234567", "123456789012345", "HospiceCare12345")
            .forEach { assertFalse("expected blocked: $it", ok(it)) }
    }

    @Test
    fun blocklistIsExactMatch_notSubstring() {
        assertTrue(ok("password1234567 is my old one, not this"))
    }

    @Test
    fun customBlocklistIsUsed() {
        val custom = PasswordPolicy(blocklist = listOf("my very own secret".toCharArray()))
        assertFalse(custom.check("My Very Own Secret".toCharArray()).isValid)
    }
}
