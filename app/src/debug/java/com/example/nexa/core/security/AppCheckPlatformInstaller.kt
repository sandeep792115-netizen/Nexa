package com.example.nexa.core.security

import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory

private const val DEBUG_TAG = "AppCheckInit"
private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"

internal object AppCheckPlatformInstaller {
    fun installDebugIfSupported(context: Context, app: FirebaseApp, intent: Intent?): Boolean {
        val debugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)
        if (!debugToken.isNullOrEmpty() && debugToken.length <= 256) {
            val prefs = context.getSharedPreferences(
                "$DEBUG_STORE_PREFIX${app.persistenceKey}",
                Context.MODE_PRIVATE
            )
            @Suppress("ApplySharedPref")
            prefs.edit().putString(DEBUG_SECRET_KEY, debugToken).commit()
            Log.d(DEBUG_TAG, "App Check debug secret configured.")
        }
        FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
            DebugAppCheckProviderFactory.getInstance()
        )
        Log.d(DEBUG_TAG, "DebugAppCheckProviderFactory installed.")
        return true
    }
}
