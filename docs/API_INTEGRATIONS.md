# API & SDK Integrations — LR (Life & Resilience)

## 1. Firebase AI Logic (`Firebase.ai`)

- **SDK**: `com.google.firebase:firebase-ai` (via Firebase BoM `35.1.0`)
- **Project Config**: Provisioned in `app/google-services.json` and `app/src/main/res/values/firebase_applet_config.xml`.
- **Model**: `gemini-2.5-flash` via `Firebase.ai(backend = GenerativeBackend.googleAI())`.
- **Authentication**: Secured with **Firebase App Check** (`AppCheckHelper.kt`) using `DebugAppCheckProviderFactory` in debug builds and `PlayIntegrityAppCheckProviderFactory` in release builds. No `GEMINI_API_KEY` is embedded in client source or `.env`.
- **Consent & Redaction**: Disabled by default (`aiAnalysisEnabled = false`). All inputs pass through `SensitiveDataRedactor` and `<untrusted_content>` prompt-isolation tags before leaving the device.

---

## 2. On-Device ML Kit & CameraX

- **Barcode / QR Scanning**: `com.google.mlkit:barcode-scanning` (`17.3.0`) paired with `androidx.camera:camera-*` (`1.5.0`) and `InputImage.fromFilePath` for Photo Picker images. Runs 100% on-device.
- **Screenshot OCR**: `com.google.mlkit:text-recognition` (`16.0.1`) runs 100% on-device to extract text from user-chosen screenshots.

---

## 3. Android Platform APIs

- **Storage & Preferences**: Room (`2.7.0`) + KSP, Jetpack DataStore Preferences (`1.1.7`), `AndroidKeyStore` AES-256-GCM.
- **App/APK Audit**: Android `PackageManager` (`getInstalledApplications`, `getPackageInfo`, `getPackageArchiveInfo`).
- **Voice Guidance**: Android `TextToSpeech` (`android.speech.tts.TextToSpeech`) for emergency playbook readouts.
- **Cybercrime Links**: Standard `ACTION_DIAL` (`tel:1930`) and `ACTION_VIEW` (`https://cybercrime.gov.in`, `https://sancharsaathi.gov.in`) triggered strictly on explicit user tap.

---

## 4. External Threat-Intelligence Feeds (Not Hardcoded / Optional)

LR does **not** ship with hardcoded fake API responses or bundled private reputation keys. Real-time third-party URL reputation lookup (e.g., Safe Browsing / VirusTotal) is intentionally marked as requiring external configuration if added in a future server proxy.
