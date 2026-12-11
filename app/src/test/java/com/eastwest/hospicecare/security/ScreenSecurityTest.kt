package com.eastwest.hospicecare.security

import com.eastwest.hospicecare.BuildConfig
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** SR-12: when FLAG_SECURE is set. */
class ScreenSecurityTest {

    @Test
    fun release_alwaysBlocksCapture_evenIfOverrideWereSet() {
        assertTrue(ScreenSecurity.shouldBlockCapture(isDebugBuild = false, allowCaptureOverride = false))
        assertTrue(ScreenSecurity.shouldBlockCapture(isDebugBuild = false, allowCaptureOverride = true))
    }

    @Test
    fun debug_blocksCaptureByDefault() {
        assertTrue(ScreenSecurity.shouldBlockCapture(isDebugBuild = true, allowCaptureOverride = false))
    }

    @Test
    fun debug_withEvidenceOverride_allowsCapture() {
        assertFalse(ScreenSecurity.shouldBlockCapture(isDebugBuild = true, allowCaptureOverride = true))
    }

    /**
     * Guards the default: fails if the override is ever switched on in a committed
     * file (e.g. gradle.properties). Expected to fail if you run the unit tests with
     * -Phospicecare.allowScreenCapture=true; run them without it.
     */
    @Test
    fun builtConfig_overrideIsOffByDefault() {
        assertFalse(BuildConfig.ALLOW_SCREEN_CAPTURE)
    }
}
