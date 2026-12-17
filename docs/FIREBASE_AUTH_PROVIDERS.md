# Firebase Authentication Providers — LR (Life & Resilience)

LR (`com.aistudio.liferesilience.lrwqvm`, Firebase project `gen-lang-client-0489032990`) implements multi-provider Firebase Authentication infrastructure in `AuthRepository.kt` while respecting Firebase Spark free-tier boundaries and strict non-anonymous authentication invariants.

---

## 1. Provider Inventory & Activation Matrix

| Provider | Firebase Provider ID | Free-Tier Compatible? | Implementation Status | Activation / Runtime Guard |
|---|---|---|---|---|
| **Google Sign-In** | `google.com` | Yes (Spark) | **Active & Provisioned** | Credential Manager (`GetSignInWithGoogleOption` / `GetGoogleIdOption`); SHA-1 (`6e:f8:32:...`) & Web OAuth Client (`default_web_client_id`) registered in `app/google-services.json`. |
| **Email & Password** | `password` | Yes (Spark) | **Active Client Flow (Console toggle verify)** | `createAccountWithEmail` (+ Confirm Password), `signInWithEmail`, `sendEmailVerification`, `sendPasswordReset`, `AccountRecovery` flow. Enforces strong passwords, unverified-account gate in UI, AND `email_verified == true` inside `firestore.rules`. Ensure Email/Password is toggled ON in *Firebase Console > Authentication > Sign-in method*. |
| **Mobile Number & SMS OTP** | `phone` | **No for live SMS** (Blaze required) | **Debug-Emulator Only** | `startPhoneNumberVerification()` & UI entry points are gated strictly by `BuildConfig.DEBUG && FirebaseProvider.isAuthEmulatorConfigured()`. Non-emulator invocations fail closed with `requiresConsoleActivation = false` so Spark builds never attempt paid SMS delivery. |
| **Microsoft OAuth** | `microsoft.com` | N/A | **Removed in Phase 03** | Intentionally removed from `AuthRepository`, `AuthModels`, `RemoteConfigHelper`, and UI (`0` occurrences verified). |
| **Email-Link Passwordless** | `emailLink` | N/A | **Removed in Phase 03** | Intentionally removed from `AuthRepository`, `AuthModels`, `RemoteConfigHelper`, and UI (`0` occurrences verified). |
| **Anonymous Auth** | `anonymous` | N/A | **Strictly Prohibited & Absent** | Absent across all production code (`0` matches for `signInAnonymously`). |

---

## 2. Error Classification & Graceful Fallback (`FirebaseProvider.classifyRawAuthFailure`)

- Unactivated providers or `17006` / `ERROR_OPERATION_NOT_ALLOWED` classify cleanly without leaking secrets (`requiresConsoleActivation = true` for Email/Password Console activation; `false` for non-emulator Spark Phone OTP blocks).
- Disabled Firebase accounts (`ERROR_USER_DISABLED`) classify to `AccountDisabled` and route safely to a disabled-account banner with sign-out cleanup.
- Transient network/reCAPTCHA initialization failures classify clearly to diagnostics / `AuthUnavailable` without crashing or forging sessions.

---

## 3. Account Linking, Unlinking & Reauthentication

- **No Mandatory MFA**: Onboarding never forces MFA setup, minimizing friction for Tier-2/3 and senior users.
- **Provider Linking & Unlinking**: `linkGoogleAccount`, `linkEmailAndPassword`, `unlinkProvider` (blocking removal of the last remaining sign-in method), plus `linkPhoneOtp` restricted to debug emulator mode.
- **Recent Login Reauthentication**: `hasRecentAuthentication(300L)` gates account deletion **prior** to any Firestore `DELETING` mutation, backed by `reauthenticateWithGoogle` / `reauthenticateWithEmail` (plus `reauthenticateWithPhoneOtp` in debug emulator mode).

---

## 4. Phase 03 Verification Status

- **Google Sign-In**: Provisioned (`google.com` + OAuth client + SHA-1 + deployed `firestore.rules`).
- **Email & Password**: Complete client UI/validation/verification/recovery implemented and unit/UI tested; owner should confirm Email/Password is enabled in Firebase Console and test live registration/login interactively per `docs/AUTHENTICATION_MANUAL_TEST_GUIDE.md`.
