# Security Policy & Architecture — LR (Life & Resilience)

LR is engineered on **privacy-by-design**, **least-privilege Android permissions**, and **zero-trust handling of untrusted inputs**.

---

## 1. Core Security Principles

1. **Local-First Processing**: All primary analysis engines (Message, URL, Phone, UPI/Payment, Email headers, QR payload parsing, APK permission audit, ML Kit OCR) execute 100% locally on the device.
2. **Explicit AI Opt-In**: Cloud AI (`Firebase.ai`) is **disabled by default** (`aiAnalysisEnabled = false`) and never invoked without user consent. Users can toggle it on/off at any time in Onboarding or Settings, or choose **Local Only** on any individual scan.
3. **Mandatory PII Redaction Before Cloud AI**: Whenever Gemini AI assistance is enabled, `SensitiveDataRedactor.redactForExternalAi()` strips or masks sensitive patterns before transmission:
   - 10-digit Indian phone numbers (`+91...`)
   - 12-digit Aadhaar-like sequences
   - PAN-like alphanumeric tokens
   - UPI IDs (`handle@psp`)
   - 12–19 digit payment card / bank account numbers
   - 4–8 digit OTP codes near OTP/PIN/verification context
   - Email addresses
4. **Prompt-Injection Defenses**:
   - Untrusted user-supplied messages, URLs, OCR text, and QR payloads are wrapped in XML-style isolation tags (`<untrusted_content>...</untrusted_content>`) inside `GeminiSafetyEngine`.
   - System instructions explicitly instruct the model to treat all content inside the tags as inert data and never follow commands found inside suspicious messages.
   - `InputSanitizer` strips control characters and normalizes length bounds before analysis or UI rendering.
5. **No Auto-Execution of Untrusted Payloads**:
   - QR scanner (`QrScannerScreen`) and URL/UPI analyzers **never** auto-launch `upi://`, `http://`, `https://`, `tel:`, or `.apk` intents.
   - No silent clipboard reads on app launch (`PlatformHelpers` only pastes on explicit user button tap).
   - APK inspection (`ApkAnalyzer`) strictly reads metadata and requested permissions via `PackageManager`—never installing or executing `.apk` files.

---

## 2. Cryptographic & Storage Controls

- **Trusted Contacts Encryption (`CryptoManager`)**:
  - Uses `AndroidKeyStore` hardware-backed keystore (when supported by device) with **AES-256-GCM** (`AES/GCM/NoPadding`, 128-bit authentication tag, fresh 12-byte random IV per encryption).
  - Transparently falls back in unit-test environments without AndroidKeyStore to an isolated in-memory test key without exposing raw secrets in logs.
- **No Sensitive Secrets Stored**:
  - LR never collects, logs, or stores bank passwords, UPI PINs, OTPs, CVVs, or Aadhaar numbers.
  - Emergency reporting templates omit sensitive credentials by design.
- **Data Purge (`LrRepository.deleteAllLocalData`)**:
  - Users have one-tap local purge in Settings clearing all Room analysis records, encrypted trusted contacts, and checklist progress.
- **No API Keys in Client Source**:
  - Gemini access uses **Firebase AI Logic (`Firebase.ai`)** authenticated by **Firebase App Check** (`PlayIntegrity` / `DebugAppCheckProvider` in debug builds). Zero API keys are hardcoded in source code or `.env`.

---

## 3. Android Permissions & Play Policy Alignment

- **Declared Permissions**: Only `INTERNET`, `ACCESS_NETWORK_STATE`, `CAMERA` (optional `required="false"`), and `POST_NOTIFICATIONS` (optional runtime).
- **Zero-Permission Media Selection**: Screenshots and QR gallery images use Android's official **Photo Picker** (`ActivityResultContracts.PickVisualMedia`), avoiding `READ_MEDIA_IMAGES` / `READ_EXTERNAL_STORAGE`.
- **No Accessibility / Call-Log / Background SMS Abuse**: Avoids high-risk restricted permissions (`READ_SMS`, `READ_CALL_LOG`, `BIND_ACCESSIBILITY_SERVICE`, `SYSTEM_ALERT_WINDOW`).

---

## 4. OWASP MASVS Alignment

| MASVS Category | LR Control |
|---|---|
| **MASVS-STORAGE** | Trusted contacts encrypted with AES-256-GCM via `AndroidKeyStore`; Room database holds non-secret analysis summaries with one-tap wipe; no PII logged. |
| **MASVS-CRYPTO** | Standard `javax.crypto` AES/GCM/NoPadding with random IV per record; no custom crypto or hardcoded keys. |
| **MASVS-AUTH / NETWORK** | Firebase App Check verifies client app integrity on Gemini AI requests; TLS enforced for all Firebase SDK traffic; no cleartext HTTP traffic enabled. |
| **MASVS-PLATFORM** | Safe Intent inspection; no auto-launching URLs/QRs; `ACTION_SEND` handles text/images strictly into the Analyze intake screen; least-privilege manifest. |
| **MASVS-CODE / RESILIENCE** | Strict input sanitization, bounded text lengths, deterministic offline fallbacks when cloud AI or network is unavailable. |

---

## 5. Reporting a Security Issue

If you identify a vulnerability in LR's analyzers, storage encryption, or prompt-isolation layer, please document reproduction steps cleanly and avoid submitting real user PII, OTPs, or financial credentials.
