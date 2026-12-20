package com.example.nexa.core.security

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.example.R
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory

private const val TAG = "AppCheckInit"

enum class AppCheckStatus {
    UNINITIALIZED,
    DEBUG_ACTIVE,
    RECAPTCHA_ACTIVE,
    NOT_CONFIGURED,
    FAILED
}

object AppCheckState {
    @Volatile
    var status: AppCheckStatus = AppCheckStatus.UNINITIALIZED
        internal set

    fun statusLabel(): String = when (status) {
        AppCheckStatus.DEBUG_ACTIVE -> "Debug provider active (debug build only — excluded from release APKs)"
        AppCheckStatus.RECAPTCHA_ACTIVE -> "reCAPTCHA Enterprise provider active"
        AppCheckStatus.NOT_CONFIGURED -> "Not configured (missing recaptcha_site_key)"
        AppCheckStatus.FAILED -> "Initialization failed — requests may be rejected if App Check is enforced"
        AppCheckStatus.UNINITIALIZED -> "Not yet initialized"
    }
}

fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }
        val app = FirebaseApp.getInstance()
        if (BuildConfig.DEBUG && AppCheckPlatformInstaller.installDebugIfSupported(context, app, intent)) {
            AppCheckState.status = AppCheckStatus.DEBUG_ACTIVE
            return
        }
        val siteKey = context.getString(R.string.recaptcha_site_key).trim()
        if (siteKey.isNotBlank()) {
            FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                RecaptchaAppCheckProviderFactory.getInstance(siteKey)
            )
            AppCheckState.status = AppCheckStatus.RECAPTCHA_ACTIVE
            if (BuildConfig.DEBUG) Log.d(TAG, "RecaptchaAppCheckProviderFactory installed.")
        } else {
            AppCheckState.status = AppCheckStatus.NOT_CONFIGURED
            Log.e(TAG, "recaptcha_site_key resource is blank.")
        }
    } catch (e: Exception) {
        AppCheckState.status = AppCheckStatus.FAILED
        Log.e(TAG, "Failed to initialize Firebase App Check (${e.javaClass.simpleName})")
    }
}
