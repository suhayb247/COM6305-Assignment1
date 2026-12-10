package com.eastwest.hospicecare

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.eastwest.hospicecare.ui.navigation.AppNavHost
import com.eastwest.hospicecare.ui.theme.HospiceCareTheme

/** The only activity, and the only exported component (SR-13). Screens live in AppNavHost. */
class MainActivity : ComponentActivity() {

    private val sessionManager get() = (application as HospiceCareApp).container.sessionManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as HospiceCareApp).container
        setContent {
            HospiceCareTheme {
                AppNavHost(container)
            }
        }
    }

    /**
     * Android calls this for every touch-down and key press on this window, before
     * the screen handles it. Each one pushes the 5-minute deadline back (US-07).
     */
    override fun onUserInteraction() {
        super.onUserInteraction()
        sessionManager.onUserInteraction()
    }

    /**
     * Back in the foreground: end the session now if its 5 minutes ran out while
     * the app was in the background or the phone was asleep (the watcher's timer
     * does not run during deep sleep), before anyone can use the screen.
     */
    override fun onStart() {
        super.onStart()
        sessionManager.expireIfIdle()
    }

    /**
     * SR-04 "full logout on app close". isFinishing is true when the user leaves
     * with Back or the app is closed, and false for a rotation, which must not log
     * out. If Android kills the process instead, the in-memory session is gone anyway.
     */
    override fun onDestroy() {
        if (isFinishing) sessionManager.logout()
        super.onDestroy()
    }
}
