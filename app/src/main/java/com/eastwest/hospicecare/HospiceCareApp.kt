package com.eastwest.hospicecare

import android.app.Application

/**
 * Custom Application class, registered in AndroidManifest.xml (android:name).
 * Android creates exactly one per app process, before any screen, which makes it
 * the right owner for the single AppContainer.
 */
class HospiceCareApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
