# Authentication Architecture — LR (Life & Resilience)

LR uses **Firebase Authentication** paired with **Jetpack Credential Manager** (`core/authentication/`) to guarantee every session carries a verified Firebase UID without mandatory MFA or anonymous accounts.

---

## 1. Supported Providers

1. **Google Sign-In (Primary)**:
   - Uses `androidx.credentials.CredentialManager` with `GetGoogleIdOption` (silent authorized auto-sign-in attempt) and `GetSignInWithGoogleOption` (interactive Google picker) bound to `R.string.default_web_client_id`.
   - Each `GetCredentialRequest` strictly contains a single credential option.
   - Provisioned in `app/google-services.json` with verified debug keystore SHA-1 (`6E:F8:32:DD:99:80:DA:CA:37:07:BC:D0:B4:09:1F:14:FF:47:6A:30`).
2. **Phone Number SMS OTP**:
   - Uses `PhoneAuthProvider.verifyPhoneNumber(...)` and `PhoneAuthOptions` with `AuthValidators.normalizePhoneToE164()` (`+91` default for 10-digit/0-prefixed Indian numbers) and resend cooldown tracking (`remainingCooldownSeconds`).
3. **Email & Password**:
   - Supports account creation, sign-in, password reset (`sendPasswordResetEmail`), and **email-verification enforcement**: password-only accounts with `!user.emailVerified` enter `AuthSessionState.AwaitingEmailVerification` and cannot enter personalized onboarding or home until verified.
   - `AuthValidators.validatePassword()` enforces >= 8 characters with uppercase, lowercase, and numeric complexity. Passwords are **never** stored or logged.

---

## 2. Session State Machine (`AuthSessionState`)

- `Initializing` — Awaiting initial `FirebaseAuth.AuthStateListener` emission.
- `Unauthenticated` — Displays `AuthFlowRoot` (Welcome with Google/Phone/Email options + pre-auth Emergency 1930 helpline shortcut).
- `Authenticating` — Loading indicator during active sign-in handshake.
- `AwaitingPhoneVerification` — SMS OTP verification entry & resend cooldown.
- `AwaitingEmailVerification` — Email verification holding screen with resend & refresh check.
- `AuthenticatedOnboardingIncomplete` — Signed-in user whose `users/{uid}.onboardingCompleted` is missing or `false`.
- `AuthenticatedOnboardingComplete` — Verified user with completed Firestore profile; unlocks the full LR shell inside `key(uid)`.
- `SessionExpiredOrRevoked` / `AccountDeletionInProgress` — Explicit transition states during reauth prompts or deletion wipes.

---

## 3. Account Linking, Unlinking, Reauthentication & Provider Errors

- **Linking / Unlinking (`AccountSecurityScreen`)**: Users can link or unlink Google, Phone OTP, and Email/Password providers while blocking unlinking of the last remaining sign-in method.
- **Reauthentication (`ReauthenticationDialog`)**: Sensitive actions (account deletion, password changes, unlinking) handle `ERROR_REQUIRES_RECENT_LOGIN` by re-authenticating via the user's active Google, Password, or Phone OTP credential.
- **Honest Console Error Surfacing**: Unenabled providers (`ERROR_OPERATION_NOT_ALLOWED`, `ERROR_BILLING_NOT_ENABLED`) set `requiresConsoleActivation = true` and render clear setup instructions rather than misleading success states.
- **No Anonymous Auth**: `signInAnonymously()` is strictly omitted throughout the codebase.
