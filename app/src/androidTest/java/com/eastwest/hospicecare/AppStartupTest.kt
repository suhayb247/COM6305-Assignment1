package com.eastwest.hospicecare

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Regression test (US-17): the app must start before the encrypted database is open.
 *
 * HospiceCareApp.onCreate builds AppContainer, and MainActivity opens the database
 * later, off the main thread. A bug made the container read the database while it
 * was being built, so every start crashed with "Database not open", including the
 * instrumentation process, and no instrumented test ran at all.
 *
 * This test never calls openDatabase(), so it creates no real database or key.
 */
@RunWith(AndroidJUnit4::class)
class AppStartupTest {

    // The Application the test runner already created, exactly as at a normal app start.
    private val app = InstrumentationRegistry.getInstrumentation()
        .targetContext.applicationContext as HospiceCareApp

    @Test
    fun containerIsBuiltWithoutOpeningTheDatabase() {
        // Reaching this line at all means onCreate did not crash.
        assertNull("database must not be opened at start-up", app.container.databaseStateNow())
    }

    @Test
    fun sessionCallsBeforeDatabaseOpenDoNotCrash() {
        // MainActivity calls these from onStart / onUserInteraction / onDestroy, which can
        // run before the database is open. With nobody logged in they write no audit row.
        val sessions = app.container.sessionManager
        assertFalse(sessions.expireIfIdle())
        sessions.onUserInteraction()
        sessions.logout()
        assertNull(sessions.current.value)
    }
}
