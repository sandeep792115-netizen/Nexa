package com.example.nexa.core.security

import android.content.Context
import android.content.Intent
import com.google.firebase.FirebaseApp

internal object AppCheckPlatformInstaller {
    fun installDebugIfSupported(context: Context, app: FirebaseApp, intent: Intent?): Boolean = false
}
