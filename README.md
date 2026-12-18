# LR — Life & Resilience

> **Check before you trust.**

LR (Life & Resilience) is a native Android Kotlin & Jetpack Compose digital safety companion built for everyday people, families, students, senior citizens, and Tier-2/3 & rural users across India. It pairs a strict high-contrast **black-and-white monochromatic design** with **fail-closed security**, **authenticated Firebase cloud synchronization**, and **on-device deterministic fraud inspection** across messages, links, phone numbers, UPI/payment prompts, QR codes, email headers, installed apps/APKs, screenshots, and account-safety risks.

---

## Features

- **Multi-Provider Firebase Authentication (`AuthRepository`, `AuthScreens`)**:
  - **Google Sign-In** (active, provisioned) via Jetpack **Credential Manager** (`GetSignInWithGoogleOption` / `GetGoogleIdOption`).
  - **Email & Password** registration (CTA `"Create Account"` with confirmation password validation), sign-in, password reset, account recovery workflow, and explicit deferred email verification policy (`AuthVerificationPolicy.REQUIRE_EMAIL_VERIFICATION_FOR_ACCESS = false`, never auto-dispatching verification emails or forging `emailVerified`).
  - **Debug-Emulator-Only Phone SMS OTP (`phone`)**: E.164 normalization (`+91` default) and cooldown timer exposed strictly when `BuildConfig.DEBUG && FirebaseProvider.isAuthEmulatorConfigured()`. Live SMS delivery is excluded under the strict zero-cost Spark policy.
  - **Explicitly Excluded**: Anonymous auth (`signInAnonymously`), mandatory MFA, Microsoft OAuth (`microsoft.com`), and Email-Link (`emailLink`) passwordless auth are completely absent.
  - **Session Security**: Revoked/disabled token verification on startup, fail-closed `ProfileLoadFailed` retry gate (never forces new onboarding on transient Firestore errors), recent-login reauthentication (`hasRecentAuthentication(300L)`), account linking/unlinking, and deterministic cache teardown on sign-out.
- **6-Step Personalized Onboarding (`PersonalizedOnboardingScreen`)**:
  - Captures First & Last Name, numeric **Age (18–120 years)** (`ageEligible`), Country / State / City, unified M3 `LrLanguageDropdown` (`en`, `te`, `hi`), profession, optional discovery source, monochrome initials avatar preview, mandatory Privacy Acknowledgement, opt-in history switch (`false` by default), and optional Gemini AI consent, committed atomically via a Firestore `WriteBatch` to `users/{uid}` in Firestore.
- **Native UI/UX & Notifications (`HomeScreen`, `LrLanguageDropdown`, `LrNotificationsSheet`, `LrNotificationHelper`)**:
  - Unified M3 `LrLanguageDropdown` across Welcome, Onboarding, and Profile; `HomeScreen` responsive header (`320.dp+`), unread notifications badge opening `LrNotificationsSheet` (mark-read & delete), `VISIBILITY_PRIVATE` system notifications with generic lock-screen `publicVersion` and UID-bound deep links, 3 categorized Security Tool groups, and `imePadding()` + `ImeAction` flows across forms.
- **Profile, Initials Avatar & Account Deletion (`ProfileAndAvatarScreens`, `AccountSecurityScreen`, `AccountLifecycleScreens`)**:
  - View/edit profile details (including adult age 18–120) with `Account Overview` status (never exposing raw internal UIDs), manage linked providers and password/email updates in `AccountSecurityScreen`, and execute permanent `DELETE`-confirmed **Verified Client Recursive Account Deletion** (recent-auth gate in both client & `firestore.rules`, `DELETING` state lock, `/deletionTombstones/{uid}`, all 7 Firestore subcollections + `/users/{uid}`, Firebase Auth delete with `AccountDeletionTombstoned` safe recovery, legacy DB/draft purge, and `terminateAndClearFirestoreCache`).
- **Cloud-First UID-Isolated Storage (`CloudUserRepository`, `FirebaseProvider`)**:
  - Every authenticated user's profile, preferences, complete sanitized analyses, trusted contacts, safety checklists, consent logs, cybercrime incident drafts, and notifications live strictly under `users/{uid}/...` in named Firestore database `ai-studio-android-lr-817b442a-fef0-47ef-acc1-e9dc0bd794ad`.
  - Configured with **`MemoryCacheSettings`** (persistent disk SQLite cache disabled), timeout-checked `terminateAndClearFirestoreCache()` on sign-out/deletion, accurate 8-listener metadata banners, `toCreateMap` vs `toUpdateMap` immutable-timestamp separation, `SelectedAnalysisUiState` stale-state-free detail loading, and paginated (`100`/page) retention pruning preserving `saved == true`.
  - Non-user device shell settings (`themeMode`, `language`) use `DevicePreferencesRepository` solely for pre-auth shell appearance.
- **Explicit-Consent Legacy Room Migration (`LegacyRoomMigrationManager`)**:
  - For pre-cloud upgrades where `lr_safety_database.db` exists on disk, verifies ownership metadata before allowing cloud migration; **unowned legacy databases are quarantined** with `QuarantinedUnowned` (delete without uploading or keep quarantined only) to prevent cross-user data leakage on shared devices.
- **Universal Analyze Hub & Volatile Session Drafts (`AnalyzeScreen`, `AnalysisDraftStore`)**: Auto-detects content type (Message, URL, Phone, UPI/Payment, Email, QR Payload) and routes to dedicated deterministic analyzers, plus direct entry points for **QR Scanner**, **App/APK Inspector**, **Screenshot OCR**, and **Account Check**. Unfinished drafts live strictly in volatile per-session memory (`LrMainViewModel`, cleared on sign-out/deletion, with legacy disk draft files purged cleanly via `AnalysisDraftStore.purgeLegacyDraftFiles()`), never written to disk or synced to Firestore, with explicit Resume / Replace / Discard recovery banners.
- **Deterministic On-Device Analyzers (`MessageAnalyzer`, `UrlAnalyzer`, `CallAnalyzer`, etc.)**:
  - **Messages & Social Engineering (`MessageAnalyzer`)**: Detects digital arrest scams, fake KYC/electricity/challan notices, OTP/PIN phishing, courier traps, impersonation, urgency manipulation, and Unicode/Indic digit normalization.
  - **URLs & Links (`UrlAnalyzer` + `UrlContentInspector`)**: Checks IP-literal hosts, localhost/private-network targets, `http://` cleartext, IDN/punycode & host-only non-ASCII homograph lookalikes, typosquatted Indian banks/UPI/gov portals, URL shorteners, tracking/secret query parameters, APK download traps, and non-HTTPS schemes. Automatic live HTTP webpage inspection is disabled (`LIVE_URL_INSPECTION_ENABLED = false`) pending Phase 06 DNS-pinned/per-hop SSRF networking, while `UrlContentInspector.validateUrlTarget` continues blocking loopback/RFC1918/metadata/userinfo targets offline.
  - **Phone Numbers & Calls (`CallAnalyzer`)**: Flags call-forwarding USSD dial traps (`*401*`, `*21*`), digital arrest impersonation, international VoIP prefixes pretending to be Indian authorities, and toll-free/IVR spoofing.
  - **UPI & Payment Requests (`PaymentAnalyzer`)**: Parses `upi://pay` URIs, distinguishes **Pay** vs. **Collect** intent, checks amount/merchant VPA (`pn`, `pa`, `am`, `mode`, `mc`), and warns that UPI PIN is **only** for sending money, never receiving.
  - **Email Security (`EmailAnalyzer`)**: Parses user-pasted raw headers for SPF, DKIM, and DMARC status (explicitly noting pasted headers are unverified text without live DNS lookups), `Reply-To` / `Return-Path` mismatches, and attachment traps.
  - **QR Code Inspection (`QrAnalyzer` + `QrScannerScreen`)**: Decodes live CameraX camera frames or Photo Picker images with ML Kit Barcode Scanning **without automatically opening URLs or UPI apps**.
  - **Installed App & APK Inspection (`ApkAnalyzer` + `ApkInspectorScreen`)**: Inspects installed packages and `content://` picked `.apk` streams (validating ZIP `PK\x03\x04` headers, enforcing a 150 MB size cap, and purging temporary cache artifacts) via `PackageManager`.
  - **Screenshot OCR (`OcrAndImageHelper`)**: Runs on-device ML Kit Text Recognition & QR scanning in parallel on bounded `RGB_565` (`1280px`) Photo Picker `content://` bitmaps, flags and masks exposed API keys/PEM private keys/OTPs before storage or external AI calls, and cleans up ML Kit recognizers explicitly.
  - **Identity & Breach Guidance (`IdentityAnalyzer` + `IdentitySafetyScreen`)**: Evaluates exposure context and guides password hygiene, 2FA, SIM-lock, and WhatsApp/UPI/email hardening checklists.
- **Provider-Independent AI Orchestration (`ResilientAiOrchestrator`, `GeminiSafetyEngine`)**: Progressive `< 1s` deterministic result emission followed by non-blocking contextual AI refinement (`6s` primary / `3.5s` fallback budgets) with duplicate-request suppression, sliding-window rate limiting, circuit breaker, bounded retry/failover, P50/P95 numeric telemetry, **Firebase App Check** gating, explicit consent, **6-policy PII/PEM/API-key redaction (`SensitiveDataRedactor`)**, `<untrusted_input>` prompt isolation, and a reviewable masked submission modal.
- **Redesigned 8-Section Assessment Result (`AnalysisResultScreen`)**: Controlled Light/Dark accessible semantic severity hero card (Red/Orange/Green/Grey + icons + bold status), **Priority Actions**, **What You Should Avoid**, grouped **Observed vs Deterministic vs AI-Assisted vs Unverified Assumptions**, **Why It Matters**, **Verification Steps**, expandable **Evidence Provenance & Stage Timings**, manual **Retry cloud save** for failed/offline syncs, **Report incorrect assessment** feedback, and **Mask contact info in exports** toggle support.
- **Activity History (`ActivityScreen`) & Notifications (`LrNotificationHelper`)**: Live cloud-synced history with bounded transient retries, search, category/risk filters, saved/pinned toggle, expandable cards, single/bulk deletion, and redacted export; 3 notification channels with deep-link `PendingIntent` navigation, Android 13+ permission rationale, and WorkManager periodic reminder lifecycle cleanup on sign-out/deletion.

---

## Architecture

LR follows **Clean Architecture + MVVM** with unidirectional data flow:

- `core/authentication/` — `AuthRepository`, `AuthModels`, `AuthValidators`, `ContextUtils`.
- `core/firebase/` — `FirebaseProvider` (named Firestore DB + `MemoryCacheSettings` + bounded `terminateAndClearFirestoreCache`, `BuildConfig.DEBUG`-only emulator guard, error translation) & `RemoteConfigHelper` (Spark feature gating + security-override immunity).
- `core/security/` — `AppCheckHelper`, `CryptoManager` (fail-closed Android Keystore AES-256-GCM retained strictly for legacy local DB inspection), `InputSanitizer`, `SensitiveDataRedactor`.
- `core/navigation/` — `@Serializable` routes (`LrRoutes`) and UID-isolated root shell (`LrAppRoot` with `key(uid)`).
- `core/design/` & `core/localization/` — Monochromatic components (`LrComponents`) and trilingual string tables (`LocalizedStrings`).
- `data/model/` — Cloud schema models (`CloudModels`: `CloudUserProfile`, `CloudUserPreferences`, `CloudAnalysisRecord`, `CloudTrustedContact`, `CloudConsentRecord`, `CloudIncidentReport`, `CloudNotificationRecord`).
- `data/remote/` — `CloudUserRepository` (with `ProfileFetchResult`, atomic onboarding `WriteBatch`, explicit batch write guards), `ProfilePhotoManager` (RAM-only cache + fail-closed Spark guard on Cloud Storage).
- `data/local/` — `DevicePreferencesRepository` (strictly non-user `themeMode` & `language` DataStore); legacy `LrDatabase` / `UserPreferencesRepository` retained solely for explicit one-time migration/deletion via `LegacyRoomMigrationManager` (with `closeAndResetInstance()`).
- `data/repository/` — `CloudSyncPreparation`, `LegacyRoomMigrationManager`, `LrRepository` (legacy migration read/wipe only).
- `domain/` — Pure Kotlin models (`LrModels`) and deterministic + AI analyzers (`domain/analysis/*`).
- `features/` — Compose feature screens (`authentication`, `onboarding`, `home`, `analyze`, `qrcode`, `applications`, `activity`, `safety`, `identity`, `reporting`, `trustedcontacts`, `profile`, `account`, `settings`) and `LrMainViewModel`.

---

## Technology Stack

- **Language**: Kotlin
- **UI**: Jetpack Compose + Material 3 (Adaptive `NavigationBar` / `NavigationRail`, strict monochrome palette, bundled `Inter` typography)
- **Navigation**: Jetpack Navigation Compose (`@Serializable` type-safe routes) + `BackHandler` sub-flow navigation
- **Auth & Identity**: Firebase Authentication (Google Sign-In + Email/Password; Phone OTP debug-emulator-only) + Jetpack Credential Manager (`androidx.credentials`, `googleid`)
- **Cloud Backend**:
  - Cloud Firestore (named Enterprise DB `ai-studio-android-lr-817b442a-fef0-47ef-acc1-e9dc0bd794ad`, `MemoryCacheSettings`, zero-trust `firestore.rules`, `firestore.indexes.json`)
  - Firebase AI Logic (`com.google.firebase:firebase-ai`) + Firebase App Check (`RecaptchaAppCheckProviderFactory` in release / `DebugAppCheckProviderFactory` in debug)
  - Cloud Storage (`storage.rules`) & Cloud Functions (`functions/src/index.ts`) remain **disabled/deferred** under the strict zero-cost Spark policy.
- **Local Shell Settings**: DataStore Preferences (`lr_device_only_preferences` storing only `themeMode` & `language`)
- **On-Device ML / Camera**: CameraX, ML Kit Barcode Scanning, ML Kit Text Recognition, Android Photo Picker (`PickVisualMedia`)
- **Network & Backup Hardening**: `network_security_config.xml` (`cleartextTrafficPermitted="false"`), `android:allowBackup="false"` with explicit `backup_rules.xml` & `data_extraction_rules.xml` exclusions
- **Testing**: JUnit 4, Kotlin Coroutines Test, Robolectric 4.16.1, Jetpack Compose UI Test, Firebase Rules Unit Testing (`firestore.test.js`)

---

## Project Structure

```text
app/
├── google-services.json                   # Provisioned Firebase project config (gen-lang-client-0489032990)
├── build.gradle.kts                       # Module dependencies & build setup
└── src/
    ├── main/
    │   ├── AndroidManifest.xml            # Least-privilege permissions, backup & network config
    │   ├── res/                           # Adaptive monochrome icon, Inter font, xml rules, firebase_applet_config.xml
    │   └── java/com/example/
    │       ├── MainActivity.kt
    │       ├── core/                      # authentication, firebase, security, navigation, design, localization, common
    │       ├── data/                      # model (CloudModels), remote, local, repository
    │       ├── domain/                    # model & deterministic/Gemini analyzers
    │       ├── features/                  # Compose UI screens & LrMainViewModel
    │       └── ui/theme/                  # Monochrome light/dark theme & Inter type
    └── test/java/com/example/
        ├── TestCryptoEngine.kt            # Test-only JVM crypto engine (excluded from release APK)
        ├── SecurityHardeningTest.kt       # 16 SEC-01..SEC-12 & Workstream Zero regression tests
        ├── AnalysisEnginesTest.kt         # 12 deterministic analyzer unit tests
        ├── LrDatabaseAndRepositoryTest.kt # 6 Room migration, fail-closed crypto & legacy cleanup tests
        ├── Cycle02AuthAndCloudTest.kt     # 9 Cycle 02 validators, cloud schema, RAM avatar, legacy migration & 17006 error tests
        ├── Phase02InfrastructureTest.kt   # 5 Remote Config Spark safety, named DB, emulator guard & auth readiness tests
        ├── Phase03AuthAndSecurityTest.kt  # 8 LR-SEC-001..LR-SEC-012 Phase 03 auth, session, age, quarantine & deletion tests
        ├── Phase04CloudSyncTest.kt        # 9 Phase 04 sync priority, FieldValue.delete() maps, pagination, opt-in & CRUD tests
        ├── Phase04Phase05CorrectiveTest.kt # 5 Phase 04/05 corrective AI consent, notification privacy, PII-free route & deletion tests
        ├── Phase05CloseoutAndUiTest.kt    # 9 Phase 05 cache teardown, resolveSnapshotBanner, toUpdateMap, UI/UX & deferred verification tests
        ├── LrComposeUiTest.kt             # 5 Auth, Confirm Password, Recovery, 6-step Onboarding, Dark Home, Profile -> AccountDeletion UI tests
        ├── EnhancementAndReliabilityTest.kt # 13 Volatile draft/cleanup, AI orchestrator failover/circuit/rate-limit, disabled HTTP SSRF check, P50/P95 benchmarks, Notifications, Nav & w320dp/w411dp UI tests
        ├── ExampleRobolectricTest.kt      # Context & resource sanity check
        └── ExampleUnitTest.kt
docs/                                      # Architecture, security, Firebase, auth, cloud sync, manual test guide & phase reports
firebase.json / firebase-blueprint.json / firestore.rules / firestore.indexes.json / storage.rules / firestore.test.js
README.md
SECURITY.md
```

---

## Setup & Build Instructions

1. **Prerequisites**: JDK 17+ (Java 11 bytecode target), Android SDK API 36, Node.js 20+ (for Firestore rules emulator tests).
2. **Build Debug APK & Run Android Lint**:
   ```bash
   ./gradlew :app:assembleDebug :app:lintDebug --console=plain
   ```
3. **Firebase Provisioning & Rules Deployment**:
   - `app/google-services.json` and `app/src/main/res/values/firebase_applet_config.xml` configure project `gen-lang-client-0489032990`, Firestore DB `ai-studio-android-lr-817b442a-fef0-47ef-acc1-e9dc0bd794ad`, Google Sign-In OAuth (`default_web_client_id`), and reCAPTCHA App Check (`recaptcha_site_key`).
   - `firestore.rules` is deployed live to database `ai-studio-android-lr-817b442a-fef0-47ef-acc1-e9dc0bd794ad`.
   - **Firebase Console Activation Checklist** (no-cost Spark steps — see `docs/AUTHENTICATION_MANUAL_TEST_GUIDE.md`):
     1. Enable **Email/Password** under *Firebase Console > Authentication > Sign-in method* (Google Sign-In is pre-provisioned).
     2. Confirm billing remains on **Spark (no-cost)** — Cloud Storage avatar uploads, Cloud Functions, and live SMS OTP stay disabled.
     3. Register debug App Check tokens in Firebase Console (or pass `-e FIREBASE_APPCHECK_DEBUG_TOKEN <UUID>` in debug builds).
4. **Testing & Build Verification**:
   ```bash
   ./gradlew :app:testDebugUnitTest :app:assembleDebug :app:lintDebug --console=plain
   firebase emulators:exec --only firestore --project demo-no-project "FIRESTORE_EMULATOR_HOST='127.0.0.1:8085' node --test firestore.test.js"
   ```
   *(Current verified status: **99/99 Android unit, Robolectric, benchmark & Compose UI tests passed**, **31/31 Firestore emulator rules tests passed**, **BUILD SUCCESSFUL**, **0 Lint errors**.)*

---

## Known Limitations

- **Zero-Cost Spark Boundaries & Deferred Services**: LR operates strictly without Cloud Billing or Blaze upgrades. Cloud Storage avatar uploads (`profile_photo_upload_enabled = false`), Cloud Functions deletion (`cloud_functions_deletion_enabled = false`), and live Phone SMS OTP (`phone_otp_live_sms_enabled = false`) remain disabled; LR renders monochrome initials avatars, executes verified client recursive Firestore + Auth deletion, and gates Phone OTP strictly to `BuildConfig.DEBUG && FirebaseProvider.isAuthEmulatorConfigured()`.
- **Console Activation & Interactive Device Testing**: Google Sign-In, Firebase AI Logic, App Check, Remote Config defaults, and hardened `firestore.rules` are provisioned and deployed. Enabling **Email/Password** in Firebase Console and testing interactive sign-in / onboarding / deletion on a real device or streaming emulator must be verified manually (see `docs/AUTHENTICATION_MANUAL_TEST_GUIDE.md`).
- **Android OS Sandbox**: LR never silently reads SMS, call logs, or background app traffic (least-privilege Google Play compliance). Users inspect content voluntarily or via Android's **Share** sheet.
- **Unverified Pasted Email Headers & External Threat Feeds**: `EmailAnalyzer` parses user-pasted headers offline without live DNS lookups; external live reputation lookups remain disabled (`threat_intel_enabled = false`).
- **Offline Cloud Access**: Firestore is configured with `MemoryCacheSettings` (disk persistence intentionally disabled) so sensitive user data never lingers in SQLite caches; deterministic fraud analyzers continue working offline inside an active signed-in session, while cross-device cloud sync requires network connectivity.
