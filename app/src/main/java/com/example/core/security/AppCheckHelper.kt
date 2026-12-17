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
    val isProviderInstalled: Boolean = false,
    val providerKind: AppCheckProviderKind = AppCheckProviderKind.NONE,
    val tokenAttestationVerified: Boolean = false,
    val statusMessage: String = "App Check has not been initialized."
)

object AppCheckHelper {

    @Volatile
    private var currentStatus: AppCheckStatus = AppCheckStatus()

    fun getStatus(): AppCheckStatus = currentStatus

    fun resetForTest() {
        currentStatus = AppCheckStatus()
    }

    fun isExternalAiPermitted(): Boolean {
        val status = currentStatus
        return if (BuildConfig.DEBUG) {
            status.isProviderInstalled && status.providerKind == AppCheckProviderKind.DEBUG
        } else {
            status.isProviderInstalled &&
                status.providerKind == AppCheckProviderKind.RECAPTCHA_ENTERPRISE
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
                    isProviderInstalled = true,
                    providerKind = AppCheckProviderKind.DEBUG,
                    tokenAttestationVerified = false,
                    statusMessage = "Debug App Check provider installed (debug build only; token attestation not yet verified)."
                )
            } else {
                val siteKey = runCatching { context.getString(R.string.recaptcha_site_key) }
                    .getOrNull()
                    ?.trim()
                    .orEmpty()

                if (siteKey.isBlank()) {
                    currentStatus = AppCheckStatus(
                        isProviderInstalled = false,
                        providerKind = AppCheckProviderKind.NONE,
                        tokenAttestationVerified = false,
                        statusMessage = "Release App Check unavailable: recaptcha_site_key is missing."
                    )
                    Log.e(TAG, "Release App Check blocked: recaptcha_site_key is missing.")
                    return
                }

                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    RecaptchaAppCheckProviderFactory.getInstance(siteKey)
                )
                currentStatus = AppCheckStatus(
                    isProviderInstalled = true,
                    providerKind = AppCheckProviderKind.RECAPTCHA_ENTERPRISE,
                    tokenAttestationVerified = false,
                    statusMessage = "Release App Check provider installed (reCAPTCHA Enterprise); token attestation pending."
                )
            }
        } catch (e: Exception) {
            currentStatus = AppCheckStatus(
                isProviderInstalled = false,
                providerKind = AppCheckProviderKind.NONE,
                tokenAttestationVerified = false,
                statusMessage = "App Check initialization failed; external AI requests blocked."
            )
            Log.e(TAG, "Failed to initialize Firebase App Check (${e.javaClass.simpleName}).")
        }
    }

    fun probeTokenAttestation(forceRefresh: Boolean = false, onComplete: (AppCheckStatus) -> Unit = {}) {
        val status = currentStatus
        if (!status.isProviderInstalled) {
            onComplete(status)
            return
        }
        try {
            FirebaseAppCheck.getInstance()
                .getAppCheckToken(forceRefresh)
                .addOnCompleteListener { task ->
                    val updated = if (task.isSuccessful && !task.result?.token.isNullOrBlank()) {
                        status.copy(
                            tokenAttestationVerified = true,
                            statusMessage = if (status.providerKind == AppCheckProviderKind.DEBUG) {
                                "Debug App Check token verified."
                            } else {
                                "Release App Check token verified."
                            }
                        )
                    } else {
                        status.copy(
                            tokenAttestationVerified = false,
                            statusMessage = "App Check token attestation failed (${task.exception?.javaClass?.simpleName ?: "Unknown"})."
                        )
                    }
                    currentStatus = updated
                    onComplete(updated)
                }
        } catch (e: Exception) {
            val updated = status.copy(
                tokenAttestationVerified = false,
                statusMessage = "App Check token probe unavailable (${e.javaClass.simpleName})."
            )
            currentStatus = updated
            onComplete(updated)
        }
    }
}

fun configureAppCheck(context: Context, intent: Intent?) {
    AppCheckHelper.configure(context, intent)
}
