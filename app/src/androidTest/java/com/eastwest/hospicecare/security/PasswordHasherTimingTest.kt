package com.eastwest.hospicecare.security

import android.os.Bundle
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * NFR-02 evidence: how long one PBKDF2 hash takes on the device, since login runs exactly
 * one (AuthService.login -> PasswordHasher.verify, which derives the key the same way).
 *
 * Uses the real production PasswordHasher, unchanged. It is timed at:
 *  - 210,000 iterations: PasswordHasher.DEFAULT_ITERATIONS, what the app uses today.
 *  - 600,000 iterations: OWASP's figure for PBKDF2-HMAC-SHA256, to see if raising it fits NFR-02.
 *
 * Results are sent with Instrumentation.sendStatus under the "stream" key, which
 * `adb shell am instrument -w` prints directly. No android.util.Log (SR-10: no logging).
 *
 * Run on its own with adb (see docs/testing/R4-test-results.md), not with
 * connectedDebugAndroidTest, which reinstalls the app and wipes its data.
 */
@RunWith(AndroidJUnit4::class)
class PasswordHasherTimingTest {

    @Test
    fun pbkdf2HashTime_meetsNfr02() {
        // Warm-up, not counted: the first call loads the crypto provider and JIT-compiles
        // the PBKDF2 code, which would make the first timed run look slower than a real login.
        hashOnce(PasswordHasher(DEFAULT))

        val default = timeHashes(DEFAULT)
        val owasp = timeHashes(OWASP)

        report(
            "PBKDF2WithHmacSHA256 timing, $RUNS runs each (ms):\n" +
                line(DEFAULT, default) +
                line(OWASP, owasp)
        )

        // NFR-02: login (including key derivation) completes in under 2 s.
        assertTrue(
            "median at $DEFAULT iterations was ${median(default)} ms, NFR-02 needs < 2000 ms",
            median(default) < 2_000.0
        )
    }

    /** Times [RUNS] hashes at [iterations], returning each duration in milliseconds. */
    private fun timeHashes(iterations: Int): List<Double> {
        val hasher = PasswordHasher(iterations)
        return List(RUNS) {
            // elapsedRealtimeNanos is monotonic: a wall-clock change cannot distort it.
            val start = SystemClock.elapsedRealtimeNanos()
            hashOnce(hasher)
            (SystemClock.elapsedRealtimeNanos() - start) / 1_000_000.0
        }
    }

    // hash() wipes the array it is given, so each call needs a fresh copy.
    // A synthetic test password, never a real one.
    private fun hashOnce(hasher: PasswordHasher) {
        hasher.hash("timing-test-passphrase-only".toCharArray())
    }

    private fun median(values: List<Double>): Double {
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2
    }

    private fun line(iterations: Int, ms: List<Double>): String =
        "  %,d iterations: min %.1f, median %.1f, max %.1f  (all: %s)\n".format(
            iterations, ms.min(), median(ms), ms.max(), ms.joinToString { "%.1f".format(it) }
        )

    /** Prints [text] in the `am instrument` output without using Logcat. */
    private fun report(text: String) {
        val bundle = Bundle().apply { putString("stream", text) }
        InstrumentationRegistry.getInstrumentation().sendStatus(0, bundle)
    }

    private companion object {
        const val RUNS = 5
        const val DEFAULT = PasswordHasher.DEFAULT_ITERATIONS // 210,000
        const val OWASP = 600_000
    }
}
