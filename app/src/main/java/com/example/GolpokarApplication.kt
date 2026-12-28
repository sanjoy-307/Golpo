package com.example

import android.app.Application
import android.util.Log

/**
 * Ensures the default FirebaseApp is initialized before any Activity, ViewModel,
 * or background component executes. App Check provider registration with launch
 * Intent extras remains in MainActivity.onCreate() as required by Firebase AI Logic.
 */
class GolpokarApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val status = FirebaseBootstrap.ensureFirebaseApp(this)
        if (!status.isInitialized) {
            Log.e(
                "GolpokarApp",
                "FirebaseApp bootstrap failed in Application.onCreate(): ${status.reason}"
            )
        }
    }
}
