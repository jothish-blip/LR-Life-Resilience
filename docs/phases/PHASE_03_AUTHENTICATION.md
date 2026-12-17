# LR-P03 — Phase 03: Authentication, User Accounts & Security Validation Report

**Phase:** `LR-P03` (Phase 03 — Authentication, User Accounts & Security Validation)  
**Primary Modules:** `core/authentication/`, `core/firebase/`, `features/authentication/`, `features/onboarding/`, `features/profile/`, `features/account/`, `data/remote/`, `data/local/`, `firestore.rules`

---

## 1. Delivered Capabilities & Scope Alignment

1. **Approved Spark-Tier Authentication (`AuthRepository`, `AuthScreens`)**:
   - **Google Sign-In (`google.com`)**: Active & provisioned via Jetpack `CredentialManager` (`GetGoogleIdOption` silent + `GetSignInWithGoogleOption` interactive).
   - **Email & Password (`password`)**: Registration with **Confirm Password** validation (`AuthValidators.validatePasswordConfirmation`), strong password checks, password reset, **Account Recovery** assistance (`ACCOUNT_RECOVERY`), and mandatory email verification gating (`AwaitingEmailVerification` + `firestore.rules` `email_verified == true`).
   - **Phone Number SMS OTP (`phone`)**: Restricted strictly to **`BuildConfig.DEBUG && FirebaseProvider.isAuthEmulatorConfigured()`**; production/Spark release builds exclude paid SMS flows and fail closed with `requiresConsoleActivation = false`.
   - **Removed Outside-Scope Providers**: Completely removed `microsoft.com` OAuth and `emailLink` passwordless auth from codebase, models, Remote Config, and UI, alongside zero `signInAnonymously` and zero mandatory MFA.
2. **Atomic 6-Step Personalized Onboarding (`PersonalizedOnboardingScreen`, `CloudUserRepository`)**:
   - Replaced the age checkbox with validated numeric adult **Age (18–120 years)** (`AuthValidators.validateAdultAgeYears`), omitted Cloud Storage photo picker/upload UI in favor of crisp monochrome initials avatars, and committed profile, preferences, consents, and welcome notification atomically via Firestore `WriteBatch` (`completeOnboardingAtomically`), matching `firestore.rules` `getAfter(...)` enforcement.
3. **Profile Management & Split Account Security (`ProfileAndAvatarScreens`, `AccountSecurityScreen`)**:
   - Removed raw Firebase UID exposure from UI in favor of an **Account Overview** summary, added numeric `age` editing, split `AccountSecurityScreen` + `ReauthenticationDialog` cleanly out into `features/profile/AccountSecurityScreen.kt`, and added password confirmation validation in password updates.
4. **Verified Permanent Account Deletion (`AccountDeletionScreen`, `LrMainViewModel`)**:
   - Checks `authRepository.hasRecentAuthentication(300L)` **before** marking Firestore `DELETING` (`LR-SEC-002`), adds a transparent Spark-tier session token-expiry notice in UI, wipes all 7 Firestore subcollections + `/users/{uid}` + Auth user, runs `LegacyRoomMigrationManager.purgeLegacyLocalStores()` (`LrDatabase.closeAndResetInstance()`), and terminates Firestore deterministically (`FirebaseProvider.terminateAndClearFirestoreCache()`).

---

## 2. Security Validation Closures (`LR-SEC-001` – `LR-SEC-012`)

- **LR-SEC-001**: Reset `_cloudPreferencesLoaded` and `defaultUnloadedPreferences()` in `teardownAccountScope()`, gating AI/history writes on cloud preferences load completion.
- **LR-SEC-002**: Verified `hasRecentAuthentication(300L)` prior to Firestore `DELETING` mutation during account deletion.
- **LR-SEC-003 / LR-SEC-011**: Added startup `verifyActiveSessionNotRevokedOrDisabled()`, `AccountDisabled`/`AuthUnavailable` banners, and `ProfileLoadFailed` retry gate (never misroutes Firestore errors into onboarding).
- **LR-SEC-004**: Enforced `isSameSession(originUid, originGen)` across all mutable operations, collectors, OCR, APK, activity, contacts, checklists, reports, preferences, and profile updates.
- **LR-SEC-006**: Added bounded `FirebaseProvider.terminateAndClearFirestoreCache(appContext)` on sign-out and account deletion.
- **LR-SEC-007**: Removed Cloud Functions and Cloud Storage calls from active UI flows (`profile_photo_upload_enabled = false`, `cloud_functions_deletion_enabled = false`).
- **LR-SEC-008**: Restricted Phone OTP strictly to `BuildConfig.DEBUG && isAuthEmulatorConfigured()` with honest Spark error (`requiresConsoleActivation = false`).
- **LR-SEC-009**: Quarantined unowned pre-cloud Room DBs as `QuarantinedUnowned` (delete-only or keep quarantined, never uploaded to any account) and added `LrDatabase.closeAndResetInstance()`.
- **LR-SEC-010**: Audited and switched all PII, credential, OTP, contact, analysis input, incident report, and decoded QR inputs from `rememberSaveable` to volatile `remember`.
- **LR-SEC-012**: Enforced atomic onboarding `WriteBatch` matching deployed `firestore.rules` (`getAfter(...)` + adult `age` `18..120` bounds).

---

## 3. Verification Summary (All Passed)

- `./gradlew :app:testDebugUnitTest --console=plain`: **63/63 tests passed, 0 failed, 0 skipped** (including 8 tests in `Phase03AuthAndSecurityTest` and 5 UI tests in `LrComposeUiTest`).
- `FIRESTORE_EMULATOR_HOST="127.0.0.1:8085" node --test firestore.test.js`: **22/22 tests passed, 0 failed** (live rules deployed via `DeployRules`).
- `./gradlew :app:assembleDebug :app:lintDebug --console=plain`: **BUILD SUCCESSFUL (0 Lint errors)**.
- Static prohibited-pattern scan (`signInAnonymously`, `microsoft.com`, `emailLink`, `deleteUserAccountData`, `rememberSaveable` on PII/credentials) across `app/src/main/`: **0 violations**.
- **Manual Verification Guide**: See `docs/AUTHENTICATION_MANUAL_TEST_GUIDE.md` for Firebase Console Email/Password check & physical device / streaming emulator interactive scenarios.
