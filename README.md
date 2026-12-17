# LR — Life & Resilience

> **Check before you trust.**

LR (Life & Resilience) is a native Android Kotlin & Jetpack Compose digital safety companion built for everyday people, families, students, senior citizens, and Tier-2/3 & rural users across India. It pairs a strict high-contrast **black-and-white monochromatic design** with **fail-closed security**, **authenticated Firebase cloud synchronization**, and **on-device deterministic fraud inspection** across messages, links, phone numbers, UPI/payment prompts, QR codes, email headers, installed apps/APKs, screenshots, and account-safety risks.

---

## Features

- **Multi-Provider Firebase Authentication (`AuthRepository`, `AuthScreens`)**:
  - **Google Sign-In** (primary provisioned) via Jetpack **Credential Manager** (`GetSignInWithGoogleOption` / `GetGoogleIdOption`).
  - **Email & Password** registration, sign-in, password reset, and `email_verified` rule enforcement.
  - **Microsoft OAuth (`microsoft.com`)** & **Email-Link Passwordless (`ActionCodeSettings`, zero Dynamic Links)** readiness prepared on client (requires Firebase Console activation).
  - **Mobile Number (SMS OTP)** flow prepared with E.164 normalization (`+91` default) and cooldown timer (live SMS delivery deferred under LR-P02 zero-cost Spark policy).
  - Account **linking/unlinking**, **recent-login reauthentication**, **secure sign-out**, and **zero mandatory MFA**.
- **6-Step Personalized Onboarding (`PersonalizedOnboardingScreen`)**:
  - Captures First & Last Name, `13+` age eligibility confirmation, Country / State / City, preferred language (`en`, `te`, `hi`), profession, optional discovery source, optional EXIF-stripped profile photo, mandatory Privacy Acknowledgement, and optional Gemini AI consent, persisted strictly to `users/{uid}` in Firestore.
- **Profile, Avatar & Account Lifecycle (`ProfileAndAvatarScreens`, `AccountLifecycleScreens`)**:
  - View/edit profile details, upload or remove profile photos (`users/{uid}/profile/avatar.jpg`, square cropped <= 512 px, EXIF-stripped in RAM, **zero disk image cache**), manage linked providers, and execute permanent `DELETE`-confirmed **End-to-End Account Deletion** (Auth + Firestore + Cloud Storage + memory caches via Cloud Function callable `deleteUserAccountData` with verified client fallback).
- **Cloud-First UID-Isolated Storage (`CloudUserRepository`, `FirebaseProvider`)**:
  - Every authenticated user's profile, preferences, complete sanitized analyses, trusted contacts, safety checklists, consent logs, cybercrime incident drafts, and notifications live strictly under `users/{uid}/...` in named Firestore database `ai-studio-android-lr-817b442a-fef0-47ef-acc1-e9dc0bd794ad`.
  - Configured with **`MemoryCacheSettings`** (persistent disk SQLite cache disabled) so account data never lingers on device storage across logout or user switching (`key(uid)` + monotonic `sessionGeneration`).
  - Non-user device shell settings (`themeMode`, `language`) use `DevicePreferencesRepository` solely for pre-auth shell appearance.
- **Explicit-Consent Legacy Room Migration (`LegacyRoomMigrationManager`)**:
  - For pre-cloud upgrades where `lr_safety_database.db` exists on disk, prompts the authenticated user to explicitly confirm uploading legacy records to their own `users/{uid}` cloud space (followed by local DB wipe) or deleting legacy local data without uploading. Never runs silently on startup.
- **Universal Analyze Hub (`AnalyzeScreen`)**: Auto-detects content type (Message, URL, Phone, UPI/Payment, Email, QR Payload) and routes to dedicated deterministic analyzers, plus direct entry points for **QR Scanner**, **App/APK Inspector**, **Screenshot OCR**, and **Account Check**.
- **Deterministic On-Device Analyzers**:
  - **Messages & Social Engineering (`MessageAnalyzer`)**: Detects digital arrest scams, fake KYC/electricity/challan notices, OTP/PIN phishing, courier traps, impersonation, urgency manipulation, and Unicode/Indic digit normalization.
  - **URLs & Links (`UrlAnalyzer`)**: Checks IP-literal hosts, localhost/private-network targets, `http://` cleartext, IDN/punycode & host-only non-ASCII homograph lookalikes, typosquatted Indian banks/UPI/gov portals, URL shorteners, tracking/secret query parameters, APK download traps, and non-HTTPS schemes.
  - **Phone Numbers & Calls (`CallAnalyzer`)**: Flags call-forwarding USSD dial traps (`*401*`, `*21*`), digital arrest impersonation, international VoIP prefixes pretending to be Indian authorities, and toll-free/IVR spoofing.
  - **UPI & Payment Requests (`PaymentAnalyzer`)**: Parses `upi://pay` URIs, distinguishes **Pay** vs. **Collect** intent, checks amount/merchant VPA (`pn`, `pa`, `am`, `mode`, `mc`), and warns that UPI PIN is **only** for sending money, never receiving.
  - **Email Security (`EmailAnalyzer`)**: Parses user-pasted raw headers for SPF, DKIM, and DMARC status (explicitly noting pasted headers are unverified text without live DNS lookups), `Reply-To` / `Return-Path` mismatches, and attachment traps.
  - **QR Code Inspection (`QrAnalyzer` + `QrScannerScreen`)**: Decodes live CameraX camera frames or Photo Picker images with ML Kit Barcode Scanning **without automatically opening URLs or UPI apps**.
  - **Installed App & APK Inspection (`ApkAnalyzer` + `ApkInspectorScreen`)**: Inspects installed packages and `content://` picked `.apk` streams (validating ZIP `PK\x03\x04` headers, enforcing a 150 MB size cap, and purging temporary cache artifacts) via `PackageManager`.
  - **Screenshot OCR (`OcrAndImageHelper`)**: Runs on-device ML Kit Text Recognition on Photo Picker `content://` images with bounded bitmap dimensions (`12,000 px` / `50M` pixels) and routes extracted text into the universal analysis pipeline.
  - **Identity & Breach Guidance (`IdentityAnalyzer` + `IdentitySafetyScreen`)**: Evaluates exposure context and guides password hygiene, 2FA, SIM-lock, and WhatsApp/UPI/email hardening checklists.
- **Optional Cloud AI Enhancement (`GeminiSafetyEngine`)**: Uses **Firebase AI Logic (`Firebase.ai`)** (`gemini-4-hydrogen` primary, `gemini-3.5-flash-lite` fallback) gated by **Firebase App Check**, explicit consent, network/local-only checks, **6-policy PII redaction (`SensitiveDataRedactor`)**, `<untrusted_input>` prompt isolation, and a **reviewable masked submission modal** whenever sensitive items are detected.
- **Activity History (`ActivityScreen`)**: Live cloud-synced history with search, category/risk filters, saved/pinned toggle, expandable cards, single/bulk deletion, and redacted JSON export.
- **Safety Center, Reporting & Trusted Contacts**: Emergency playbooks with Android Text-to-Speech, **1930** / `cybercrime.gov.in` / `sancharsaathi.gov.in` guided reporting (available pre-auth as emergency helpline and cloud-synced draft tracking post-auth), and cloud-scoped Trusted Contacts.
- **Trilingual Localization (`LocalizedStrings`) & Attack Lab (`AttackLabScreen`)**: Instant switching across **English**, **Telugu (`తెలుగు`)**, and **Hindi (`हिन्दी`)**, plus synthetic scam demonstration payloads.

---

## Architecture

LR follows **Clean Architecture + MVVM** with unidirectional data flow:

- `core/authentication/` — `AuthRepository`, `AuthModels`, `AuthValidators`, `ContextUtils`.
- `core/firebase/` — `FirebaseProvider` (named Firestore DB + `MemoryCacheSettings`, `BuildConfig.DEBUG`-only emulator guard, error translation) & `RemoteConfigHelper` (Spark feature gating + security-override immunity).
- `core/security/` — `AppCheckHelper`, `CryptoManager` (fail-closed Android Keystore AES-256-GCM retained strictly for legacy local DB inspection), `InputSanitizer`, `SensitiveDataRedactor`.
- `core/navigation/` — `@Serializable` routes (`LrRoutes`) and UID-isolated root shell (`LrAppRoot` with `key(uid)`).
- `core/design/` & `core/localization/` — Monochromatic components (`LrComponents`) and trilingual string tables (`LocalizedStrings`).
- `data/model/` — Cloud schema models (`CloudModels`: `CloudUserProfile`, `CloudUserPreferences`, `CloudAnalysisRecord`, `CloudTrustedContact`, `CloudConsentRecord`, `CloudIncidentReport`, `CloudNotificationRecord`).
- `data/remote/` — `CloudUserRepository`, `ProfilePhotoManager` (RAM-only avatar cache + EXIF-stripped JPEG compression).
- `data/local/` — `DevicePreferencesRepository` (strictly non-user `themeMode` & `language` DataStore); legacy `LrDatabase` / `UserPreferencesRepository` retained solely for explicit one-time migration/deletion via `LegacyRoomMigrationManager`.
- `data/repository/` — `CloudSyncPreparation`, `LegacyRoomMigrationManager`, `LrRepository` (legacy migration read/wipe only).
- `domain/` — Pure Kotlin models (`LrModels`) and deterministic + AI analyzers (`domain/analysis/*`).
- `features/` — Compose feature screens (`authentication`, `onboarding`, `home`, `analyze`, `qrcode`, `applications`, `activity`, `safety`, `identity`, `reporting`, `trustedcontacts`, `profile`, `account`, `settings`) and `LrMainViewModel`.

---

## Technology Stack

- **Language**: Kotlin
- **UI**: Jetpack Compose + Material 3 (Adaptive `NavigationBar` / `NavigationRail`, strict monochrome palette, bundled `Inter` typography)
- **Navigation**: Jetpack Navigation Compose (`@Serializable` type-safe routes) + `BackHandler` sub-flow navigation
- **Auth & Identity**: Firebase Authentication + Jetpack Credential Manager (`androidx.credentials`, `googleid`)
- **Cloud Backend**:
  - Cloud Firestore (named Enterprise DB `ai-studio-android-lr-817b442a-fef0-47ef-acc1-e9dc0bd794ad`, `MemoryCacheSettings`, zero-trust `firestore.rules`, `firestore.indexes.json`)
  - Cloud Storage for Firebase (`storage.rules`, per-UID JPEG/PNG/WebP <= 2 MB avatars)
  - Firebase Cloud Functions v2 (`functions/src/index.ts` — `deleteUserAccountData` callable)
  - Firebase AI Logic (`com.google.firebase:firebase-ai`) + Firebase App Check (`RecaptchaAppCheckProviderFactory` in release / `DebugAppCheckProviderFactory` in debug)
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
        ├── LrComposeUiTest.kt             # 4 Auth, 6-step Onboarding, Dark Home, Profile -> AccountDeletion UI tests
        ├── ExampleRobolectricTest.kt      # Context & resource sanity check
        └── ExampleUnitTest.kt
docs/                                      # Architecture, security, Firebase, auth, cloud sync & phase reports
firebase.json / firebase-blueprint.json / firestore.rules / firestore.indexes.json / storage.rules / firestore.test.js
functions/src/index.ts                     # Privileged Cloud Function for complete user account deletion
README.md
SECURITY.md
```

---

## Setup & Build Instructions

1. **Prerequisites**: JDK 17+ (Java 11 bytecode target), Android SDK API 36, Node.js 20+ (for Firestore rules emulator tests and Cloud Functions).
2. **Build Debug APK**:
   ```bash
   ./gradlew :app:assembleDebug --console=plain
   ```
3. **Firebase Provisioning & Rules Deployment**:
   - `app/google-services.json` and `app/src/main/res/values/firebase_applet_config.xml` configure project `gen-lang-client-0489032990`, Firestore DB `ai-studio-android-lr-817b442a-fef0-47ef-acc1-e9dc0bd794ad`, Google Sign-In OAuth (`default_web_client_id`), and reCAPTCHA App Check (`recaptcha_site_key`).
   - `firestore.rules` is deployed live to database `ai-studio-android-lr-817b442a-fef0-47ef-acc1-e9dc0bd794ad`.
   - **Firebase Console Activation Checklist** (manual Console steps for optional/Blaze services):
     1. Enable **Email/Password** and **Phone** providers under *Firebase Console > Authentication > Sign-in method* (Google Sign-In is pre-provisioned).
     2. Initialize **Cloud Storage** and publish `storage.rules` if using profile avatar uploads.
     3. Upgrade to the **Blaze plan** and run `firebase deploy --only functions` inside `functions/` to deploy `deleteUserAccountData` (client-side recursive Firestore + Storage + Auth wipe fallback operates cleanly until deployed).
     4. Register debug App Check tokens in Firebase Console (or pass `-e FIREBASE_APPCHECK_DEBUG_TOKEN <UUID>` in debug builds).
4. **Testing & Build Verification**:
   ```bash
   ./gradlew :app:testDebugUnitTest :app:assembleDebug --console=plain
   FIRESTORE_EMULATOR_HOST="127.0.0.1:8085" node --test firestore.test.js
   ```
   *(Current verified status: **54/54 Android unit, Robolectric & Compose UI tests passed**, **20/20 Firestore emulator rules tests passed**.)*

---

## Known Limitations

- **Zero-Cost Spark Boundaries & Deferred Services**: Under `LR-P02`, LR operates strictly without Cloud Billing or Blaze upgrades. Cloud Storage avatar upload, Cloud Functions account-deletion callable, and live Phone SMS OTP delivery are gated off (`false` by default via `RemoteConfigHelper`); LR automatically uses crisp initials avatars and verified client-side recursive Firestore + Auth deletion.
- **Firebase Console Providers**: Google Sign-In, Firebase AI Logic, App Check, Remote Config defaults, and hardened `firestore.rules` are provisioned and deployed; Email/Password, Microsoft (`microsoft.com`), and Email-Link require Firebase Console activation. If an unactivated provider is chosen, LR surfaces a clear diagnostic message without fabricating success.
- **Android OS Sandbox**: LR never silently reads SMS, call logs, or background app traffic (least-privilege Google Play compliance). Users inspect content voluntarily or via Android's **Share** sheet.
- **Unverified Pasted Email Headers & External Threat Feeds**: `EmailAnalyzer` parses user-pasted headers offline without live DNS lookups; external live reputation lookups remain disabled (`threat_intel_enabled = false`).
- **Offline Cloud Access**: Firestore is configured with `MemoryCacheSettings` (disk persistence intentionally disabled) so sensitive user data never lingers in SQLite caches; deterministic fraud analyzers continue working offline inside an active signed-in session, while cross-device cloud sync requires network connectivity.
