# Authentication Architecture — LR (Life & Resilience)

LR uses **Firebase Authentication** paired with **Jetpack Credential Manager** (`core/authentication/`) to guarantee every session carries a verified Firebase UID without mandatory MFA or anonymous accounts.

---

## 1. Supported Providers

1. **Google Sign-In (Active, Provisioned)**:
   - Uses `androidx.credentials.CredentialManager` with `GetGoogleIdOption` (silent authorized auto-sign-in attempt) and `GetSignInWithGoogleOption` (interactive Google picker) bound to `R.string.default_web_client_id`.
   - Each `GetCredentialRequest` strictly contains a single credential option.
   - Provisioned in `app/google-services.json` with verified debug keystore SHA-1 (`6E:F8:32:DD:99:80:DA:CA:37:07:BC:D0:B4:09:1F:14:FF:47:6A:30`).
2. **Email & Password (Active Client Flow)**:
   - Supports account creation (CTA `"Create Account"`, with **Confirm Password** validation via `AuthValidators.validatePasswordConfirmation`), sign-in, password reset (`sendPasswordResetEmail`), and **Account Recovery** assistance screen (`ACCOUNT_RECOVERY`).
   - **Genuine Verification & Temporary Dev/Testing Policy (`AuthVerificationPolicy`)**:
     - `AuthRepository` sends real verification emails via `user.sendEmailVerification()` without silently swallowing failures, and surfaces explicit `verificationEmailSent` / `verificationDispatchNotice` feedback alongside non-blocking verification status banners (`Resend verification`, `Check status`) in `ProfileScreen` and `AccountSecurityScreen`.
     - Genuine Firebase `user.emailVerified` status is **never forged** client-side. Under the temporary development/testing toggle (`AuthVerificationPolicy.REQUIRE_EMAIL_VERIFICATION_FOR_ACCESS = false` paired with `isOwner(uid)` in `/firestore.rules`), unverified Email & Password users can complete onboarding and test features directly while maintaining strict per-UID isolation and schema validation. Setting `REQUIRE_EMAIL_VERIFICATION_FOR_ACCESS = true` and restoring `isOwnerVerified(uid)` in `/firestore.rules` immediately re-enforces verified-email blocking (`AwaitingEmailVerification`) for production.
   - `AuthValidators.validatePassword()` enforces >= 8 characters with uppercase, lowercase, and numeric complexity. Passwords and confirmations are stored strictly in volatile `remember` state and never persisted or logged.
3. **Phone Number SMS OTP (Debug-Emulator Only)**:
   - Uses `PhoneAuthProvider.verifyPhoneNumber(...)` and `PhoneAuthOptions` with `AuthValidators.normalizePhoneToE164()` (`+91` default) and resend cooldown tracking.
   - Exposed in UI and allowed in `AuthRepository` **strictly when `BuildConfig.DEBUG && FirebaseProvider.isAuthEmulatorConfigured()`**; live paid SMS OTP is excluded under LR's zero-cost Spark policy.

**Explicitly Excluded Providers**: `signInAnonymously()`, Microsoft OAuth (`microsoft.com`), Email-Link (`emailLink`), GitHub, Facebook, Twitter, and mandatory MFA.

---

## 2. Session State Machine (`AuthSessionState`)

- `Initializing` — Awaiting initial `FirebaseAuth.AuthStateListener` emission and revoked/disabled token verification (`verifyActiveSessionNotRevokedOrDisabled`).
- `Unauthenticated` — Displays `AuthFlowRoot` (Welcome with Google Sign-In, Email & Password, Account Recovery, optional Debug-Emulator Phone OTP, and pre-auth Emergency 1930 helpline shortcut).
- `Authenticating` — Loading indicator during active sign-in handshake.
- `AuthenticatedProfileLoading` — Loading `/users/{uid}` after verified sign-in before deciding onboarding vs home (`LR-SEC-011`).
- `ProfileLoadFailed` — Fail-closed retry screen when Firestore profile lookup fails transiently (exposes Retry + Sign Out, never misroutes existing accounts into new onboarding).
- `AwaitingPhoneVerification` — Debug-emulator-only SMS OTP verification entry & resend cooldown.
- `AwaitingEmailVerification` — Email verification holding screen with resend & refresh check.
- `AuthenticatedOnboardingIncomplete` — Verified user whose `users/{uid}` document does not exist or `onboardingCompleted == false`.
- `AuthenticatedOnboardingComplete` — Verified user with completed Firestore profile; unlocks the full LR shell inside `key(uid)`.
- `AccountDisabled` — Terminal notice surfaced if Firebase reports a disabled user account (`ERROR_USER_DISABLED`) after cleanup.
- `AuthUnavailable` — Temporary service/configuration fallback when Firebase Auth cannot initialize or complete requests.
- `SessionExpiredOrRevoked` / `AccountDeletionInProgress` — Explicit transition states during revoked-session teardown or permanent deletion wipes.

---

## 3. Account Linking, Unlinking, Reauthentication & Provider Errors

- **Linking / Unlinking (`AccountSecurityScreen`)**: Split cleanly into `features/profile/AccountSecurityScreen.kt`. Users can link/unlink Google and Email/Password (plus Phone OTP strictly in debug emulator mode), update password (with confirmation password validation), update email (`verifyBeforeUpdateEmail`), and are blocked from unlinking the last remaining sign-in method.
- **Reauthentication (`ReauthenticationDialog`)**: Sensitive actions (account deletion, password/email changes, unlinking) enforce `hasRecentAuthentication(300L)` **before** mutating Firestore (`DELETING` lock) and support Google or Email/Password (plus debug-emulator Phone OTP) reauthentication.
- **Honest Diagnostic Classification**: Firebase `ERROR_OPERATION_NOT_ALLOWED` / `17006` / `ERROR_BILLING_NOT_ENABLED` / `ERROR_USER_DISABLED` are classified cleanly in `FirebaseProvider.classifyRawAuthFailure()` with zero leaked secrets.
- **Volatile Inputs (`LR-SEC-010`)**: Passwords, confirm passwords, OTPs, emails, and PII use Compose `remember` (never `rememberSaveable`).
