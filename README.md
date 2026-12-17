# LR — Life & Resilience

> **Check before you trust.**

LR (Life & Resilience) is a native Android Kotlin & Jetpack Compose digital safety companion built for everyday people, families, students, elderly users, and Tier-2/3 & rural users across India. It applies a strict high-contrast **black-and-white monochromatic design** and a **local-first, privacy-first architecture** to inspect suspicious messages, links, phone numbers, UPI/payment prompts, QR codes, email headers, installed apps/APKs, screenshots, and account-safety risks.

---

## Features

- **Universal Analyze Hub (`AnalyzeScreen`)**: Auto-detects content type (Message, URL, Phone, UPI/Payment, Email, QR Payload) and routes to dedicated deterministic analyzers, plus direct entry points for **QR Scanner**, **App/APK Inspector**, **Screenshot OCR**, and **Account Check**.
- **Deterministic Offline-First Analyzers**:
  - **Messages & Social Engineering (`MessageAnalyzer`)**: Detects digital arrest scams, fake KYC/electricity/challan notices, OTP/PIN phishing, courier traps, impersonation, and urgency manipulation.
  - **URLs & Links (`UrlAnalyzer`)**: Checks IP-literal hosts, punycode/IDN lookalikes, typosquatted Indian banks/UPI/gov portals, URL shorteners, tracking parameters, APK download traps, and non-HTTPS schemes.
  - **Phone Numbers & Calls (`CallAnalyzer`)**: Flags digital arrest impersonation, international VoIP prefixes pretending to be Indian authorities, toll-free/IVR spoofing, and suspicious call-forwarding prefixes.
  - **UPI & Payment Requests (`PaymentAnalyzer`)**: Parses `upi://pay` URIs, distinguishes **Pay** vs. **Collect** intent, checks amount/merchant VPA (`pn`, `pa`, `am`, `mode`, `mc`), and warns that UPI PIN is **only** for sending money, never receiving.
  - **Email Security (`EmailAnalyzer`)**: Parses raw headers for SPF, DKIM, and DMARC status (never guessing when headers are absent), `Reply-To` / `Return-Path` mismatches, and attachment traps.
  - **QR Code Inspection (`QrAnalyzer` + `QrScannerScreen`)**: Decodes live CameraX camera frames or Photo Picker images with ML Kit Barcode Scanning **without automatically opening URLs or UPI apps**.
  - **Installed App & APK Inspection (`ApkAnalyzer` + `ApkInspectorScreen`)**: Inspects installed packages and picked `.apk` files via `PackageManager` for installer source (sideload vs. Play Store), dangerous permission combinations, and signing/metadata signals.
  - **Screenshot OCR (`OcrAndImageHelper`)**: Uses on-device ML Kit Text Recognition on Photo Picker images and routes extracted text into the universal analysis pipeline.
  - **Identity & Breach Guidance (`IdentityAnalyzer` + `IdentitySafetyScreen`)**: Evaluates exposure context and guides password hygiene, 2FA, SIM-lock, and WhatsApp/UPI/email hardening checklists.
- **Optional Cloud AI Enhancement (`GeminiSafetyEngine`)**: Uses **Firebase AI Logic (`Firebase.ai`)** with **Firebase App Check** and mandatory **PII redaction (`SensitiveDataRedactor`)** + prompt-injection wrapping **only** when the user explicitly opts in and is online.
- **Activity History (`ActivityScreen`)**: Room-backed persistent history with search, category/risk filters, expandable cards, deletion, and JSON export.
- **Safety Center & Playbooks (`SafetyCenterScreen`)**: Actionable personal safety guidance, India scam encyclopedia, step-by-step emergency response playbooks with Android Text-to-Speech (TTS) playback.
- **India Cybercrime Reporting (`CybercrimeReportingScreen`)**: Guided reporting for **1930** National Cybercrime Helpline, `cybercrime.gov.in`, and `sancharsaathi.gov.in` (Chakshu / CEIR) with printable/shareable incident note templates.
- **Trusted Contacts (`TrustedContactsScreen`)**: Locally stored using **AndroidKeyStore AES-256-GCM** encryption.
- **Trilingual Localization (`LocalizedStrings`)**: Instant switching across **English**, **Telugu (`తెలుగు`)**, and **Hindi (`हिन्दी`)**.
- **LR Attack Laboratory (`AttackLabScreen`)**: Built-in synthetic scam payloads for demonstrating and testing detection logic offline or with AI assist.

---

## Architecture

LR follows **Clean Architecture + MVVM** with unidirectional data flow:

- `core/` — Theme components (`LrComponents`), localization (`LocalizedStrings`), navigation (`LrRoutes`, `LrAppRoot`), security (`AppCheckHelper`, `CryptoManager`, `InputSanitizer`, `SensitiveDataRedactor`), platform helpers (`PlatformHelpers`, `NotificationHelper`).
- `data/` — Room database (`LrDatabase`, `LrDaos`, `LrEntities`), encrypted trusted contacts, DataStore preferences (`UserPreferencesRepository`), and `LrRepository`.
- `domain/` — Pure Kotlin domain models (`LrModels`) and deterministic + AI analyzers (`domain/analysis/*`).
- `features/` — Compose feature screens (`onboarding`, `home`, `analyze`, `qrcode`, `applications`, `activity`, `safety`, `identity`, `reporting`, `trustedcontacts`, `settings`) and `LrMainViewModel`.
- `ui/theme/` — Strict monochromatic Material 3 light & dark palettes (`Color.kt`, `Type.kt`, `Theme.kt`) using local bundled `Inter` typography.

---

## Technology Stack

- **Language**: Kotlin
- **UI**: Jetpack Compose + Material 3 (Adaptive `NavigationBar` / `NavigationRail`, strict monochrome palette)
- **Navigation**: Jetpack Navigation Compose (`@Serializable` type-safe routes)
- **Persistence**: Room (`androidx.room`) + DataStore Preferences + AndroidKeyStore (`AES/GCM/NoPadding`)
- **On-Device ML / Camera**: CameraX, ML Kit Barcode Scanning, ML Kit Text Recognition, Android Photo Picker (`PickVisualMedia`)
- **Cloud AI**: Firebase AI Logic (`com.google.firebase:firebase-ai`) + Firebase App Check (Play Integrity / Debug / reCAPTCHA config)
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
    │   ├── AndroidManifest.xml            # Least-privilege permissions & Share targets
    │   ├── res/                           # Adaptive monochrome icon, Inter font, strings
    │   └── java/com/example/
    │       ├── MainActivity.kt
    │       ├── core/                      # Design, localization, navigation, security, helpers
    │       ├── data/                      # Room DB, DAOs, DataStore, Repository
    │       ├── domain/                    # Models & deterministic/Gemini analyzers
    │       ├── features/                  # Compose UI screens & ViewModel
    │       └── ui/theme/                  # Monochrome light/dark theme & Inter type
    └── test/java/com/example/
        ├── AnalysisEnginesTest.kt         # Deterministic analyzer unit tests
        ├── LrDatabaseAndRepositoryTest.kt # Room & encrypted contacts tests
        ├── LrComposeUiTest.kt             # Onboarding & Home Compose UI tests
        ├── ExampleRobolectricTest.kt      # Context & resource sanity check
        └── ExampleUnitTest.kt
docs/                                      # Architecture, security, threat model, status docs
README.md
SECURITY.md
```

---

## Setup & Build Instructions

1. **Prerequisites**: JDK 17+ (or toolchain configured for Java 11 bytecode target), Android SDK API 36.
2. **Build Debug APK**:
   ```bash
   ./gradlew :app:assembleDebug
   ```
3. **Firebase & AI Configuration**:
   - Firebase AI Logic is wired via `app/google-services.json` and `app/src/main/res/values/firebase_applet_config.xml`.
   - **No hardcoded API keys or `.env` `GEMINI_API_KEY`** are used; Gemini calls authenticate through Firebase App Check (`AppCheckHelper.kt`).
   - For local/debug App Check testing, ensure the debug App Check token printed in Logcat (`DebugAppCheckProvider`) is registered in the Firebase Console, or pass `-e app_check_debug_token <UUID>` via launch Intent.
4. **Testing Instructions**:
   ```bash
   ./gradlew :app:testDebugUnitTest --console=plain
   ```
   *(If running offline with a local Robolectric SDK jar cached under `~/.m2/repository` or `/home/appuser/.m2/repository`, `app/build.gradle.kts` automatically configures `robolectric.offline=true` and `robolectric.dependency.dir`.)*

---

## Application Screenshots

Static mockup screenshots are not bundled in this repository; UI layout and monochrome theme consistency are verified via `LrComposeUiTest` and Android Compose previews.

---

## Known Limitations

- **Android OS Sandbox**: LR cannot intercept banking apps, read incoming SMS/WhatsApp messages silently in the background, or block live phone calls without special telecom/default-SMS roles (intentionally omitted for least-privilege Google Play compliance). Users inspect content voluntarily or via Android's **Share** sheet.
- **External Threat Intelligence**: URL reputation and breach lookups currently use local deterministic heuristics plus optional Gemini contextual analysis; no external commercial URL reputation API (e.g., VirusTotal) is configured out of the box.
- **Gemini AI Availability**: Enhanced AI analysis requires network connectivity, an authorized Firebase App Check token, and explicit user opt-in in Settings.
