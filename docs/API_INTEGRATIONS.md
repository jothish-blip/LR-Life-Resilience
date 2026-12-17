# API & SDK Integrations — LR (Life & Resilience)

## 1. Firebase AI Logic (`Firebase.ai`)

- **SDK**: `com.google.firebase:firebase-ai` (via Firebase BoM `34.10.0`)
- **Project Config**: Provisioned in `app/google-services.json` and `app/src/main/res/values/firebase_applet_config.xml`.
- **Models (`GeminiModelConfig`)**:
  - Primary: `gemini-4-hydrogen` (`ThinkingLevel.LOW`, `25s` timeout)
  - Fallback (transient timeout/503/429 only): `gemini-3.5-flash-lite` (`ThinkingLevel.MINIMAL`, `35s` timeout)
- **Authentication (`AppCheckHelper`)**:
  - Secured with **Firebase App Check**:
    - Debug builds: `DebugAppCheckProviderFactory` (with synchronous debug secret injection support for local testing, never logged).
    - Release builds: `RecaptchaAppCheckProviderFactory` configured with provisioned `R.string.recaptcha_site_key` (`AppCheckHelper` blocks external AI requests if uninitialized or site key is missing).
  - Zero `GEMINI_API_KEY` secrets are embedded in client source or `.env`.
- **Consent & Redaction**: Disabled by default (`aiAnalysisEnabled = false`). All inputs pass through `SensitiveDataRedactor` (`SanitizationPolicy.EXTERNAL_AI`), `<untrusted_input>` prompt-isolation tags, and a user-reviewable masked submission preview when sensitive data is found.

---

## 2. On-Device ML Kit & CameraX

- **Barcode / QR Scanning**: `com.google.mlkit:barcode-scanning` (`17.3.0`) paired with `androidx.camera:camera-*` (`1.5.0`) and Photo Picker `content://` image decoding. Runs 100% on-device.
- **Screenshot OCR**: `com.google.mlkit:text-recognition` (`16.0.1`) runs 100% on-device on `content://` images with bounded bitmap dimensions (`12,000 px` / `50M` pixels max).

---

## 3. Android Platform APIs

- **Storage & Preferences**: Room (`2.7.0`, schema `version = 2` with `MIGRATION_1_2`) + KSP, Jetpack DataStore Preferences (`1.1.7`), fail-closed `AndroidKeyStore` AES-256-GCM.
- **App/APK Audit**: Android `PackageManager` (`getInstalledApplications`, `getPackageInfo`, `getPackageArchiveInfo`) over `content://`-backed `.apk` streams validated with ZIP `PK\x03\x04` magic bytes and 150 MB size ceiling.
- **Voice Guidance**: Android `TextToSpeech` (`android.speech.tts.TextToSpeech`) for emergency playbook readouts.
- **Cybercrime Links**: Standard `ACTION_DIAL` (`tel:1930`) and `ACTION_VIEW` (`https://cybercrime.gov.in`, `https://sancharsaathi.gov.in`) triggered strictly on explicit user tap.

---

## 4. External Threat-Intelligence Feeds (Not Configured in Phase 01)

LR does **not** ship with hardcoded fake API responses, bundled reputation keys, or silent third-party URL lookups. The UI option in Settings is intentionally locked off (`External reputation checks`) with a clear notice until a future phase introduces a verified backend threat-intelligence proxy.
