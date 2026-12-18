package com.example.core.authentication

import com.example.data.model.CloudUserProfile
import com.google.firebase.auth.FirebaseUser

data class AuthUserSummary(
    val uid: String,
    val email: String? = null,
    val phoneNumber: String? = null,
    val displayName: String? = null,
    val emailVerified: Boolean = false,
    val linkedProviderIds: List<String> = emptyList()
)

sealed interface AuthSessionState {
    data object Initializing : AuthSessionState
    data class Unauthenticated(val noticeMessage: String? = null) : AuthSessionState
    data class Authenticating(val providerLabel: String) : AuthSessionState
    data class AwaitingPhoneVerification(
        val phoneE164: String,
        val verificationId: String,
        val resendAvailableAtEpochMs: Long
    ) : AuthSessionState
    data class AwaitingEmailVerification(
        val user: AuthUserSummary,
        val verificationEmailSent: Boolean = true
    ) : AuthSessionState
    data class AuthenticatedProfileLoading(
        val user: AuthUserSummary,
        val sessionGeneration: Long
    ) : AuthSessionState
    data class ProfileLoadFailed(
        val user: AuthUserSummary,
        val reason: String,
        val sessionGeneration: Long
    ) : AuthSessionState
    data class AuthenticatedOnboardingIncomplete(
        val user: AuthUserSummary,
        val sessionGeneration: Long
    ) : AuthSessionState
    data class AuthenticatedOnboardingComplete(
        val user: AuthUserSummary,
        val profile: CloudUserProfile,
        val sessionGeneration: Long
    ) : AuthSessionState
    data class SessionExpiredOrRevoked(val reason: String) : AuthSessionState
    data class AccountDisabled(val reason: String) : AuthSessionState
    data class AuthUnavailable(val reason: String) : AuthSessionState
    data class AccountDeletionInProgress(val stageMessage: String) : AuthSessionState
    data class AccountDeletionTombstoned(
        val user: AuthUserSummary,
        val reason: String,
        val sessionGeneration: Long
    ) : AuthSessionState
}

sealed interface AuthDeletionOutcome {
    data object Deleted : AuthDeletionOutcome
    data class RequiresRecentLogin(val message: String) : AuthDeletionOutcome
    data class SessionMissing(val message: String) : AuthDeletionOutcome
    data class SessionMismatch(val message: String) : AuthDeletionOutcome
    data class Failed(val error: Throwable, val message: String) : AuthDeletionOutcome
}

sealed interface AuthOperationOutcome {
    data class Success(
        val user: AuthUserSummary,
        val verificationEmailSent: Boolean? = null,
        val verificationDispatchNotice: String? = null
    ) : AuthOperationOutcome
    data object VerificationCodeSent : AuthOperationOutcome
    data object VerificationEmailSent : AuthOperationOutcome
    data object Cancelled : AuthOperationOutcome
    data class RequiresRecentLogin(val message: String) : AuthOperationOutcome
    data class AccountDisabled(val message: String) : AuthOperationOutcome
    data class Failure(
        val userMessage: String,
        val requiresConsoleActivation: Boolean = false
    ) : AuthOperationOutcome
}

/**
 * DEFERRED EMAIL VERIFICATION POLICY (Phase 04 / Phase 05 Closeout).
 *
 * Email verification is intentionally deferred while UID-isolated Firestore rules and
 * authentication remain active. LR never sends automatic verification emails during
 * registration, login, or provider linking, and never forges `user.emailVerified`.
 */
object AuthVerificationPolicy {
    const val REQUIRE_EMAIL_VERIFICATION_FOR_ACCESS: Boolean = false
    const val IS_TEMPORARY_UNVERIFIED_EMAIL_POLICY: Boolean = !REQUIRE_EMAIL_VERIFICATION_FOR_ACCESS

    fun shouldBlockUnverifiedPasswordUser(user: AuthUserSummary): Boolean {
        if (!REQUIRE_EMAIL_VERIFICATION_FOR_ACCESS) return false
        return user.linkedProviderIds == listOf("password") && !user.emailVerified
    }

    fun shouldAllowUnverifiedPasswordAccess(user: AuthUserSummary): Boolean {
        return !REQUIRE_EMAIL_VERIFICATION_FOR_ACCESS &&
            user.linkedProviderIds == listOf("password") &&
            !user.emailVerified
    }
}

object AuthValidators {
    private val EMAIL_REGEX = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
    private val E164_REGEX = Regex("^\\+[1-9]\\d{7,14}$")

    const val MIN_ADULT_AGE_YEARS = 18
    const val MAX_ADULT_AGE_YEARS = 120

    fun normalizePhoneToE164(rawInput: String, defaultCountryCode: String = "+91"): String? {
        val cleaned = rawInput.trim()
            .replace(" ", "")
            .replace("-", "")
            .replace("(", "")
            .replace(")", "")
        if (cleaned.isBlank()) return null

        val candidate = when {
            cleaned.startsWith("+") -> cleaned
            cleaned.startsWith("00") -> "+" + cleaned.drop(2)
            cleaned.length == 10 && cleaned.all { it.isDigit() } -> "$defaultCountryCode$cleaned"
            cleaned.length == 11 && cleaned.startsWith("0") && cleaned.drop(1).all { it.isDigit() } ->
                "$defaultCountryCode${cleaned.drop(1)}"
            else -> "+$cleaned"
        }
        return candidate.takeIf { E164_REGEX.matches(it) }
    }

    fun isValidEmail(email: String): Boolean = EMAIL_REGEX.matches(email.trim())

    /**
     * Enforces minimum strong-password policy: >= 8 chars, at least 1 uppercase, 1 lowercase, and 1 digit.
     * Password inputs are never stored or logged.
     */
    fun validatePassword(password: String): String? {
        if (password.length < 8) return "Password must be at least 8 characters long."
        if (!password.any { it.isUpperCase() }) return "Include at least one uppercase letter."
        if (!password.any { it.isLowerCase() }) return "Include at least one lowercase letter."
        if (!password.any { it.isDigit() }) return "Include at least one number."
        return null
    }

    fun validatePasswordConfirmation(password: String, confirmPassword: String): String? {
        val strengthError = validatePassword(password)
        if (strengthError != null) return strengthError
        if (confirmPassword.isEmpty()) return "Confirm your password."
        if (password != confirmPassword) return "Passwords do not match."
        return null
    }

    /**
     * Validates numeric adult age in years without storing full date of birth.
     */
    fun validateAdultAgeYears(rawAge: String): Pair<Int?, String?> {
        val trimmed = rawAge.trim()
        if (trimmed.isBlank()) return null to "Enter your age in years."
        val parsed = trimmed.toIntOrNull()
            ?: return null to "Enter a valid whole number for age."
        if (parsed < MIN_ADULT_AGE_YEARS) {
            return null to "You must be at least 18 years old to register an LR account."
        }
        if (parsed > MAX_ADULT_AGE_YEARS) {
            return null to "Enter an age between 18 and 120."
        }
        return parsed to null
    }

    fun remainingCooldownSeconds(resendAvailableAtEpochMs: Long, nowMs: Long = System.currentTimeMillis()): Int {
        val diff = resendAvailableAtEpochMs - nowMs
        return if (diff <= 0L) 0 else ((diff + 999L) / 1000L).toInt()
    }
}

fun FirebaseUser.toAuthSummary(): AuthUserSummary {
    val providers = providerData
        .map { it.providerId }
        .filter { it != "firebase" && it.isNotBlank() }
        .distinct()
    return AuthUserSummary(
        uid = uid,
        email = email,
        phoneNumber = phoneNumber,
        displayName = displayName,
        emailVerified = isEmailVerified,
        linkedProviderIds = providers
    )
}
