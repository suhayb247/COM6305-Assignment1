package com.eastwest.hospicecare.security

import android.view.Window
import android.view.WindowManager
import com.eastwest.hospicecare.BuildConfig

/**
 * SR-12: FLAG_SECURE on the app's window. Android then refuses screenshots and
 * screen recording, shows a blank thumbnail in the recent-apps screen, and blanks
 * the window on non-secure external displays and casting.
 *
 * The app has one activity and every screen (patients, care records, appointments,
 * staff, audit trail, and login) is drawn in its window, so one flag covers them all.
 */
object ScreenSecurity {

    /**
     * Whether to block capture. Release builds: always. Debug builds: also, unless
     * built with -Phospicecare.allowScreenCapture=true for evidence screenshots.
     * Both conditions are checked, so even a misconfigured release build with the
     * override set to true still blocks capture.
     */
    fun shouldBlockCapture(isDebugBuild: Boolean, allowCaptureOverride: Boolean): Boolean =
        !(isDebugBuild && allowCaptureOverride)

    /** Call in onCreate, before setContent, so not even the first frame can be captured. */
    fun apply(window: Window) {
        if (shouldBlockCapture(BuildConfig.DEBUG, BuildConfig.ALLOW_SCREEN_CAPTURE)) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
}
