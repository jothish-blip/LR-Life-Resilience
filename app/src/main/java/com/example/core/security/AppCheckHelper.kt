package com.example.core.security

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.edit
import com.example.BuildConfig
import com.example.R
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory

private const val TAG = "AppCheckInit"

private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"

enum class AppCheckProviderKind {
    NONE,
    DEBUG,
    RECAPTCHA_ENTERPRISE
}

data class AppCheckStatus(
    val isInitialized: Boolean = false,
    val providerKind: AppCheckProviderKind = AppCheckProviderKind.NONE,
    val releaseAttestationReady: Boolean = false,
    val statusMessage: String = "App Check has not been initialized."
)

object AppCheckHelper {

    @Volatile
    private var currentStatus: AppCheckStatus = AppCheckStatus()

    fun getStatus(): AppCheckStatus = currentStatus

    fun isExternalAiPermitted(): Boolean {
        val status = currentStatus
        return if (BuildConfig.DEBUG) {
            status.isInitialized
        } else {
            status.isInitialized &&
                status.providerKind == AppCheckProviderKind.RECAPTCHA_ENTERPRISE &&
                status.releaseAttestationReady
        }
    }

    @SuppressLint("ApplySharedPref")
    fun configure(context: Context, intent: Intent?) {
        try {
            if (FirebaseApp.getApps(context).isEmpty()) {
                FirebaseApp.initializeApp(context)
            }

            if (BuildConfig.DEBUG) {
                // Only debug builds may accept a debug App Check token extra; never log its value.
                val debugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)
                if (!debugToken.isNullOrBlank()) {
                    val persistenceKey = FirebaseApp.getInstance().persistenceKey
                    val prefs = context.getSharedPreferences(
                        "$DEBUG_STORE_PREFIX$persistenceKey",
                        Context.MODE_PRIVATE
                    )
                    // Synchronous commit() is required before installing DebugAppCheckProviderFactory.
                    prefs.edit(commit = true) {
                        putString(DEBUG_SECRET_KEY, debugToken.trim())
                    }
                    Log.d(TAG, "Debug App Check provider configuration updated.")
                }

                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    DebugAppCheckProviderFactory.getInstance()
                )
                currentStatus = AppCheckStatus(
                    isInitialized = true,
                    providerKind = AppCheckProviderKind.DEBUG,
                    releaseAttestationReady = false,
                    statusMessage = "Debug App Check provider active (debug build only)."
                )
            } else {
                val siteKey = runCatching { context.getString(R.string.recaptcha_site_key) }
                    .getOrNull()
                    ?.trim()
                    .orEmpty()

                if (siteKey.isBlank()) {
                    currentStatus = AppCheckStatus(
                        isInitialized = false,
                        providerKind = AppCheckProviderKind.NONE,
                        releaseAttestationReady = false,
                        statusMessage = "Release App Check unavailable: recaptcha_site_key is missing."
                    )
                    Log.e(TAG, "Release App Check blocked: recaptcha_site_key is missing.")
                    return
                }

                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    RecaptchaAppCheckProviderFactory.getInstance(siteKey)
                )
                currentStatus = AppCheckStatus(
                    isInitialized = true,
                    providerKind = AppCheckProviderKind.RECAPTCHA_ENTERPRISE,
                    releaseAttestationReady = true,
                    statusMessage = "Release App Check active (reCAPTCHA Enterprise)."
                )
            }
        } catch (e: Exception) {
            currentStatus = AppCheckStatus(
                isInitialized = false,
                providerKind = AppCheckProviderKind.NONE,
                releaseAttestationReady = false,
                statusMessage = "App Check initialization failed; external AI requests blocked."
            )
            Log.e(TAG, "Failed to initialize Firebase App Check (${e.javaClass.simpleName}).")
        }
    }
}

fun configureAppCheck(context: Context, intent: Intent?) {
    AppCheckHelper.configure(context, intent)
}
