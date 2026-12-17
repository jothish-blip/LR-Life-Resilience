# Architecture — LR (Life & Resilience)

LR uses a modular **Clean Architecture + MVVM** structure inside package `com.example` (`applicationId = "com.aistudio.liferesilience.lrwqvm"`), separating Firebase authentication and UID-isolated cloud storage from pure Kotlin fraud analyzers, Android hardware integrations, and monochromatic Jetpack Compose UI.

---

## 1. Layer Breakdown

```text
UI / Navigation Shell (LrAppRoot + key(session.user.uid))
   ├── Pre-Auth Shell (AuthFlowRoot / Unauth Emergency 1930)
   ├── Personalized 6-Step Onboarding (PersonalizedOnboardingScreen)
   └── Authenticated Workspace (Home, Analyze, Activity, Safety, Settings, Profile, AccountLifecycle)
          └── LrMainViewModel (sessionGeneration + activeUid + StateFlow)
                 ├── AuthRepository (Credential Manager Google, Phone OTP, Email/Password)
                 ├── CloudUserRepository (Named Firestore DB + MemoryCacheSettings)
                 ├── ProfilePhotoManager (Firebase Storage + Volatile Memory Cache)
                 ├── LegacyRoomMigrationManager (Explicit-Consent Legacy DB Upload & Wipe)
                 ├── DevicePreferencesRepository (Non-User Theme & Language DataStore)
                 └── UniversalAnalysisCoordinator
                        ├── InputSanitizer & SensitiveDataRedactor (6 Policies)
                        ├── On-Device Deterministic Analyzers + ML Kit / CameraX / PackageManager
                        └── GeminiSafetyEngine (Firebase.ai + AppCheckHelper Gate)
```

### Presentation & Navigation Layer (`core/navigation/`, `features/`, `core/design/`, `ui/theme/`)
- **UID-Isolated Root Shell (`LrAppRoot.kt`)**: Observes `AuthSessionState` from `LrMainViewModel` and routes strictly across:
  - `Initializing` / `AccountDeletionInProgress`
  - `Unauthenticated` / `Authenticating` / `AwaitingPhoneVerification` / `AwaitingEmailVerification` / `SessionExpiredOrRevoked` (using `DeviceOnlySettings` for shell theme/language and exposing an emergency-only `CybercrimeReportingScreen` shortcut without account drafts)
  - `AuthenticatedOnboardingIncomplete` (keyed by `uid`, launching `PersonalizedOnboardingScreen`)
  - `AuthenticatedOnboardingComplete` (keyed by `uid`, hosting the Navigation Compose graph, `LegacyMigrationDialog` if an unmigrated local DB exists, and authenticated `ACTION_SEND` share intake)
- **Type-Safe Navigation (`LrRoutes.kt`)**: `@Serializable` destinations (`HomeRoute`, `ProfileRoute`, `AccountSecurityRoute`, `AccountDeletionRoute`, `AnalyzeRoute`, `ActivityRoute`, `SafetyRoute`, `SettingsRoute`, `AnalysisResultRoute`, `QrScannerRoute`, `ApkInspectorRoute`, `IdentitySafetyRoute`, `CybercrimeReportRoute`, `TrustedContactsRoute`, `AttackLabRoute`).

### Authentication & Firebase Core (`core/authentication/`, `core/firebase/`, `core/security/`)
- **`AuthRepository`**: Handles Jetpack Credential Manager (`GetGoogleIdOption` / `GetSignInWithGoogleOption`), Firebase Phone Auth SMS OTP (`PhoneAuthProvider`), Email/Password sign-in/registration/password-reset/email-verification, credential linking/unlinking, recent-login reauthentication, and complete sign-out (`ClearCredentialStateRequest` + `FirebaseAuth.signOut()`). Never calls `signInAnonymously()`.
- **`FirebaseProvider`**: Initializes and configures named Firestore database `ai-studio-android-lr-817b442a-fef0-47ef-acc1-e9dc0bd794ad` (`R.string.firestore_database_id`) with **`MemoryCacheSettings`** (disk persistence disabled), plus Firebase Auth, Cloud Storage, Cloud Functions, and user-safe exception mapping.
- **`AppCheckHelper`**: Installs `DebugAppCheckProviderFactory` (`BuildConfig.DEBUG`) or `RecaptchaAppCheckProviderFactory` (`R.string.recaptcha_site_key` in release) and tracks `isProviderInstalled` separately from `tokenAttestationVerified`.

### Data Layer (`data/model/`, `data/remote/`, `data/local/`, `data/repository/`)
- **Cloud Models (`CloudModels.kt`)**: Serializable/Firestore schema mappers enforcing `SensitiveDataRedactor` (`SanitizationPolicy.FUTURE_CLOUD_SYNC`) prior to writing `CloudAnalysisRecord` and `CloudIncidentReport`, stripping null optionals, avoiding redundant `@DocumentId` fields in write maps, and preserving server timestamps.
- **`CloudUserRepository`**: Strictly scopes every read, real-time snapshot listener (`snapshots(MetadataChanges.INCLUDE)`), write, and delete under `users/{uid}` (`preferences/main`, `analyses`, `trustedContacts`, `safetyChecklists`, `consents`, `reports`, `notifications`). Exposes `CloudSyncStatusBanner` (`SYNCED`, `SYNCING`, `OFFLINE_MEMORY_ONLY`, `PERMISSION_DENIED`, `ERROR`).
- **`ProfilePhotoManager`**: Decodes `content://` Photo Picker or camera bitmap streams in memory, crops square (`<= 512 px`), strips EXIF by re-encoding fresh JPEG bytes (`<= 512 KB`), uploads to `users/{uid}/profile/avatar.jpg`, holds rendered `ImageBitmap` strictly in volatile memory (`StateFlow`), and wipes immediately on logout/account switch.
- **`DevicePreferencesRepository`**: Stores strictly non-user device defaults (`themeMode`, `language`) in `lr_device_only_preferences`.
- **`LegacyRoomMigrationManager`**: Detects legacy `lr_safety_database.db` only if present on disk, lets the signed-in owner explicitly upload & wipe or delete without upload, and purges legacy SQLite + `lr_preferences` files cleanly.

### Domain Layer (`domain/model/`, `domain/analysis/`)
- Deterministic analyzers (`ContentTypeDetector`, `MessageAnalyzer`, `UrlAnalyzer`, `CallAnalyzer`, `PaymentAnalyzer`, `EmailAnalyzer`, `QrAnalyzer`, `ApkAnalyzer`, `IdentityAnalyzer`, `OcrAndImageHelper`) plus `UniversalAnalysisCoordinator` and `GeminiSafetyEngine` (`gemini-4-hydrogen` / `gemini-3.5-flash-lite`).

---

## 2. Offline & Session Guarantees

- **Strict Disk Isolation**: Because Firestore runs with `MemoryCacheSettings` and avatars remain strictly in RAM, authenticated user data is never cached to unencrypted device SQLite/disk caches across logout or user changes.
- **On-Device Analyzers During Session**: Within an active signed-in session, deterministic analyzers, CameraX QR scanning, ML Kit OCR, and `ApkAnalyzer` run 100% locally without network dependencies. Cloud sync operations report explicit connectivity/permission banners (`OFFLINE_MEMORY_ONLY` / `PERMISSION_DENIED` / `ERROR`) rather than pretending to succeed offline indefinitely.
- **Account Deletion**: `executeCompleteAccountDeletion()` invokes callable Cloud Function `deleteUserAccountData` first (`enforceAppCheck: true`, 5-minute `auth_time` check), falling back seamlessly to verified client-side Storage + recursive Firestore subcollection deletion + `FirebaseUser.delete()` + legacy cleanup + memory purge if Functions are not yet deployed.
