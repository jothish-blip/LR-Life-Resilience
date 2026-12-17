package com.example.core.firebase

import android.content.Context
import android.util.Log
import com.example.BuildConfig
import com.example.R
import com.google.android.gms.tasks.Task
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.MemoryCacheSettings
import com.google.firebase.firestore.firestoreSettings
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.storage.FirebaseStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val TAG = "LrFirebaseProvider"

enum class OperationType {
    READ,
    WRITE,
    DELETE,
    LIST
}

object FirebaseProvider {

    @Volatile
    private var configuredDatabaseId: String? = null

    @Volatile
    private var firestoreInstance: FirebaseFirestore? = null

    fun ensureInitialized(context: Context) {
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }
    }

    /**
     * Returns the single named Cloud Firestore instance configured with strict MEMORY-ONLY caching.
     * Persistent disk caching (`PersistentCacheSettings`) is explicitly disabled so authenticated
     * user data never lingers in SQLite caches on the device after sign-out or account deletion.
     */
    @Synchronized
    fun firestore(context: Context): FirebaseFirestore {
        ensureInitialized(context)
        val dbId = context.getString(R.string.firestore_database_id).trim()
        require(dbId.isNotBlank()) { "firestore_database_id string resource must be non-empty." }

        val existing = firestoreInstance
        if (existing != null && configuredDatabaseId == dbId) {
            return existing
        }

        val instance = FirebaseFirestore.getInstance(dbId)
        try {
            instance.firestoreSettings = firestoreSettings {
                setLocalCacheSettings(MemoryCacheSettings.newBuilder().build())
            }
        } catch (e: IllegalStateException) {
            // Settings already applied prior to this accessor on the same process lifecycle.
            Log.w(TAG, "Firestore settings already locked (${e.javaClass.simpleName}).")
        }
        configuredDatabaseId = dbId
        firestoreInstance = instance
        return instance
    }

    fun auth(context: Context): FirebaseAuth {
        ensureInitialized(context)
        return FirebaseAuth.getInstance()
    }

    fun storage(context: Context): FirebaseStorage {
        ensureInitialized(context)
        return FirebaseStorage.getInstance()
    }

    fun functions(context: Context): FirebaseFunctions {
        ensureInitialized(context)
        return FirebaseFunctions.getInstance()
    }

    fun clearFirestoreMemoryCache(context: Context) {
        runCatching {
            val db = firestore(context)
            db.clearPersistence()
        }
    }

    /**
     * Strictly restricts Firebase Emulator connections to explicit debug/test setups.
     * Release builds can never redirect Firestore or Auth traffic to a local emulator host.
     */
    fun isEmulatorAllowedInCurrentBuild(): Boolean = BuildConfig.DEBUG

    @Synchronized
    fun configureEmulatorForDebugOnly(
        context: Context,
        host: String = "10.0.2.2",
        firestorePort: Int = 8085,
        authPort: Int? = null
    ): Boolean {
        if (!BuildConfig.DEBUG) {
            Log.e(TAG, "Blocked attempt to bind Firebase Emulator in a non-debug build.")
            return false
        }
        val cleanHost = host.trim()
        require(cleanHost == "127.0.0.1" || cleanHost == "localhost" || cleanHost == "10.0.2.2") {
            "Debug emulator host must remain loopback/emulator-local."
        }
        firestore(context).useEmulator(cleanHost, firestorePort)
        if (authPort != null) {
            auth(context).useEmulator(cleanHost, authPort)
        }
        Log.i(TAG, "Debug-only Firebase emulator binding enabled ($cleanHost:$firestorePort).")
        return true
    }

    fun handleFirestoreError(error: Throwable, operation: OperationType, path: String) {
        if (error is CancellationException) throw error
        val uidState = runCatching { FirebaseAuth.getInstance().currentUser?.uid != null }.getOrDefault(false)
        val code = when (error) {
            is FirebaseFirestoreException -> error.code.name
            is FirebaseNetworkException -> "NETWORK_UNAVAILABLE"
            else -> error.javaClass.simpleName
        }
        Log.w(TAG, "Firestore $operation on $path failed (code=$code, signedIn=$uidState)")
    }

    fun toUserSafeErrorMessage(error: Throwable, fallback: String): String {
        val firestoreEx = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreEx != null) {
            return when (firestoreEx.code) {
                FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                    "Access denied. Please verify your signed-in account session."
                FirebaseFirestoreException.Code.UNAVAILABLE,
                FirebaseFirestoreException.Code.DEADLINE_EXCEEDED ->
                    "Cloud service is temporarily unreachable. Please check your internet connection and retry."
                FirebaseFirestoreException.Code.UNAUTHENTICATED ->
                    "Your session has expired. Please sign in again."
                FirebaseFirestoreException.Code.NOT_FOUND ->
                    "Requested cloud record was not found."
                else -> fallback
            }
        }
        val authEx = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseAuthException>()
            .firstOrNull()
        if (authEx != null) {
            return classifyAuthException(authEx)
        }
        if (error is FirebaseNetworkException || error.cause is FirebaseNetworkException) {
            return "Network unavailable. Connect to the internet to complete this cloud action."
        }
        return fallback
    }

    fun classifyRawAuthFailure(errorCode: String?, rawMessage: String?): Pair<String, Boolean> {
        val code = errorCode.orEmpty()
        val msg = rawMessage.orEmpty()
        return when {
            code == "ERROR_OPERATION_NOT_ALLOWED" || msg.contains("17006") ->
                "This sign-in provider is not yet enabled in Firebase Console (Authentication > Sign-in method). Sign in with Google now, or enable this provider in Firebase Console." to true
            code == "ERROR_BILLING_NOT_ENABLED" ->
                "Phone SMS verification requires SMS/Blaze billing or test phone numbers configured in Firebase Console. Sign in with Google or configure billing in Console." to true
            code == "ERROR_CAPTCHA_CHECK_FAILED" ||
                code == "ERROR_MISSING_CLIENT_IDENTIFIER" ||
                code == "ERROR_INVALID_APP_CREDENTIAL" ||
                code == "ERROR_APP_NOT_AUTHORIZED" ||
                msg.contains("17028") ||
                msg.contains("17093") ||
                msg.contains("17499") ||
                msg.contains("recaptcha", ignoreCase = true) ->
                "App verification (reCAPTCHA / SMS verification) is not configured for this provider in Firebase Console. Sign in with Google, or enable the provider and reCAPTCHA in Firebase Console." to true
            else ->
                (rawMessage?.takeIf { it.isNotBlank() } ?: "Authentication request failed ($code).") to false
        }
    }

    fun classifyAuthException(e: FirebaseAuthException): String {
        return when (e.errorCode) {
            "ERROR_OPERATION_NOT_ALLOWED",
            "ERROR_BILLING_NOT_ENABLED",
            "ERROR_CAPTCHA_CHECK_FAILED",
            "ERROR_MISSING_CLIENT_IDENTIFIER",
            "ERROR_INVALID_APP_CREDENTIAL",
            "ERROR_APP_NOT_AUTHORIZED" -> classifyRawAuthFailure(e.errorCode, e.localizedMessage).first
            "ERROR_INVALID_EMAIL" -> "Please enter a valid email address."
            "ERROR_WRONG_PASSWORD", "ERROR_INVALID_CREDENTIAL" ->
                "Incorrect credentials. Please verify and try again."
            "ERROR_USER_NOT_FOUND" -> "No account matches these credentials."
            "ERROR_EMAIL_ALREADY_IN_USE" ->
                "An account with this email already exists. Sign in with your existing method or link it from Profile > Security."
            "ERROR_CREDENTIAL_ALREADY_IN_USE" ->
                "This credential is already linked to another LR account."
            "ERROR_WEAK_PASSWORD" ->
                "Password does not meet security requirements (minimum 8 characters with letters and numbers)."
            "ERROR_REQUIRES_RECENT_LOGIN" ->
                "For your security, please reauthenticate before completing this sensitive change."
            "ERROR_TOO_MANY_REQUESTS", "ERROR_QUOTA_EXCEEDED" ->
                "Too many verification attempts right now. Please wait before trying again."
            "ERROR_INVALID_VERIFICATION_CODE" ->
                "The verification code entered is invalid. Please double-check the SMS code."
            "ERROR_SESSION_EXPIRED" ->
                "The SMS verification session expired. Request a new code."
            else -> classifyRawAuthFailure(e.errorCode, e.localizedMessage).first
        }
    }
}

suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { result ->
        if (cont.isActive) cont.resume(result)
    }
    addOnFailureListener { exc ->
        if (cont.isActive) cont.resumeWithException(exc)
    }
    addOnCanceledListener {
        if (cont.isActive) cont.cancel(CancellationException("Firebase task was cancelled."))
    }
}
