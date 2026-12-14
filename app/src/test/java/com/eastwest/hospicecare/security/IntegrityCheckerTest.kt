package com.eastwest.hospicecare.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every reading can be set per test; the defaults describe a clean, genuine phone. */
data class FakeDeviceSignals(
    val files: Set<String> = emptySet(),
    override val buildTags: String? = "release-keys",
    val mountsText: String? = "/dev/block/dm-0 / ext4 ro,seclabel,relatime 0 0\n" +
        "/dev/block/dm-1 /vendor ext4 ro,seclabel 0 0\n" +
        "/dev/block/dm-5 /data f2fs rw,lazytime,seclabel,nosuid 0 0\n",
    val packages: Set<String> = emptySet(),
    override val isDebuggerConnected: Boolean = false,
    override val isAppDebuggable: Boolean = false,
    override val build: BuildProps = PIXEL,
    val certDigests: Set<String>? = setOf(RELEASE_CERT),
) : DeviceSignals {
    override fun fileExists(path: String) = path in files
    override fun mounts() = mountsText
    override fun isPackageInstalled(packageName: String) = packageName in packages
    override fun signingCertDigests() = certDigests

    companion object {
        const val RELEASE_CERT = "cfaf83f05c151ad5e099ec784d93a66cfa51b1ce1afbe195b49408a9bd89556d"
        const val ATTACKER_CERT = "0000000000000000000000000000000000000000000000000000000000000001"

        val PIXEL = BuildProps(
            fingerprint = "google/husky/husky:15/AP4A.250105.002/12701944:user/release-keys",
            model = "Pixel 8 Pro", manufacturer = "Google", brand = "google",
            device = "husky", product = "husky", hardware = "husky",
        )
        val STUDIO_EMULATOR = BuildProps(
            fingerprint = "google/sdk_gphone64_x86_64/emu64xa:15/AE3A.240806.043/12960925:userdebug/dev-keys",
            model = "sdk_gphone64_x86_64", manufacturer = "Google", brand = "google",
            device = "emu64xa", product = "sdk_gphone64_x86_64", hardware = "ranchu",
        )
    }
}

/**
 * SR-16: the integrity checks and the warn-not-block decision. Each test changes one
 * reading from a clean device and checks that exactly the expected issue appears.
 */
class IntegrityCheckerTest {

    private fun check(signals: FakeDeviceSignals, release: Boolean = true, expected: String = FakeDeviceSignals.RELEASE_CERT) =
        IntegrityChecker(signals, isReleaseBuild = release, expectedCertSha256 = expected).check()

    // ---- Clean device ----------------------------------------------------------------

    @Test
    fun genuineReleaseOnARealPhone_hasNoIssues_andIsTrusted() {
        val issues = check(FakeDeviceSignals())
        assertEquals(emptySet<IntegrityIssue>(), issues)
        assertEquals(IntegrityDecision.Trusted, IntegrityDecision.from(issues))
    }

    // ---- Root --------------------------------------------------------------------------

    @Test
    fun anySuBinary_meansRooted() {
        for (path in IntegrityChecker.SU_PATHS) {
            assertEquals(path, setOf(IntegrityIssue.ROOTED), check(FakeDeviceSignals(files = setOf(path))))
        }
    }

    @Test
    fun testKeysBuild_meansRooted() {
        assertEquals(setOf(IntegrityIssue.ROOTED), check(FakeDeviceSignals(buildTags = "test-keys")))
        assertEquals(emptySet<IntegrityIssue>(), check(FakeDeviceSignals(buildTags = null)))
    }

    @Test
    fun knownRootManagerApp_meansRooted() {
        for (pkg in IntegrityChecker.ROOT_PACKAGES) {
            assertEquals(pkg, setOf(IntegrityIssue.ROOTED), check(FakeDeviceSignals(packages = setOf(pkg))))
        }
    }

    @Test
    fun manifestQueries_listEveryRootPackage() {
        // Without a <queries> entry, Android 11+ hides the package and the check silently
        // passes. Unit tests run in the app/ module folder, so the manifest is readable.
        val manifest = java.io.File("src/main/AndroidManifest.xml").readText()
        val declared = Regex("""<package android:name="([^"]+)"""").findAll(manifest).map { it.groupValues[1] }.toSet()
        assertEquals(IntegrityChecker.ROOT_PACKAGES.toSet(), declared)
    }

    @Test
    fun systemRemountedReadWrite_meansRooted() {
        val rwSystem = "/dev/block/dm-0 /system ext4 rw,seclabel,relatime 0 0\n"
        assertEquals(setOf(IntegrityIssue.ROOTED), check(FakeDeviceSignals(mountsText = rwSystem)))
        val rwRootPartition = "/dev/block/dm-0 / ext4 rw,seclabel 0 0\n"
        assertEquals(setOf(IntegrityIssue.ROOTED), check(FakeDeviceSignals(mountsText = rwRootPartition)))
    }

    @Test
    fun normalMounts_areNotRoot() {
        // /data is always rw; and on Android 8/9 "/" is a rootfs ramdisk that is always rw.
        val android8 = "rootfs / rootfs rw,seclabel 0 0\n" +
            "/dev/block/dm-0 /system ext4 ro,seclabel,relatime 0 0\n" +
            "/dev/block/dm-2 /data ext4 rw,seclabel,nosuid 0 0\n"
        assertFalse(IntegrityChecker.isSystemWritable(android8))
        // Option lists are matched by whole word: "rw" inside another option does not count.
        assertFalse(IntegrityChecker.isSystemWritable("/dev/block/dm-0 /system ext4 ro,errors=remount-rw 0 0"))
        // Unreadable /proc/mounts is "cannot tell", not root.
        assertEquals(emptySet<IntegrityIssue>(), check(FakeDeviceSignals(mountsText = null)))
    }

    // ---- Debugger -------------------------------------------------------------------------

    @Test
    fun attachedDebugger_isReportedInEveryBuild() {
        val signals = FakeDeviceSignals(isDebuggerConnected = true)
        assertEquals(setOf(IntegrityIssue.DEBUGGER), check(signals, release = true))
        assertEquals(setOf(IntegrityIssue.DEBUGGER), check(signals, release = false, expected = ""))
    }

    @Test
    fun debuggableFlag_isTamperingInRelease_butNormalInDebug() {
        val signals = FakeDeviceSignals(isAppDebuggable = true)
        assertEquals(setOf(IntegrityIssue.DEBUGGER), check(signals, release = true))
        assertEquals(emptySet<IntegrityIssue>(), check(signals, release = false, expected = ""))
    }

    // ---- Emulator ------------------------------------------------------------------------

    @Test
    fun androidStudioEmulator_isDetected() {
        assertEquals(setOf(IntegrityIssue.EMULATOR), check(FakeDeviceSignals(build = FakeDeviceSignals.STUDIO_EMULATOR)))
    }

    @Test
    fun otherEmulators_areDetected() {
        val oldEmulator = BuildProps(
            fingerprint = "generic/sdk/generic:8.0.0/OSR1/4:userdebug/test-keys",
            model = "Android SDK built for x86", brand = "generic", device = "generic", hardware = "goldfish",
        )
        val genymotion = BuildProps(fingerprint = "Genymotion/vbox86p", manufacturer = "Genymotion", hardware = "vbox86")
        assertTrue(IntegrityChecker.looksLikeEmulator(oldEmulator))
        assertTrue(IntegrityChecker.looksLikeEmulator(genymotion))
    }

    @Test
    fun realPhones_areNotEmulators() {
        val samsung = BuildProps(
            fingerprint = "samsung/dm3qxeea/dm3q:14/UP1A.231005.007/S918BXXU3BWK5:user/release-keys",
            model = "SM-S918B", manufacturer = "samsung", brand = "samsung",
            device = "dm3q", product = "dm3qxeea", hardware = "qcom",
        )
        assertFalse(IntegrityChecker.looksLikeEmulator(FakeDeviceSignals.PIXEL))
        assertFalse(IntegrityChecker.looksLikeEmulator(samsung))
    }

    // ---- Signature (release builds only) -------------------------------------------------

    @Test
    fun releaseSignedByAnotherKey_isAMismatch() {
        val repackaged = FakeDeviceSignals(certDigests = setOf(FakeDeviceSignals.ATTACKER_CERT))
        assertEquals(setOf(IntegrityIssue.SIGNATURE_MISMATCH), check(repackaged))
    }

    @Test
    fun releaseWithAnExtraSigner_isAMismatch() {
        val twoSigners = FakeDeviceSignals(certDigests = setOf(FakeDeviceSignals.RELEASE_CERT, FakeDeviceSignals.ATTACKER_CERT))
        assertEquals(setOf(IntegrityIssue.SIGNATURE_MISMATCH), check(twoSigners))
    }

    @Test
    fun unreadableSignature_inRelease_isAMismatch() {
        assertEquals(setOf(IntegrityIssue.SIGNATURE_MISMATCH), check(FakeDeviceSignals(certDigests = null)))
    }

    @Test
    fun keytoolStyleDigest_matchesApksignerStyle() {
        val keytoolStyle = FakeDeviceSignals.RELEASE_CERT.uppercase().chunked(2).joinToString(":")
        assertEquals(emptySet<IntegrityIssue>(), check(FakeDeviceSignals(), expected = keytoolStyle))
    }

    @Test
    fun debugBuild_neverChecksTheSignature() {
        val debugKey = FakeDeviceSignals(certDigests = setOf(FakeDeviceSignals.ATTACKER_CERT))
        assertEquals(emptySet<IntegrityIssue>(), check(debugKey, release = false))
    }

    @Test
    fun unsignedReleaseBuild_hasNothingToCompare_soSkipsTheCheck() {
        val anyKey = FakeDeviceSignals(certDigests = setOf(FakeDeviceSignals.ATTACKER_CERT))
        assertEquals(emptySet<IntegrityIssue>(), check(anyKey, expected = ""))
    }

    // ---- Decision ---------------------------------------------------------------------------

    @Test
    fun everythingWrongAtOnce_reportsEveryIssue_andOnlyWarns() {
        val worst = FakeDeviceSignals(
            files = setOf("/system/xbin/su"),
            isDebuggerConnected = true,
            build = FakeDeviceSignals.STUDIO_EMULATOR,
            certDigests = setOf(FakeDeviceSignals.ATTACKER_CERT),
        )
        val issues = check(worst)
        assertEquals(IntegrityIssue.entries.toSet(), issues)
        // Warn, not block: there is no blocking decision type at all (see IntegrityChecker.kt).
        assertEquals(IntegrityDecision.Warn(issues), IntegrityDecision.from(issues))
    }
}
