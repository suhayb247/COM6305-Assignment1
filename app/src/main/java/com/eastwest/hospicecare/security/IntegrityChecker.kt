package com.eastwest.hospicecare.security

/**
 * Runtime integrity checks (SR-16, threat T05, MASVS RESILIENCE-1/4, Mobile Top 10 M7/M8).
 *
 * DECISION: warn and audit, never block. If a check fails, the login screen shows
 * a warning that cannot be dismissed and the audit trail gets an INTEGRITY_WARNING
 * row, but staff can still log in. Why:
 * - Availability of care: a clinician on a home visit may need a patient's care
 *   plan now; locking them out because of a false positive (custom ROM, a tablet
 *   that reports odd build values) could harm a patient.
 * - These checks run on the device, so an attacker with root can hide from them
 *   (Magisk DenyList, Frida hooks). Blocking would give a false sense of security;
 *   the real protections are the encrypted database (SR-06), RBAC in the domain
 *   layer (SR-05) and the audit trail (SR-18).
 * - The warning tells the user and, through the audit log, the administrator, who
 *   can follow it up under the hospice's device policy (MDM, assumption A1).
 * Trade-off accepted: a compromised device can still be used. Server-side
 * attestation (Play Integrity API) would let a future backend refuse such devices;
 * it needs a server and Google Play distribution, so it is documented, not built.
 */
enum class IntegrityIssue(val description: String) {
    ROOTED("The device appears to be rooted"),
    DEBUGGER("A debugger is attached, or the app has been made debuggable"),
    EMULATOR("The app is running on an emulator, not a hospice device"),
    SIGNATURE_MISMATCH("This copy of the app is not signed with the official release key"),
}

/** Build properties used to recognise an emulator (android.os.Build values). */
data class BuildProps(
    val fingerprint: String = "",
    val model: String = "",
    val manufacturer: String = "",
    val brand: String = "",
    val device: String = "",
    val product: String = "",
    val hardware: String = "",
)

/**
 * The raw facts the checks need, read from the device. An interface so that unit
 * tests can supply any combination (FakeDeviceSignals); AndroidDeviceSignals reads
 * the real values. Every method must return a safe default rather than throw.
 */
interface DeviceSignals {
    fun fileExists(path: String): Boolean

    /** android.os.Build.TAGS, e.g. "release-keys". */
    val buildTags: String?

    /** The text of /proc/mounts, or null if it cannot be read. */
    fun mounts(): String?

    fun isPackageInstalled(packageName: String): Boolean

    /** A debugger is attached right now (Debug.isDebuggerConnected). */
    val isDebuggerConnected: Boolean

    /** FLAG_DEBUGGABLE is set on this installed app. */
    val isAppDebuggable: Boolean

    val build: BuildProps

    /** SHA-256 (lower-case hex) of each certificate this APK is signed with; null if unreadable. */
    fun signingCertDigests(): Set<String>?
}

/**
 * Runs every check and returns what it found. Pure logic over [DeviceSignals],
 * so it is fully unit-tested on the JVM (IntegrityCheckerTest).
 *
 * @param isReleaseBuild true for release builds (BuildConfig.DEBUG is false).
 * @param expectedCertSha256 BuildConfig.EXPECTED_CERT_SHA256: the release
 *   certificate's digest, computed by Gradle from the keystore. Empty when the build
 *   was not signed with the release key; the signature check is then skipped.
 */
class IntegrityChecker(
    private val signals: DeviceSignals,
    private val isReleaseBuild: Boolean,
    private val expectedCertSha256: String,
) {

    fun check(): Set<IntegrityIssue> = buildSet {
        if (isRooted()) add(IntegrityIssue.ROOTED)
        if (isDebugged()) add(IntegrityIssue.DEBUGGER)
        if (looksLikeEmulator(signals.build)) add(IntegrityIssue.EMULATOR)
        if (signatureMismatch()) add(IntegrityIssue.SIGNATURE_MISMATCH)
    }

    /** Any one common root indicator is enough. */
    internal fun isRooted(): Boolean =
        SU_PATHS.any(signals::fileExists) ||
            signals.buildTags?.contains("test-keys") == true || // built with public test keys, not a vendor's
            signals.mounts()?.let(::isSystemWritable) == true ||
            ROOT_PACKAGES.any(signals::isPackageInstalled)

    /**
     * A debugger is attached, in any build. Or a RELEASE build has FLAG_DEBUGGABLE,
     * which Gradle never sets (isDebuggable = false), so someone rebuilt the APK
     * (debug builds are always debuggable, so the flag means nothing there).
     */
    internal fun isDebugged(): Boolean =
        signals.isDebuggerConnected || (isReleaseBuild && signals.isAppDebuggable)

    /**
     * Release builds only: the APK must be signed by exactly the release certificate.
     * A repackaged app (e.g. with RBAC checks patched out, T05) has to be re-signed
     * with the attacker's key, which changes the digest. If the certificate cannot be
     * read, that is reported as a mismatch: there is no proof the app is genuine.
     */
    internal fun signatureMismatch(): Boolean {
        val expected = normalise(expectedCertSha256)
        if (!isReleaseBuild || expected.isEmpty()) return false
        val actual = signals.signingCertDigests()?.map(::normalise)?.toSet() ?: return true
        return actual != setOf(expected)
    }

    companion object {
        /** Where su binaries are usually installed by rooting tools. */
        val SU_PATHS = listOf(
            "/system/bin/su", "/system/xbin/su", "/sbin/su", "/system/su", "/su/bin/su",
            "/system/bin/failsafe/su", "/system/sd/xbin/su", "/vendor/bin/su",
            "/data/local/su", "/data/local/bin/su", "/data/local/xbin/su",
            "/system/app/Superuser.apk",
        )

        /**
         * Well-known root manager apps. Also listed under <queries> in the manifest,
         * because from Android 11 an app cannot see other apps unless it declares them.
         * Magisk can hide itself under a random package name, so this list is a hint, not proof.
         */
        val ROOT_PACKAGES = listOf(
            "com.topjohnwu.magisk",
            "eu.chainfire.supersu",
            "com.koushikdutta.superuser",
            "com.noshufou.android.su",
            "com.thirdparty.superuser",
            "com.yellowes.su",
            "com.kingroot.kinguser",
            "me.weishu.kernelsu",
        )

        private val SYSTEM_MOUNT_POINTS = setOf("/system", "/system_root", "/vendor")

        /**
         * True if a system partition is mounted read-write. /proc/mounts lines look like
         * "/dev/block/dm-0 /system ext4 ro,seclabel,relatime 0 0":
         * device, mount point, type, options. A normal device mounts system read-only;
         * rooting tools often remount it "rw" to install su.
         * "/" counts only when it is a real partition: on devices upgraded to Android 10
         * from 9 or earlier without system-as-root, "/" is a "rootfs" ramdisk that is
         * always rw, which is normal.
         */
        fun isSystemWritable(mounts: String): Boolean = mounts.lineSequence().any { line ->
            val fields = line.trim().split(Regex("\\s+"))
            if (fields.size < 4) return@any false
            val mountPoint = fields[1]
            val type = fields[2]
            val readWrite = "rw" in fields[3].split(',')
            val isSystem = mountPoint in SYSTEM_MOUNT_POINTS ||
                (mountPoint == "/" && type != "rootfs" && type != "tmpfs")
            readWrite && isSystem
        }

        /**
         * Heuristics for the Android Studio emulator (goldfish/ranchu), Genymotion and
         * other common emulators. Real devices report their vendor's values.
         */
        fun looksLikeEmulator(b: BuildProps): Boolean {
            val fingerprint = b.fingerprint.lowercase()
            val model = b.model.lowercase()
            val product = b.product.lowercase()
            val hardware = b.hardware.lowercase()
            return fingerprint.startsWith("generic") ||
                fingerprint.contains("emulator") ||
                fingerprint.contains("/sdk_gphone") ||
                hardware in setOf("goldfish", "ranchu", "vbox86") ||
                model.contains("emulator") ||
                model.contains("android sdk built for") ||
                model.startsWith("sdk_gphone") ||
                product.startsWith("sdk") ||
                product.contains("emulator") ||
                product.contains("simulator") ||
                b.manufacturer.contains("Genymotion", ignoreCase = true) ||
                (b.brand.startsWith("generic") && b.device.startsWith("generic"))
        }

        /** "CF:AF:83..." (keytool style) and "cfaf83..." (apksigner style) compare equal. */
        fun normalise(digest: String): String = digest.replace(":", "").trim().lowercase()
    }
}

/**
 * What the app does about the result. There is deliberately no "block" outcome:
 * see the decision at the top of this file.
 */
sealed interface IntegrityDecision {
    /** Every check passed. */
    data object Trusted : IntegrityDecision

    /** At least one check failed: show the warning and audit it, but let staff continue. */
    data class Warn(val issues: Set<IntegrityIssue>) : IntegrityDecision

    companion object {
        fun from(issues: Set<IntegrityIssue>): IntegrityDecision =
            if (issues.isEmpty()) Trusted else Warn(issues)
    }
}
