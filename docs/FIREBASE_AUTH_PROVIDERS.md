# Firebase Authentication Providers — LR (Life & Resilience)

LR (`com.aistudio.liferesilience.lrwqvm`, Firebase project `gen-lang-client-0489032990`) implements multi-provider Firebase Authentication infrastructure in `AuthRepository.kt` while respecting Firebase Spark free-tier boundaries and strict non-anonymous authentication invariants.

---

## 1. Provider Inventory & Activation Matrix

| Provider | Firebase Provider ID | Free-Tier Compatible? | Implementation Status | Activation / Console Requirement |
|---|---|---|---|---|
| **Google Sign-In** | `google.com` | Yes (Spark) | **Active & Provisioned** | Credential Manager (`GetSignInWithGoogleOption` / `GetGoogleIdOption`); SHA-1 (`6e:f8:32:...`) & Web OAuth Client (`default_web_client_id`) registered in `app/google-services.json`. |
| **Email & Password** | `password` | Yes (Spark) | **Implemented; Console toggle needed** | `createAccountWithEmail`, `signInWithEmail`, `sendEmailVerification`, `sendPasswordReset`. Enforces strong passwords, unverified-account gate in UI, AND `email_verified == true` inside `firestore.rules`. Enable in *Firebase Console > Authentication > Sign-in method > Email/Password*. |
| **Microsoft OAuth** | `microsoft.com` | Yes (Spark) | **Prepared in client (`OAuthProvider`); Console setup needed** | Implemented via `AuthRepository.startSignInWithMicrosoft()` / `linkMicrosoftAccount()` using `OAuthProvider.newBuilder("microsoft.com")`. Zero client secrets embedded in Android code. Requires Microsoft Entra ID app registration + enabling Microsoft provider in Firebase Console. |
| **Email-Link Passwordless** | `emailLink` | Yes (Spark) | **Prepared in client (`ActionCodeSettings`); Console setup needed** | Implemented via `sendSignInEmailLink()`, `isSignInWithEmailLink()`, `completeEmailLinkSignIn()`, and `EmailLinkAuthValidator.isAllowedContinueUrl()`. Uses standard HTTPS App Link targets (zero discontinued Firebase Dynamic Links). Requires enabling Email link (passwordless) in Firebase Console + verified App Link domain. |
| **Mobile Number & SMS OTP** | `phone` | **No for live SMS** (Blaze required beyond test numbers) | **Deferred for live SMS delivery; client flow + diagnostics ready** | `startPhoneNumberVerification()`, `verifyPhoneOtpAndSignIn()`, E.164 normalization (`AuthValidators`). Under LR-P02 zero-cost Spark policy, `phone_otp_live_sms_enabled` defaults to `false`; live SMS requires Blaze billing, while dev/emulator verification remains usable with test numbers or Auth Emulator. |
| **Anonymous Auth** | `anonymous` | N/A | **Strictly Prohibited & Removed** | Absent across all production code (`0` matches for `signInAnonymously`). |

---

## 2. Error Classification & Graceful Fallback (`FirebaseProvider.classifyRawAuthFailure`)

Whenever an unactivated or unconfigured provider is invoked (e.g., Firebase error `17006` / `ERROR_OPERATION_NOT_ALLOWED`, `ERROR_BILLING_NOT_ENABLED`, or missing `reCAPTCHA Enterprise` tenant configuration), `AuthRepository` classifies the error into `requiresConsoleActivation = true`, logs zero secrets, and offers one-tap recovery to Google Sign-In in `AuthScreens.kt`.

---

## 3. Account Linking, Unlinking & Reauthentication

- **No Mandatory MFA**: Onboarding never forces MFA setup, minimizing friction for Tier-2/3 and senior users.
- **Provider Linking & Unlinking**: `linkGoogleAccount`, `linkMicrosoftAccount`, `linkEmailAndPassword`, `linkPhoneOtp`, and `unlinkProvider` (blocking removal of the last remaining sign-in method).
- **Recent Login Reauthentication**: Account deletion and sensitive credential changes trigger reauthentication (`reauthenticateWithGoogle`, `reauthenticateWithEmail`, `reauthenticateWithPhoneOtp`).

---

## 4. Phase 03 Readiness Assessment

- **Provisioned today for immediate Google login**: Ready (`google.com` + OAuth client + SHA-1 + `firestore.rules` deployed).
- **Conditional items for full 5-provider launch in Phase 03**: Enable Email/Password, Microsoft (Entra ID), and Email-Link App Link domain in Firebase Console (all zero-cost on Spark), and decide whether live Phone SMS OTP justifies Blaze billing post-prototype or stays emulator/test-number only.
