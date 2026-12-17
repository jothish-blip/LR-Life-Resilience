# Privacy & Data Handling — LR (Life & Resilience)

LR is designed so sensitive personal information stays on the user's device by default and any optional cloud AI inspection passes through mandatory redaction and user review.

---

## 1. Local Storage Inventory

| Data Category | Storage Mechanism | Encryption / Protection | Retention |
|---|---|---|---|
| **Analysis History** | Room (`analysis_records` table, DB v2) | Pre-persistence redaction via `SensitiveDataRedactor.sanitizeResultForPersistence` (`LOCAL_PERSISTENCE`); **AES-256-GCM** encryption at rest for `extractedArtifactsJson` and `technicalDetails` when Keystore is available (scrubbed safely otherwise) | Configurable retention auto-pruning, single-record delete, or full wipe |
| **Trusted Contacts** | Room (`trusted_contacts` table) | Fail-closed **AES-256-GCM** via `AndroidKeyStore` (`CryptoManager`); no plaintext fallback in production | User-controlled (delete per contact, migrate legacy records, or wipe all) |
| **Safety Checklists** | Room (`checklist_states` table) | App sandbox private storage (`allowBackup="false"`, excluded in backup rules) | User-controlled |
| **App Preferences** | Jetpack DataStore (`lr_prefs`) | App sandbox private storage (`allowBackup="false"`, excluded in backup rules) | Persists across restarts until uninstall or local data wipe |
| **Temporary Inspection Caches** | `cacheDir/apk_inspect`, `cacheDir/ocr_cache` | Scoped app cache (`content://`-validated inputs); auto-swept on new APK check and full wipe | Transient; deleted on reset or next run |

---

## 2. What Leaves the Device (and When)

- **Default State (`aiAnalysisEnabled = false`)**: **Zero bytes** of user input leave the device.
- **Opt-In State (`aiAnalysisEnabled = true`, `offlineStrictMode = false`, network online, and `AppCheckHelper.isExternalAiPermitted() == true`)**:
  - `SensitiveDataRedactor.redactForPolicy(..., SanitizationPolicy.EXTERNAL_AI)` masks OTPs, PINs, passwords, CVVs, tokens, API keys, recovery codes, phone numbers, Aadhaar, PAN, UPI handles, card/account numbers, IFSC codes, emails, and sensitive URL query parameters **before** calling `Firebase.ai`.
  - If sensitive tokens are detected, `AnalyzeScreen` displays a **reviewable masked submission dialog** so the user inspects the exact redacted payload before confirming **Send masked text** or switching to **Analyze locally only**.
  - If redaction leaves only placeholders (`containsOnlyRedactedPlaceholders`), external AI submission is automatically skipped and handled locally.
  - Redacted content is transmitted over HTTPS (`network_security_config.xml` disables cleartext) via Firebase AI Logic authenticated by Firebase App Check strictly to generate plain-language safety explanations.
  - LR runs no custom analytics, ad SDKs, or behavioral trackers.

---

## 3. Data Never Collected or Exported in Raw Form

- **Never Requested or Stored**: Bank passwords, UPI PINs, ATM PINs, card CVVs, background SMS logs, call logs, system contact lists, or GPS/Wi-Fi location.
- **Mandatory Non-Disableable Secret Redaction**: Users can toggle whether contact details are masked during share/JSON export, while passwords, OTPs, PINs, CVVs, API keys, recovery codes, and session/auth tokens remain **always redacted** across `EXTERNAL_AI`, `LOCAL_PERSISTENCE`, `SHARING_AND_EXPORT`, `LOGGING_AND_DIAGNOSTICS`, and `FUTURE_CLOUD_SYNC`.

---

## 4. User Controls

- **Consent at Onboarding & Settings**: Explicit toggles for Optional AI Assistance, Strict Offline Mode, and Export Contact Masking.
- **Per-Scan Local Control & Masked Preview**: Users can switch any scan to Local Only or review masked PII prior to AI submission.
- **Instant Full Purge (`deleteAllLocalData`)**: Deletes all Room history, trusted contacts, checklists, and cached inspection files in one action.
- **Redacted History Export & Sharing**: JSON exports and system Share text run through `SanitizationPolicy.SHARING_AND_EXPORT` before handoff to the system Share sheet.
