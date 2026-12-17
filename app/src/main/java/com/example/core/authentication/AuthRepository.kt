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
import com.example.R
import com.example.core.firebase.FirebaseProvider
import com.example.core.firebase.awaitResult
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseException
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.ActionCodeSettings
import com.google.firebase.auth.AuthCredential
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.OAuthProvider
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

object EmailLinkAuthValidator {
    fun isAllowedContinueUrl(url: String): Boolean {
        val trimmed = url.trim()
        return trimmed.startsWith("https://") && trimmed.length in 12..512 && !trimmed.contains(" ")
    }
}

class AuthRepository(private val appContext: Context) {

    companion object {
        const val DEFAULT_EMAIL_LINK_CONTINUE_URL = "https://gen-lang-client-0489032990.firebaseapp.com/__/auth/links"
    }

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

    // ---- Phone Number SMS OTP Authentication ----

    suspend fun startPhoneNumberVerification(
        activityContext: Context,
        phoneE164: String,
        forceResendingToken: PhoneAuthProvider.ForceResendingToken? = null
    ): PhoneCodeStartResult {
        val activity = activityContext.findActivity()
            ?: return PhoneCodeStartResult.Failed("Foreground screen required for SMS verification.")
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
            runCatching { fbUser.sendEmailVerification().awaitResult() }
            AuthOperationOutcome.Success(fbUser.toAuthSummary())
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
            runCatching { linkedUser.sendEmailVerification().awaitResult() }
            AuthOperationOutcome.Success(linkedUser.toAuthSummary())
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

    // ---- Microsoft OAuth (microsoft.com) Provider Readiness ----

    suspend fun startSignInWithMicrosoft(activityContext: Context): AuthOperationOutcome {
        val activity = activityContext.findActivity()
            ?: return AuthOperationOutcome.Failure("Unable to locate foreground screen for Microsoft Sign-In.")
        return try {
            val pending = auth.pendingAuthResult
            val result = if (pending != null) {
                pending.awaitResult()
            } else {
                val provider = OAuthProvider.newBuilder("microsoft.com")
                    .setScopes(listOf("User.Read"))
                    .build()
                auth.startActivityForSignInWithProvider(activity, provider).awaitResult()
            }
            val user = result.user?.toAuthSummary()
                ?: return AuthOperationOutcome.Failure("Microsoft sign-in completed without a user profile.")
            AuthOperationOutcome.Success(user)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException(e)
        }
    }

    suspend fun linkMicrosoftAccount(activityContext: Context): AuthOperationOutcome {
        val activity = activityContext.findActivity()
            ?: return AuthOperationOutcome.Failure("Unable to locate foreground screen.")
        val user = auth.currentUser ?: return AuthOperationOutcome.RequiresRecentLogin("Sign in required.")
        return try {
            val provider = OAuthProvider.newBuilder("microsoft.com")
                .setScopes(listOf("User.Read"))
                .build()
            val linked = user.startActivityForLinkWithProvider(activity, provider).awaitResult()
            val summary = linked.user?.toAuthSummary()
                ?: return AuthOperationOutcome.Failure("Microsoft linking incomplete.")
            AuthOperationOutcome.Success(summary)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException(e)
        }
    }

    // ---- Passwordless Email-Link Authentication Readiness (Zero Dynamic Links) ----

    fun buildEmailLinkActionCodeSettings(
        continueUrl: String,
        androidPackageName: String = appContext.packageName
    ): ActionCodeSettings {
        require(EmailLinkAuthValidator.isAllowedContinueUrl(continueUrl)) {
            "Email-Link continueUrl must use HTTPS and contain no whitespace."
        }
        return ActionCodeSettings.newBuilder()
            .setUrl(continueUrl.trim())
            .setHandleCodeInApp(true)
            .setAndroidPackageName(androidPackageName, true, null)
            .build()
    }

    suspend fun sendSignInEmailLink(
        email: String,
        continueUrl: String = DEFAULT_EMAIL_LINK_CONTINUE_URL
    ): AuthOperationOutcome {
        if (!AuthValidators.isValidEmail(email)) {
            return AuthOperationOutcome.Failure("Please enter a valid email address.")
        }
        if (!EmailLinkAuthValidator.isAllowedContinueUrl(continueUrl)) {
            return AuthOperationOutcome.Failure(
                "Passwordless email sign-in requires a verified HTTPS App Link domain in Firebase Console.",
                requiresConsoleActivation = true
            )
        }
        return try {
            val settings = buildEmailLinkActionCodeSettings(continueUrl)
            auth.sendSignInLinkToEmail(email.trim(), settings).awaitResult()
            AuthOperationOutcome.VerificationEmailSent
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            mapException(e)
        }
    }

    fun isSignInWithEmailLink(emailLink: String): Boolean {
        if (emailLink.isBlank()) return false
        return runCatching { auth.isSignInWithEmailLink(emailLink.trim()) }.getOrDefault(false)
    }

    suspend fun completeEmailLinkSignIn(email: String, emailLink: String): AuthOperationOutcome {
        if (!AuthValidators.isValidEmail(email)) {
            return AuthOperationOutcome.Failure("Please enter the email address used to request this link.")
        }
        if (!isSignInWithEmailLink(emailLink)) {
            return AuthOperationOutcome.Failure("The provided link is not a valid sign-in link.")
        }
        return try {
            val res = auth.signInWithEmailLink(email.trim(), emailLink.trim()).awaitResult()
            val user = res.user?.toAuthSummary()
                ?: return AuthOperationOutcome.Failure("Email-link sign-in completed without a user profile.")
            AuthOperationOutcome.Success(user)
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
                    "Configured via Credential Manager with Web OAuth client and SHA-1 fingerprint."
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
                statusDetail = "Client flow and email_verified enforcement ready; enable Email/Password in Firebase Console."
            ),
            AuthProviderReadiness(
                providerId = "microsoft.com",
                displayName = "Microsoft Sign-In",
                state = if (rc.microsoftAuthEnabled) {
                    AuthProviderActivationState.ACTIVE_PROVISIONED
                } else {
                    AuthProviderActivationState.PREPARED_REQUIRES_CONSOLE_SETUP
                },
                freeTierCompatible = true,
                statusDetail = "Prepared via OAuthProvider(\"microsoft.com\") with zero embedded secrets; requires Entra ID app registration + Firebase Console setup."
            ),
            AuthProviderReadiness(
                providerId = "emailLink",
                displayName = "Email-Link Passwordless",
                state = if (rc.emailLinkAuthEnabled) {
                    AuthProviderActivationState.ACTIVE_PROVISIONED
                } else {
                    AuthProviderActivationState.PREPARED_REQUIRES_CONSOLE_SETUP
                },
                freeTierCompatible = true,
                statusDetail = "Prepared via ActionCodeSettings (no Dynamic Links); requires Firebase Console Email-Link activation and verified HTTPS App Link domain."
            ),
            AuthProviderReadiness(
                providerId = "phone",
                displayName = "Mobile Number & SMS OTP",
                state = if (rc.phoneOtpLiveSmsEnabled) {
                    AuthProviderActivationState.ACTIVE_PROVISIONED
                } else {
                    AuthProviderActivationState.DEFERRED_BILLING_REQUIRED
                },
                freeTierCompatible = false,
                statusDetail = "Deferred for live SMS delivery to comply with zero-cost Spark policy (SMS pricing requires Blaze billing); testable in dev via test numbers or emulator."
            )
        )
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

    suspend fun deleteCurrentAuthUser(): Result<Unit> {
        val user = auth.currentUser ?: return Result.success(Unit)
        return try {
            user.delete().awaitResult()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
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
            if (e.errorCode == "ERROR_REQUIRES_RECENT_LOGIN") {
                return AuthOperationOutcome.RequiresRecentLogin(
                    "For your security, reauthenticate before completing this action."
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
