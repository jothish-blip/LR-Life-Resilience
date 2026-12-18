package com.example.core.authentication

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.example.BuildConfig
import com.example.R
import com.example.core.firebase.FirebaseProvider
import com.example.core.firebase.awaitResult
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseException
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.AuthCredential
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

private const val TAG = "LrAuthRepo"

sealed interface PhoneCodeStartResult {
    data class CodeSent(
        val verificationId: String,
        val resendToken: PhoneAuthProvider.ForceResendingToken
    ) : PhoneCodeStartResult
    data class AutoVerified(val credential: PhoneAuthCredential) : PhoneCodeStartResult
    data class Failed(
        val message: String,
        val requiresConsoleActivation: Boolean = false
    ) : PhoneCodeStartResult
}

enum class AuthProviderActivationState {
    ACTIVE_PROVISIONED,
    PREPARED_REQUIRES_CONSOLE_SETUP,
    DEFERRED_BILLING_REQUIRED
}

data class AuthProviderReadiness(
    val providerId: String,
    val displayName: String,
    val state: AuthProviderActivationState,
    val freeTierCompatible: Boolean,
    val statusDetail: String
)

class AuthRepository(private val appContext: Context) {

    private val auth: FirebaseAuth
        get() = FirebaseProvider.auth(appContext)

    fun currentUser(): FirebaseUser? = auth.currentUser

    fun currentUserSummary(): AuthUserSummary? = auth.currentUser?.toAuthSummary()

    fun observeAuthUser(): Flow<AuthUserSummary?> = callbackFlow {
        val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            trySend(firebaseAuth.currentUser?.toAuthSummary())
        }
        auth.addAuthStateListener(listener)
        trySend(auth.currentUser?.toAuthSummary())
        awaitClose { auth.removeAuthStateListener(listener) }
    }

    /**
     * Checks whether an interactive Google Sign-In web client ID was provisioned in resources.
     */
    private fun getWebClientId(): String? = runCatching {
        appContext.getString(R.string.default_web_client_id).trim().takeIf { it.isNotBlank() }
    }.getOrNull()

    /**
     * Silent auto-sign-in attempt using GetGoogleIdOption (strictly one option per request).
     */
    suspend fun trySilentGoogleSignIn(activityContext: Context): AuthOperationOutcome {
        val activity = activityContext.findActivity() ?: return AuthOperationOutcome.Cancelled
        val webClientId = getWebClientId() ?: return AuthOperationOutcome.Failure(
            "Google Sign-In configuration missing."
        )
        return try {
            val googleIdOption = GetGoogleIdOption.Builder()
                .setFilterByAuthorizedAccounts(true)
                .setServerClientId(webClientId)
                .setAutoSelectEnabled(true)
                .build()
            val request = GetCredentialRequest.Builder()
                .addCredentialOption(googleIdOption)
                .build()
            val response = CredentialManager.create(activity).getCredential(activity, request)
            val custom = response.credential as? CustomCredential
            if (custom?.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val idToken = GoogleIdTokenCredential.createFrom(custom.data).idToken
                val result = auth.signInWithCredential(GoogleAuthProvider.getCredential(idToken, null)).awaitResult()
                val user = result.user?.toAuthSummary()
                    ?: return AuthOperationOutcome.Failure("Google sign-in completed without user session.")
                AuthOperationOutcome.Success(user)
            } else {
                AuthOperationOutcome.Cancelled
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: NoCredentialException) {
            AuthOperationOutcome.Cancelled
        } catch (_: GetCredentialCancellationException) {
            AuthOperationOutcome.Cancelled
        } catch (e: Exception) {
            Log.d(TAG, "Silent Google sign-in skipped (${e.javaClass.simpleName}).")
            AuthOperationOutcome.Cancelled
        }
    }

    /**
     * Interactive Google Sign-In using GetSignInWithGoogleOption (strictly one option per request).
     */
    suspend fun signInWithGoogleInteractive(activityContext: Context): AuthOperationOutcome {
        val activity = activityContext.findActivity()
            ?: return AuthOperationOutcome.Failure("Unable to locate foreground screen for sign-in.")
        val credentialResult = requestGoogleIdTokenCredential(activity)
        return credentialResult.fold(
            onSuccess = { googleCred ->
                signInWithFirebaseCredential(googleCred)
            },
            onFailure = { err ->
                when (err) {
                    is GetCredentialCancellationException -> {
                        Log.w(TAG, "Google Credential Manager flow cancelled by user or config mismatch.")
                        AuthOperationOutcome.Cancelled
                    }
                    is NoCredentialException -> {
                        AuthOperationOutcome.Failure(
                            "No Google account is configured on this device. Add a Google account or choose Mobile OTP / Email."
                        )
                    }
                    else -> AuthOperationOutcome.Failure(
                        err.localizedMessage ?: "Google Sign-In failed. Please verify connectivity and retry."
                    )
                }
            }
        )
    }

    suspend fun linkGoogleAccount(activityContext: Context): AuthOperationOutcome {
        val activity = activityContext.findActivity()
            ?: return AuthOperationOutcome.Failure("Unable to locate foreground screen.")
        val user = auth.currentUser ?: return AuthOperationOutcome.RequiresRecentLogin("Sign in required.")
        return requestGoogleIdTokenCredential(activity).fold(
            onSuccess = { cred ->
                try {
                    val linked = user.linkWithCredential(cred).awaitResult()
                    val summary = linked.user?.toAuthSummary()
                        ?: return AuthOperationOutcome.Failure("Account linking incomplete.")
                    AuthOperationOutcome.Success(summary)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    mapException(e)
                }
            },
            onFailure = { err ->
                if (err is GetCredentialCancellationException) AuthOperationOutcome.Cancelled
                else AuthOperationOutcome.Failure(err.localizedMessage ?: "Google credential unavailable.")
            }
        )
    }

    suspend fun reauthenticateWithGoogle(activityContext: Context): AuthOperationOutcome {
        val activity = activityContext.findActivity()
            ?: return AuthOperationOutcome.Failure("Unable to locate foreground screen.")
        val user = auth.currentUser ?: return AuthOperationOutcome.RequiresRecentLogin("Sign in required.")
        return requestGoogleIdTokenCredential(activity).fold(
            onSuccess = { cred ->
                try {
                    user.reauthenticate(cred).awaitResult()
                    AuthOperationOutcome.Success(user.toAuthSummary())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    mapException(e)
                }
            },
            onFailure = { err ->
                if (err is GetCredentialCancellationException) AuthOperationOutcome.Cancelled
                else AuthOperationOutcome.Failure(err.localizedMessage ?: "Google reauthentication failed.")
            }
        )
    }

    private suspend fun requestGoogleIdTokenCredential(activity: Activity): Result<AuthCredential> {
        val webClientId = getWebClientId()
            ?: return Result.failure(IllegalStateException("default_web_client_id is not configured."))
        return try {
            val signInOption = GetSignInWithGoogleOption.Builder(webClientId).build()
            val request = GetCredentialRequest.Builder()
                .addCredentialOption(signInOption)
                .build()
            val response = CredentialManager.create(activity).getCredential(activity, request)
            val custom = response.credential as? CustomCredential
            if (custom?.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val idToken = GoogleIdTokenCredential.createFrom(custom.data).idToken
                Result.success(GoogleAuthProvider.getCredential(idToken, null))
            } else {
                Result.failure(IllegalStateException("Unexpected credential type returned."))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: GetCredentialException) {
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // ---- Phone Number SMS OTP Authentication (Deferred on Production Spark Tier; Debug Emulator Only) ----

    suspend fun startPhoneNumberVerification(
        activityContext: Context,
        phoneE164: String,
        forceResendingToken: PhoneAuthProvider.ForceResendingToken? = null
    ): PhoneCodeStartResult {
        if (!BuildConfig.DEBUG || !FirebaseProvider.isAuthEmulatorConfigured()) {
            return PhoneCodeStartResult.Failed(
                message = "Mobile Number SMS OTP is deferred under LR's zero-cost Spark policy because live SMS delivery requires Firebase Blaze billing. Sign in with Google or Email & Password (dev testing is supported via Firebase Auth Emulator in debug builds).",
                requiresConsoleActivation = false
            )
        }
        val activity = activityContext.findActivity()
            ?: return PhoneCodeStartResult.Failed("Foreground screen required for debug SMS verification.")
        return suspendCancellableCoroutine { cont ->
            val callbacks = object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
                override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                    if (cont.isActive) cont.resume(PhoneCodeStartResult.AutoVerified(credential))
                }

                override fun onVerificationFailed(e: FirebaseException) {
                    val (classifiedMsg, consoleFromRaw) = when (e) {
                        is FirebaseAuthException -> {
                            val (_, rawConsole) = FirebaseProvider.classifyRawAuthFailure(e.errorCode, e.localizedMessage)
                            FirebaseProvider.classifyAuthException(e) to rawConsole
                        }
                        is FirebaseTooManyRequestsException ->
                            "SMS verification quota reached or rate-limited. Try again later or sign in with Google." to false
                        is FirebaseNetworkException ->
                            "Network error while sending SMS verification code." to false
                        else -> FirebaseProvider.classifyRawAuthFailure(null, e.localizedMessage)
                    }
                    if (cont.isActive) {
                        cont.resume(PhoneCodeStartResult.Failed(classifiedMsg, requiresConsoleActivation = consoleFromRaw))
                    }
                }

                override fun onCodeSent(
                    verificationId: String,
                    token: PhoneAuthProvider.ForceResendingToken
                ) {
                    if (cont.isActive) {
                        cont.resume(PhoneCodeStartResult.CodeSent(verificationId, token))
                    }
                }
            }

            try {
                val builder = PhoneAuthOptions.newBuilder(auth)
                    .setPhoneNumber(phoneE164)
                    .setTimeout(60L, TimeUnit.SECONDS)
                    .setActivity(activity)
                    .setCallbacks(callbacks)
                if (forceResendingToken != null) {
                    builder.setForceResendingToken(forceResendingToken)
                }
                PhoneAuthProvider.verifyPhoneNumber(builder.build())
            } catch (e: Exception) {
                if (cont.isActive) {
                    val (msg, needsConsole) = FirebaseProvider.classifyRawAuthFailure(null, e.localizedMessage)
                    cont.resume(PhoneCodeStartResult.Failed(msg, requiresConsoleActivation = needsConsole))
                }
            }
        }
    }

    suspend fun verifyPhoneOtpAndSignIn(verificationId: String, code: String): AuthOperationOutcome {
        return try {
            val credential = PhoneAuthProvider.getCredential(verificationId, code.trim())
            signInWithFirebaseCredential(credential)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException(e)
        }
    }

    suspend fun signInWithPhoneCredential(credential: PhoneAuthCredential): AuthOperationOutcome =
        signInWithFirebaseCredential(credential)

    suspend fun linkPhoneOtp(verificationId: String, code: String): AuthOperationOutcome {
        val user = auth.currentUser ?: return AuthOperationOutcome.RequiresRecentLogin("Sign in required.")
        return try {
            val cred = PhoneAuthProvider.getCredential(verificationId, code.trim())
            val res = user.linkWithCredential(cred).awaitResult()
            val summary = res.user?.toAuthSummary()
                ?: return AuthOperationOutcome.Failure("Phone linking incomplete.")
            AuthOperationOutcome.Success(summary)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException(e)
        }
    }

    suspend fun reauthenticateWithPhoneOtp(verificationId: String, code: String): AuthOperationOutcome {
        val user = auth.currentUser ?: return AuthOperationOutcome.RequiresRecentLogin("Sign in required.")
        return try {
            val cred = PhoneAuthProvider.getCredential(verificationId, code.trim())
            user.reauthenticate(cred).awaitResult()
            AuthOperationOutcome.Success(user.toAuthSummary())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException(e)
        }
    }

    suspend fun updatePhoneWithOtp(verificationId: String, code: String): AuthOperationOutcome {
        val user = auth.currentUser ?: return AuthOperationOutcome.RequiresRecentLogin("Sign in required.")
        return try {
            val cred = PhoneAuthProvider.getCredential(verificationId, code.trim())
            user.updatePhoneNumber(cred).awaitResult()
            AuthOperationOutcome.Success(user.toAuthSummary())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException(e)
        }
    }

    // ---- Email & Password Authentication ----

    suspend fun signInWithEmail(email: String, password: String): AuthOperationOutcome {
        if (!AuthValidators.isValidEmail(email)) {
            return AuthOperationOutcome.Failure("Please enter a valid email address.")
        }
        if (password.isBlank()) {
            return AuthOperationOutcome.Failure("Please enter your password.")
        }
        return try {
            val res = auth.signInWithEmailAndPassword(email.trim(), password).awaitResult()
            val user = res.user?.toAuthSummary()
                ?: return AuthOperationOutcome.Failure("Unable to complete sign-in.")
            AuthOperationOutcome.Success(user)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException(e)
        }
    }

    suspend fun createAccountWithEmail(email: String, password: String): AuthOperationOutcome {
        if (!AuthValidators.isValidEmail(email)) {
            return AuthOperationOutcome.Failure("Please enter a valid email address.")
        }
        val pwErr = AuthValidators.validatePassword(password)
        if (pwErr != null) return AuthOperationOutcome.Failure(pwErr)
        return try {
            val res = auth.createUserWithEmailAndPassword(email.trim(), password).awaitResult()
            val fbUser = res.user ?: return AuthOperationOutcome.Failure("Account creation incomplete.")
            AuthOperationOutcome.Success(user = fbUser.toAuthSummary())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException(e)
        }
    }

    suspend fun linkEmailAndPassword(email: String, password: String): AuthOperationOutcome {
        val user = auth.currentUser ?: return AuthOperationOutcome.RequiresRecentLogin("Sign in required.")
        if (!AuthValidators.isValidEmail(email)) return AuthOperationOutcome.Failure("Invalid email address.")
        val pwErr = AuthValidators.validatePassword(password)
        if (pwErr != null) return AuthOperationOutcome.Failure(pwErr)
        return try {
            val cred = EmailAuthProvider.getCredential(email.trim(), password)
            val res = user.linkWithCredential(cred).awaitResult()
            val linkedUser = res.user ?: return AuthOperationOutcome.Failure("Linking incomplete.")
            AuthOperationOutcome.Success(user = linkedUser.toAuthSummary())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException(e)
        }
    }

    suspend fun reauthenticateWithEmail(email: String, password: String): AuthOperationOutcome {
        val user = auth.currentUser ?: return AuthOperationOutcome.RequiresRecentLogin("Sign in required.")
        return try {
            val cred = EmailAuthProvider.getCredential(email.trim(), password)
            user.reauthenticate(cred).awaitResult()
            AuthOperationOutcome.Success(user.toAuthSummary())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException(e)
        }
    }

    suspend fun resendEmailVerification(): AuthOperationOutcome {
        val user = auth.currentUser ?: return AuthOperationOutcome.RequiresRecentLogin("Sign in required.")
        return try {
            user.sendEmailVerification().awaitResult()
            AuthOperationOutcome.VerificationEmailSent
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException(e)
        }
    }

    suspend fun refreshUserVerificationStatus(): AuthOperationOutcome {
        val user = auth.currentUser ?: return AuthOperationOutcome.RequiresRecentLogin("Session expired.")
        return try {
            user.reload().awaitResult()
            AuthOperationOutcome.Success(user.toAuthSummary())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException(e)
        }
    }

    suspend fun sendPasswordReset(email: String): AuthOperationOutcome {
        if (!AuthValidators.isValidEmail(email)) {
            return AuthOperationOutcome.Failure("Enter the email address registered on your LR account.")
        }
        return try {
            auth.sendPasswordResetEmail(email.trim()).awaitResult()
            AuthOperationOutcome.VerificationEmailSent
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException(e)
        }
    }

    suspend fun updatePassword(newPassword: String): AuthOperationOutcome {
        val user = auth.currentUser ?: return AuthOperationOutcome.RequiresRecentLogin("Sign in required.")
        val pwErr = AuthValidators.validatePassword(newPassword)
        if (pwErr != null) return AuthOperationOutcome.Failure(pwErr)
        return try {
            user.updatePassword(newPassword).awaitResult()
            AuthOperationOutcome.Success(user.toAuthSummary())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException(e)
        }
    }

    fun getProviderReadinessCatalog(): List<AuthProviderReadiness> {
        val rc = com.example.core.firebase.RemoteConfigHelper.snapshot.value
        val hasWebClient = getWebClientId() != null
        return listOf(
            AuthProviderReadiness(
                providerId = "google.com",
                displayName = "Google Sign-In",
                state = if (hasWebClient && rc.googleAuthEnabled) {
                    AuthProviderActivationState.ACTIVE_PROVISIONED
                } else {
                    AuthProviderActivationState.PREPARED_REQUIRES_CONSOLE_SETUP
                },
                freeTierCompatible = true,
                statusDetail = if (hasWebClient) {
                    "Active via Credential Manager with Web OAuth client and SHA-1 fingerprint."
                } else {
                    "Requires default_web_client_id in Firebase Console."
                }
            ),
            AuthProviderReadiness(
                providerId = "password",
                displayName = "Email & Password",
                state = if (rc.emailPasswordAuthEnabled) {
                    AuthProviderActivationState.ACTIVE_PROVISIONED
                } else {
                    AuthProviderActivationState.PREPARED_REQUIRES_CONSOLE_SETUP
                },
                freeTierCompatible = true,
                statusDetail = if (AuthVerificationPolicy.REQUIRE_EMAIL_VERIFICATION_FOR_ACCESS) {
                    "Active client flow with email_verified enforcement; requires Email/Password toggle in Firebase Console."
                } else {
                    "Active client flow (temporary dev/test policy: unverified email allowed in-app while UID isolation remains enforced)."
                }
            ),
            AuthProviderReadiness(
                providerId = "phone",
                displayName = "Mobile Number & SMS OTP",
                state = AuthProviderActivationState.DEFERRED_BILLING_REQUIRED,
                freeTierCompatible = false,
                statusDetail = "Deferred for production users under zero-cost Spark policy (live SMS requires Blaze billing); debug-emulator testing only."
            )
        )
    }

    /**
     * Checks whether the signed-in user authenticated recently (default <= 5 minutes) and matches
     * the expected UID before permitting irreversible mutations such as permanent account deletion.
     */
    suspend fun hasRecentAuthentication(
        expectedUid: String? = null,
        maxAgeSeconds: Long = 300L
    ): Result<Boolean> {
        val user = auth.currentUser ?: return Result.failure(IllegalStateException("Not authenticated."))
        if (!expectedUid.isNullOrBlank() && user.uid != expectedUid) {
            return Result.failure(SecurityException("Signed-in user does not match expected account."))
        }
        return try {
            val tokenRes = user.getIdToken(false).awaitResult()
            val rawAuthTs = tokenRes.authTimestamp
            val authEpochSec = if (rawAuthTs > 10_000_000_000L) rawAuthTs / 1000L else rawAuthTs
            val nowSec = System.currentTimeMillis() / 1000L
            Result.success(authEpochSec > 0L && (nowSec - authEpochSec) <= maxAgeSeconds)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Forces a fresh user reload/token verification to detect revoked or disabled sessions early.
     */
    suspend fun verifyActiveSessionNotRevokedOrDisabled(): AuthOperationOutcome {
        val user = auth.currentUser ?: return AuthOperationOutcome.RequiresRecentLogin("Sign in required.")
        return try {
            user.reload().awaitResult()
            user.getIdToken(true).awaitResult()
            AuthOperationOutcome.Success(user.toAuthSummary())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException(e)
        }
    }

    suspend fun verifyBeforeUpdateEmail(newEmail: String): AuthOperationOutcome {
        val user = auth.currentUser ?: return AuthOperationOutcome.RequiresRecentLogin("Sign in required.")
        if (!AuthValidators.isValidEmail(newEmail)) {
            return AuthOperationOutcome.Failure("Enter a valid new email address.")
        }
        return try {
            user.verifyBeforeUpdateEmail(newEmail.trim()).awaitResult()
            AuthOperationOutcome.VerificationEmailSent
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException(e)
        }
    }

    suspend fun unlinkProvider(providerId: String): AuthOperationOutcome {
        val user = auth.currentUser ?: return AuthOperationOutcome.RequiresRecentLogin("Sign in required.")
        val currentProviders = user.toAuthSummary().linkedProviderIds
        if (currentProviders.size <= 1) {
            return AuthOperationOutcome.Failure("Cannot unlink your only remaining sign-in method.")
        }
        return try {
            val res = user.unlink(providerId).awaitResult()
            AuthOperationOutcome.Success((res.user ?: user).toAuthSummary())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException(e)
        }
    }

    suspend fun deleteCurrentAuthUser(expectedUid: String): AuthDeletionOutcome {
        if (expectedUid.isBlank()) {
            return AuthDeletionOutcome.SessionMissing("Account identifier is missing.")
        }
        val user = auth.currentUser ?: return AuthDeletionOutcome.SessionMissing(
            "Authentication session is unavailable. Sign in again to finalize account deletion."
        )
        if (user.uid != expectedUid) {
            return AuthDeletionOutcome.SessionMismatch(
                "Signed-in account changed during deletion. Operation aborted to protect the active account."
            )
        }
        return try {
            user.delete().awaitResult()
            AuthDeletionOutcome.Deleted
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val isRecentLogin = e is FirebaseAuthRecentLoginRequiredException ||
                (e as? FirebaseAuthException)?.errorCode == "ERROR_REQUIRES_RECENT_LOGIN" ||
                (e.message?.contains("REQUIRES_RECENT_LOGIN", ignoreCase = true) == true)
            if (isRecentLogin) {
                AuthDeletionOutcome.RequiresRecentLogin(
                    "For your security, sign in again before deleting authentication credentials."
                )
            } else {
                AuthDeletionOutcome.Failed(
                    error = e,
                    message = FirebaseProvider.toUserSafeErrorMessage(
                        e,
                        "Unable to complete authentication deletion right now."
                    )
                )
            }
        }
    }

    suspend fun signOutCompletely() {
        withContext(NonCancellable) {
            runCatching {
                CredentialManager.create(appContext).clearCredentialState(ClearCredentialStateRequest())
            }
            runCatching {
                auth.signOut()
            }
        }
    }

    private suspend fun signInWithFirebaseCredential(credential: AuthCredential): AuthOperationOutcome {
        return try {
            val res = auth.signInWithCredential(credential).awaitResult()
            val user = res.user?.toAuthSummary()
                ?: return AuthOperationOutcome.Failure("Sign-in succeeded without user profile.")
            AuthOperationOutcome.Success(user)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException(e)
        }
    }

    private fun mapException(e: Exception): AuthOperationOutcome {
        if (e is FirebaseAuthRecentLoginRequiredException) {
            return AuthOperationOutcome.RequiresRecentLogin(
                "For your security, reauthenticate before completing this action."
            )
        }
        if (e is FirebaseAuthException) {
            when (e.errorCode) {
                "ERROR_REQUIRES_RECENT_LOGIN" -> return AuthOperationOutcome.RequiresRecentLogin(
                    "For your security, reauthenticate before completing this action."
                )
                "ERROR_USER_DISABLED" -> return AuthOperationOutcome.AccountDisabled(
                    FirebaseProvider.classifyAuthException(e)
                )
                "ERROR_USER_TOKEN_EXPIRED",
                "ERROR_INVALID_USER_TOKEN" -> return AuthOperationOutcome.RequiresRecentLogin(
                    FirebaseProvider.classifyAuthException(e)
                )
            }
            val (_, needsConsole) = FirebaseProvider.classifyRawAuthFailure(e.errorCode, e.localizedMessage)
            return AuthOperationOutcome.Failure(
                userMessage = FirebaseProvider.classifyAuthException(e),
                requiresConsoleActivation = needsConsole
            )
        }
        if (e is FirebaseNetworkException) {
            return AuthOperationOutcome.Failure(
                "Network connection required to verify authentication."
            )
        }
        val (msg, needsConsole) = FirebaseProvider.classifyRawAuthFailure(null, e.localizedMessage)
        return AuthOperationOutcome.Failure(
            userMessage = msg,
            requiresConsoleActivation = needsConsole
        )
    }
}
