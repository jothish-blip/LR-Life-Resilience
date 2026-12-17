# Security Policy & Architecture — LR (Life & Resilience)

LR is engineered on **privacy-by-design**, **fail-closed cryptography**, **least-privilege Android permissions**, and **zero-trust handling of untrusted inputs**.

---

## 1. Core Security Principles

1. **Local-First Processing**: All primary analysis engines (Message, URL, Phone, UPI/Payment, Email headers, QR payload parsing, APK permission audit, ML Kit OCR) execute 100% locally on the device.
2. **Explicit AI Opt-In & Dual Gating**: Cloud AI (`Firebase.ai`) is **disabled by default** (`aiAnalysisEnabled = false`), blocked in Strict Offline Mode (`offlineStrictMode = true`), blocked when `AppCheckHelper.isExternalAiPermitted()` is `false`, and never invoked without explicit user consent or per-scan confirmation.
3. **Six-Policy Sensitive Data Redaction (`SensitiveDataRedactor`)**:
   - Separate redaction policies enforce context-specific protections across `LOCAL_PROCESSING`, `LOCAL_PERSISTENCE`, `EXTERNAL_AI`, `SHARING_AND_EXPORT`, `LOGGING_AND_DIAGNOSTICS`, and `FUTURE_CLOUD_SYNC`.
   - Mandatory, non-disableable protection strips/masks: OTPs, passwords, banking/ATM/UPI PINs, card CVVs (English, Hindi, Telugu, and Unicode/Indic digits), JWT/Bearer/session tokens, API keys, recovery codes, Aadhaar numbers, PAN identifiers, bank account numbers, IFSC codes, payment card numbers, and sensitive URL query parameters (`token`, `otp`, `pin`, `auth`, `key`, `secret`, `password`, etc.).
   - If sensitive items are detected prior to cloud AI submission, `AnalyzeScreen` presents a **reviewable masked submission preview** where the user can inspect the exact redacted text or cancel into **Analyze locally only**. If only redacted placeholders remain, `UniversalAnalysisCoordinator` and `GeminiSafetyEngine` refuse the external AI call entirely.
4. **Prompt-Injection & Output-Sanitization Defenses**:
   - `InputSanitizer` applies NFKC Unicode normalization, strips zero-width/bidi override and control characters, normalizes Unicode/Indic digits (`normalizeUnicodeDigits`), neutralizes tag/delimiter breakouts, and caps external AI payloads (`MAX_AI_INPUT_LENGTH = 4000`).
   - `GeminiSafetyEngine` isolates untrusted text inside `<untrusted_input>...</untrusted_input>` tags with strict system instructions and caps streamed model output (`MAX_STREAM_CHARS = 16_384`).
   - `InputSanitizer.sanitizeAiText()` strips unsafe URIs (`javascript:`, `vbscript:`, `data:text/html`) and runs `EXTERNAL_AI` redaction on model outputs before display or persistence.
   - Deterministic `HIGH_RISK` and `POTENTIAL_RISK` findings impose a strict severity floor that cloud AI output cannot downgrade.
5. **No Auto-Execution of Untrusted Payloads & Bounded File Intake**:
   - QR scanner (`QrScannerScreen`) and URL/UPI analyzers **never** auto-launch `upi://`, `http://`, `https://`, `tel:`, or `.apk` intents.
   - Clipboard reads happen solely on explicit user tap.
   - `MainActivity` enforces `content://` URI scheme validation and text length bounds on incoming `ACTION_SEND` intents.
   - `ApkAnalyzer` restricts file intake to `content://`, validates ZIP magic bytes (`PK\x03\x04`) before buffering, enforces a 150 MB size cap, never installs or dynamically loads APK code, and sweeps temporary inspection directories.
   - `OcrAndImageHelper` restricts OCR URIs to `content://` and bounds bitmap decode dimensions (`12,000 px` max edge / `50M` max pixels).

---

## 2. Cryptographic & Storage Controls

- **Fail-Closed Hardware Keystore Encryption (`CryptoManager` & `CryptoEngine`)**:
  - Production builds use `AndroidKeyStore` exclusively with **AES-256-GCM** (`AES/GCM/NoPadding`, 128-bit authentication tag, fresh 12-byte random IV per encryption) and validate payload length, IV bounds, and ciphertext structure prior to decryption.
  - **No Plaintext Fallback in Production**: Previous insecure `jvm:v1:` Base64 production fallback has been permanently removed. If Keystore key generation fails or keys are permanently invalidated (`KeyPermanentlyInvalidatedException`), `CryptoManager` fails closed (`CryptoEncryptResult.Failure` / `CryptoDecryptResult.KeyUnavailable`) without storing unencrypted secrets.
  - Isolated test cryptography (`TestCryptoEngine`) lives strictly under `app/src/test/` and cannot enter release APKs.
  - Legacy `jvm:v1:` records are explicitly surfaced as `CryptoDecryptResult.LegacyUnencrypted` for controlled migration (`LrRepository.migrateLegacyTrustedContacts()`) or user-authorized deletion rather than silent discard.
- **At-Rest Protection for Analysis History (`LrDatabase` v2 + `LrRepository`)**:
  - Every `AnalysisResult` passes through `SensitiveDataRedactor.sanitizeResultForPersistence()` before saving.
  - Sensitive persisted fields (`extractedArtifactsJson` and `technicalDetails`) are encrypted at rest using `CryptoManager` AES-256-GCM when hardware Keystore is available, or scrubbed with `LOCAL_PERSISTENCE` redaction and marked unavailable cleanly rather than persisting sensitive raw blobs if Keystore fails.
- **Backup & Cleartext Network Hardening**:
  - `AndroidManifest.xml` enforces `android:allowBackup="false"`, `android:networkSecurityConfig="@xml/network_security_config"` (`cleartextTrafficPermitted="false"`), plus explicit `backup_rules.xml` and `data_extraction_rules.xml` exclusions for Room databases, DataStore preferences, and cache directories.
- **Data Purge (`LrRepository.deleteAllLocalData(context)`)**:
  - One-tap purge in Settings deletes all Room analysis records, encrypted trusted contacts, checklist states, DataStore state, and temporary `apk_inspect` / `ocr_cache` files.
- **App Attestation & Zero Hardcoded Keys (`AppCheckHelper`)**:
  - `GeminiSafetyEngine` uses **Firebase AI Logic (`Firebase.ai`)** (`gemini-4-hydrogen` / `gemini-3.5-flash-lite`) authenticated via **Firebase App Check**:
    - Debug builds install `DebugAppCheckProviderFactory` (never logging debug secrets).
    - Release builds install `RecaptchaAppCheckProviderFactory` using `R.string.recaptcha_site_key` and block AI calls if attestation setup is missing or fails.
  - Zero `GEMINI_API_KEY` or secret credentials are embedded in client code or `.env`.

---

## 3. Android Permissions & Play Policy Alignment

- **Declared Permissions**: Only `INTERNET`, `ACCESS_NETWORK_STATE`, `CAMERA` (`required="false"`), and `POST_NOTIFICATIONS` (optional runtime).
- **Zero-Permission Media Selection**: Screenshots and QR gallery images use Android's official **Photo Picker** (`ActivityResultContracts.PickVisualMedia`), avoiding `READ_MEDIA_IMAGES` / `READ_EXTERNAL_STORAGE`.
- **No Accessibility / Call-Log / Background SMS Abuse**: Avoids high-risk restricted permissions (`READ_SMS`, `READ_CALL_LOG`, `BIND_ACCESSIBILITY_SERVICE`, `SYSTEM_ALERT_WINDOW`).

---

## 4. OWASP MASVS Alignment

| MASVS Category | LR Phase 01 Control |
|---|---|
| **MASVS-STORAGE** | Fail-closed `AndroidKeyStore` AES-256-GCM encryption for trusted contacts and sensitive analysis metadata (`extractedArtifactsJson`, `technicalDetails`); pre-persistence redaction; `allowBackup="false"` + backup exclusions; one-tap storage & temp-file purge. |
| **MASVS-CRYPTO** | Standard `javax.crypto` AES/GCM/NoPadding (`128`-bit tag, random 12-byte IV); strict payload/IV validation; zero production fallback to Base64 or hardcoded keys; test engine isolated in `src/test/`. |
| **MASVS-AUTH / NETWORK** | `network_security_config.xml` blocks cleartext HTTP across the app; `AppCheckHelper` requires `RecaptchaAppCheckProviderFactory` in release builds before Gemini AI calls (`DebugAppCheckProviderFactory` in debug). |
| **MASVS-PLATFORM** | Safe `ACTION_SEND` validation (`content://` images & length-capped text); `content://`-only APK/OCR streams with ZIP header & bitmap dimension limits; no auto-launching URLs/QRs; least-privilege manifest. |
| **MASVS-CODE / RESILIENCE** | NFKC + Indic-digit input sanitization, `<untrusted_input>` prompt isolation, 6-policy redaction with reviewable AI preview, deterministic offline severity floor, `35/35` passing security & analyzer tests, `0` Android Lint errors. |

---

## 5. Reporting a Security Issue

If you identify a vulnerability in LR's analyzers, storage encryption, App Check gating, or redaction layer, please document reproduction steps cleanly and avoid submitting real user PII, OTPs, or financial credentials. See `docs/phases/PHASE_01_SECURITY_REMEDIATION.md` for full Phase 01 audit notes.
