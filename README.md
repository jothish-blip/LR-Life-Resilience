# LR — Life & Resilience

> **Check before you trust.**

LR (Life & Resilience) is a native Android Kotlin & Jetpack Compose digital safety companion built for everyday people, families, students, senior citizens, and Tier-2/3 & rural users across India. It applies a strict high-contrast **black-and-white monochromatic design** and a **local-first, privacy-first, fail-closed security architecture** to inspect suspicious messages, links, phone numbers, UPI/payment prompts, QR codes, email headers, installed apps/APKs, screenshots, and account-safety risks.

---

## Features

- **Universal Analyze Hub (`AnalyzeScreen`)**: Auto-detects content type (Message, URL, Phone, UPI/Payment, Email, QR Payload) and routes to dedicated deterministic analyzers, plus direct entry points for **QR Scanner**, **App/APK Inspector**, **Screenshot OCR**, and **Account Check**.
- **Deterministic Offline-First Analyzers**:
  - **Messages & Social Engineering (`MessageAnalyzer`)**: Detects digital arrest scams, fake KYC/electricity/challan notices, OTP/PIN phishing, courier traps, impersonation, urgency manipulation, and Unicode/Indic digit normalization.
  - **URLs & Links (`UrlAnalyzer`)**: Checks IP-literal hosts, localhost/private-network targets, `http://` cleartext, IDN/punycode & host-only non-ASCII homograph lookalikes, typosquatted Indian banks/UPI/gov portals, URL shorteners, tracking/secret query parameters, APK download traps, and non-HTTPS schemes.
  - **Phone Numbers & Calls (`CallAnalyzer`)**: Flags call-forwarding USSD dial traps (`*401*`, `*21*`), digital arrest impersonation, international VoIP prefixes pretending to be Indian authorities, and toll-free/IVR spoofing.
  - **UPI & Payment Requests (`PaymentAnalyzer`)**: Parses `upi://pay` URIs, distinguishes **Pay** vs. **Collect** intent, checks amount/merchant VPA (`pn`, `pa`, `am`, `mode`, `mc`), and warns that UPI PIN is **only** for sending money, never receiving.
  - **Email Security (`EmailAnalyzer`)**: Parses user-pasted raw headers for SPF, DKIM, and DMARC status (honestly clarifying that pasted headers are unverified text without live DNS lookups), `Reply-To` / `Return-Path` mismatches, and attachment traps.
  - **QR Code Inspection (`QrAnalyzer` + `QrScannerScreen`)**: Decodes live CameraX camera frames or Photo Picker images with ML Kit Barcode Scanning **without automatically opening URLs or UPI apps**.
  - **Installed App & APK Inspection (`ApkAnalyzer` + `ApkInspectorScreen`)**: Inspects installed packages and `content://` picked `.apk` streams (validating ZIP `PK\x03\x04` headers, enforcing a 150 MB size cap, and purging temporary cache artifacts) via `PackageManager` for installer source, dangerous permission combinations, and metadata signals.
  - **Screenshot OCR (`OcrAndImageHelper`)**: Runs on-device ML Kit Text Recognition on Photo Picker `content://` images with bounded bitmap dimensions and routes extracted text into the universal analysis pipeline.
  - **Identity & Breach Guidance (`IdentityAnalyzer` + `IdentitySafetyScreen`)**: Evaluates exposure context and guides password hygiene, 2FA, SIM-lock, and WhatsApp/UPI/email hardening checklists.
- **Optional Cloud AI Enhancement (`GeminiSafetyEngine`)**: Uses **Firebase AI Logic (`Firebase.ai`)** (`gemini-4-hydrogen` primary, `gemini-3.5-flash-lite` fallback) gated by **Firebase App Check**, explicit consent, network/strict-offline checks, **6-policy PII redaction (`SensitiveDataRedactor`)**, `<untrusted_input>` prompt isolation, and a **reviewable masked submission modal** whenever sensitive items are detected.
- **Hardened Local Storage (`LrDatabase` v2 + `CryptoManager`)**: Room-backed persistent history (`MIGRATION_1_2`) with pre-persistence result sanitization, **AES-256-GCM (`AndroidKeyStore`)** at-rest encryption for trusted contacts, extracted artifacts, and technical details, plus fail-closed error handling (no silent plaintext fallback).
- **Activity History (`ActivityScreen`)**: Search, category/risk filters, expandable cards, single/bulk deletion, and redacted JSON export.
- **Safety Center & Playbooks (`SafetyCenterScreen`)**: Actionable personal safety guidance, India scam encyclopedia, step-by-step emergency response playbooks with Android Text-to-Speech (TTS) playback.
- **India Cybercrime Reporting (`CybercrimeReportingScreen`)**: Guided reporting for **1930** National Cybercrime Helpline, `cybercrime.gov.in`, and `sancharsaathi.gov.in` (Chakshu / CEIR) with printable/shareable redacted incident note templates.
- **Trusted Contacts (`TrustedContactsScreen`)**: Locally encrypted using **AndroidKeyStore AES-256-GCM**, with controlled migration/cleanup for any legacy unencrypted records.
- **Trilingual Localization (`LocalizedStrings`)**: Instant switching across **English**, **Telugu (`తెలుగు`)**, and **Hindi (`हिन्दी`)**.
- **LR Attack Laboratory (`AttackLabScreen`)**: Built-in synthetic scam payloads for demonstrating and testing detection logic offline or with AI assist.

---

## Architecture

LR follows **Clean Architecture + MVVM** with unidirectional data flow:

- `core/` — Theme components (`LrComponents`), localization (`LocalizedStrings`), navigation (`LrRoutes`, `LrAppRoot`), security (`AppCheckHelper`, `CryptoManager`, `InputSanitizer`, `SensitiveDataRedactor`), platform helpers (`PlatformHelpers`, `NotificationHelper`).
- `data/` — Room database (`LrDatabase` v2, `LrDaos`, `LrEntities`), Phase 02 sync boundary (`CloudSyncPreparation`), DataStore preferences (`UserPreferencesRepository`), and `LrRepository`.
- `domain/` — Pure Kotlin domain models (`LrModels`) and deterministic + AI analyzers (`domain/analysis/*`).
- `features/` — Compose feature screens (`onboarding`, `home`, `analyze`, `qrcode`, `applications`, `activity`, `safety`, `identity`, `reporting`, `trustedcontacts`, `settings`) and `LrMainViewModel`.
- `ui/theme/` — Strict monochromatic Material 3 light & dark palettes (`Color.kt`, `Type.kt`, `Theme.kt`) using local bundled `Inter` typography.

---

## Technology Stack

- **Language**: Kotlin
- **UI**: Jetpack Compose + Material 3 (Adaptive `NavigationBar` / `NavigationRail`, strict monochrome palette)
- **Navigation**: Jetpack Navigation Compose (`@Serializable` type-safe routes)
- **Persistence & Crypto**: Room (`2.7.0`, DB v2 with `MIGRATION_1_2`) + DataStore Preferences + `AndroidKeyStore` AES-256-GCM (fail-closed)
- **On-Device ML / Camera**: CameraX, ML Kit Barcode Scanning, ML Kit Text Recognition, Android Photo Picker (`PickVisualMedia`)
- **Cloud AI**: Firebase AI Logic (`com.google.firebase:firebase-ai`) + Firebase App Check (`RecaptchaAppCheckProviderFactory` in release / `DebugAppCheckProviderFactory` in debug)
- **Network & Backup Hardening**: `network_security_config.xml` (`cleartextTrafficPermitted="false"`), `android:allowBackup="false"` with explicit `backup_rules.xml` & `data_extraction_rules.xml` exclusions
- **Localization**: Custom instant trilingual string table (`en`, `te`, `hi`)
- **Testing**: JUnit 4, Kotlin Coroutines Test, Robolectric 4.16.1, Jetpack Compose UI Test

---

## Project Structure

```text
app/
├── google-services.json                   # Provisioned Firebase project config
├── build.gradle.kts                       # Module dependencies & build setup
└── src/
    ├── main/
    │   ├── AndroidManifest.xml            # Least-privilege permissions, backup & network config
    │   ├── res/                           # Adaptive monochrome icon, Inter font, xml rules, strings
    │   └── java/com/example/
    │       ├── MainActivity.kt
    │       ├── core/                      # Design, localization, navigation, security, helpers
    │       ├── data/                      # Room DB (v2), DAOs, DataStore, Repository, CloudSyncPrep
    │       ├── domain/                    # Models & deterministic/Gemini analyzers
    │       ├── features/                  # Compose UI screens & ViewModel
    │       └── ui/theme/                  # Monochrome light/dark theme & Inter type
    └── test/java/com/example/
        ├── TestCryptoEngine.kt            # Test-only JVM crypto engine (excluded from release APK)
        ├── SecurityHardeningTest.kt       # SEC-01..SEC-09 security regression tests
        ├── AnalysisEnginesTest.kt         # Deterministic analyzer unit tests
        ├── LrDatabaseAndRepositoryTest.kt # Room v1->v2, crypto fail-closed, legacy migration tests
        ├── LrComposeUiTest.kt             # Onboarding & Home Compose UI tests
        ├── ExampleRobolectricTest.kt      # Context & resource sanity check
        └── ExampleUnitTest.kt
docs/                                      # Architecture, security, threat model, phase reports
README.md
SECURITY.md
```

---

## Setup & Build Instructions

1. **Prerequisites**: JDK 17+ (compiling Java 11 bytecode target), Android SDK API 36.
2. **Build Debug APK**:
   ```bash
   ./gradlew :app:assembleDebug
   ```
3. **Firebase & AI Configuration**:
   - Firebase AI Logic is wired via `app/google-services.json` and `app/src/main/res/values/firebase_applet_config.xml`.
   - **No hardcoded API keys or `.env` `GEMINI_API_KEY`** are used; Gemini calls authenticate through Firebase App Check (`AppCheckHelper.kt`).
   - Release builds require `recaptcha_site_key` in `firebase_applet_config.xml` (`RecaptchaAppCheckProviderFactory`); otherwise external AI calls are blocked by policy.
   - For debug App Check testing, ensure the debug App Check token is registered in the Firebase Console, or pass `-e FIREBASE_APPCHECK_DEBUG_TOKEN <UUID>` via debug launch `Intent`.
4. **Testing & Lint Verification**:
   ```bash
   ./gradlew :app:testDebugUnitTest :app:lintDebug --console=plain
   ```
   *(Current verified baseline: **35/35 unit & Robolectric tests passed**, **0 Lint errors**. When running offline with a local Robolectric SDK jar cached under `~/.m2/repository` or `/home/appuser/.m2/repository`, `app/build.gradle.kts` automatically configures `robolectric.offline=true` and `robolectric.dependency.dir`.)*

---

## Application Screenshots

Static mockup screenshots are not bundled in this repository; UI layout and monochrome theme consistency are verified via `LrComposeUiTest` and Android Compose previews.

---

## Known Limitations

- **Android OS Sandbox**: LR cannot intercept banking apps, read incoming SMS/WhatsApp messages silently in the background, or block live phone calls without special telecom/default-SMS roles (intentionally omitted for least-privilege Google Play compliance). Users inspect content voluntarily or via Android's **Share** sheet.
- **External Threat Intelligence**: Live external URL reputation / breach lookups are intentionally disabled in Settings and deferred until a dedicated backend service is configured in a later phase; current URL and email header checks rely on deterministic local heuristics plus optional redacted Gemini contextual analysis.
- **Gemini AI Availability**: Enhanced AI analysis requires network connectivity, an authorized Firebase App Check provider (`RecaptchaAppCheckProviderFactory` on release or `DebugAppCheckProviderFactory` in debug), explicit user opt-in, and non-empty non-secret-only text after mandatory redaction.
- **Cloud Sync & Auth**: Multi-device cloud backup/sync (`CloudSyncPreparation`) is intentionally scoped for Phase 02; local Room v2 includes forward-compatible `syncStatus` and `updatedAt` columns.
