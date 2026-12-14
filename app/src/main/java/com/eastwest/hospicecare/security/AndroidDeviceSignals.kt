package com.eastwest.hospicecare.security

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import android.os.Debug
import java.io.File
import java.security.MessageDigest

/**
 * The real [DeviceSignals]: reads files, build properties and the package manager.
 * Kept as thin as possible, with no decisions, because it can only run on a device;
 * all the logic is in IntegrityChecker, which is unit-tested.
 *
 * Every read catches its own exceptions and returns the "nothing found" value, so a
 * check can never crash the app. Nothing is logged (SR-10).
 */
class AndroidDeviceSignals(context: Context) : DeviceSignals {

    private val appContext = context.applicationContext
    private val packageManager: PackageManager = appContext.packageManager

    override fun fileExists(path: String): Boolean =
        try {
            File(path).exists()
        } catch (e: SecurityException) {
            false
        }

    override val buildTags: String? get() = Build.TAGS

    override fun mounts(): String? =
        try {
            File("/proc/mounts").readText()
        } catch (e: Exception) { // IOException or SecurityException: treat as "cannot tell"
            null
        }

    override fun isPackageInstalled(packageName: String): Boolean =
        try {
            packageInfo(packageName, 0)
            true
        } catch (e: PackageManager.NameNotFoundException) {
            false
        }

    // waitingForDebugger: the app was started with "wait for debugger" and is paused for it.
    override val isDebuggerConnected: Boolean
        get() = Debug.isDebuggerConnected() || Debug.waitingForDebugger()

    override val isAppDebuggable: Boolean
        get() = (appContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    override val build = BuildProps(
        fingerprint = Build.FINGERPRINT.orEmpty(),
        model = Build.MODEL.orEmpty(),
        manufacturer = Build.MANUFACTURER.orEmpty(),
        brand = Build.BRAND.orEmpty(),
        device = Build.DEVICE.orEmpty(),
        product = Build.PRODUCT.orEmpty(),
        hardware = Build.HARDWARE.orEmpty(),
    )

    /**
     * Android 9+ (API 28): GET_SIGNING_CERTIFICATES, and apkContentsSigners = the
     * certificate(s) that signed this APK now (not older ones from key rotation).
     * Android 8.x (API 26-27, our minSdk): only the older GET_SIGNATURES exists.
     * Signature.toByteArray() is the DER-encoded certificate, so its SHA-256 equals
     * the digest that keytool, apksigner and Gradle print.
     */
    @SuppressLint("PackageManagerGetSignatures") // see below: only used on API 26-27
    override fun signingCertDigests(): Set<String>? =
        try {
            val signatures: Array<Signature>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                packageInfo(appContext.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                    .signingInfo?.apkContentsSigners
            } else {
                // Lint warns about GET_SIGNATURES because Android before 4.4 (API 19) did not
                // check every certificate ("Fake ID" bug). minSdk is 26, so that bug cannot apply.
                @Suppress("DEPRECATION")
                packageInfo(appContext.packageName, PackageManager.GET_SIGNATURES).signatures
            }
            signatures?.takeIf { it.isNotEmpty() }?.map { sha256Hex(it.toByteArray()) }?.toSet()
        } catch (e: Exception) {
            null // IntegrityChecker treats "cannot read" as a mismatch in release builds
        }

    /** Android 13 (API 33) replaced the int-flags overload with PackageInfoFlags. */
    private fun packageInfo(packageName: String, flags: Int) =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, flags)
        }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
