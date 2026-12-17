# Privacy & Data Handling — LR (Life & Resilience)

LR protects user privacy by keeping **zero user-associated data persisted on the device** in normal cloud operation, isolating every cloud record strictly under the user's authenticated Firebase UID, applying mandatory multi-policy redaction before cloud storage or AI inspection, and returning full data-deletion control to the user.

---

## 1. Storage & Cache Inventory (LR-C02)

| Data Category | Storage Location | Persistence / Protection | Retention & Erasure |
|---|---|---|---|
| **Device Shell Appearance** (`themeMode`, `language`) | Jetpack DataStore (`lr_device_only_preferences`) | Non-user device UI shell preference only; zero PII, UID, or activity history | Cleared on app uninstall |
| **User Profile & Onboarding Answers** | Firestore `users/{uid}` | Strict UID owner rules (`isOwner(uid)`); **MemoryCacheSettings only** (zero Firestore disk SQLite cache) | User-editable; erased completely on account deletion |
| **Account Preferences** | Firestore `users/{uid}/preferences/main` | Synced across devices via UID-scoped security rules; RAM cache cleared on logout | Updated anytime; erased on account deletion |
| **Sanitized Analysis History** | Firestore `users/{uid}/analyses/{id}` | Redacted via `SanitizationPolicy.FUTURE_CLOUD_SYNC` before write; RAM cache only on device | Honor configurable retention (`1..365` days), manual delete, or full account wipe |
| **Trusted Contacts, Checklists, Consents, Reports, Notifications** | Firestore subcollections under `users/{uid}/...` | Strict UID isolation; incident reports redacted via `FUTURE_CLOUD_SYNC` before write | User-controlled; wiped completely on account deletion |
| **Profile Avatar** | Cloud Storage `users/{uid}/profile/avatar.jpg` + RAM `StateFlow<ImageBitmap?>` | Cropped & EXIF-stripped JPEG (`<= 512 px`, `<= 512 KB`); **zero disk cache** | Removable anytime (`deleteAvatar`) and wiped on account deletion |
| **Transient APK / OCR Scratch Files** | App `cacheDir` (`apk_inspect`, `ocr_tmp`, `share_tmp`, `ocr_cache`) | Scoped `content://` intake with ZIP/dimension caps; auto-purged on logout and reset | Ephemeral; deleted automatically |
| **Pre-Cloud Legacy Room DB** (`lr_safety_database.db`, upgrades only) | Device SQLite (legacy installs only) | Never opened or auto-attached on login; gated behind explicit consent dialog (`LegacyMigrationDialog`) | Permanently deleted once uploaded or declined |

---

## 2. What Leaves the Device (and When)

- **Authentication**: Only required authentication credentials/tokens handled directly by Firebase Auth & Google Credential Manager. Passwords, SMS OTPs, UPI PINs, and card CVVs are **never** written to Firestore, Storage, preferences, or logs.
- **Cloud Synchronization**: Active solely while signed in, writing strictly sanitized records to `users/{uid}/...` inside named Firestore database `ai-studio-android-lr-817b442a-fef0-47ef-acc1-e9dc0bd794ad` over HTTPS (`cleartextTrafficPermitted="false"`).
- **Optional Gemini Cloud AI (`Firebase.ai`)**:
  - Disabled by default (`aiAssistedAnalysis = false`, `externalAiConsentGranted = false`).
  - Blocked in Local-Only mode (`localOnlyProcessing = true`), per-scan Local Only selection, offline state, or missing App Check attestation.
  - Passes all text through `SensitiveDataRedactor` (`SanitizationPolicy.EXTERNAL_AI`) and displays a **reviewable masked submission preview** before dispatch whenever sensitive tokens are caught. Pure-placeholder inputs are blocked locally.
- **Zero Analytics / Ad SDKs**: LR includes no advertising networks or third-party behavioral telemetry.

---

## 3. Data Never Collected or Stored

- **Never Collected or Stored**: Bank passwords, UPI PINs, ATM PINs, card CVVs, OTP secrets, raw unredacted credentials, background SMS/call logs, system contact books, or GPS location.
- **Mandatory Non-Disableable Secret Redaction**: Passwords, OTPs, PINs, CVVs, API keys, JWT/session tokens, and recovery codes remain unconditionally redacted across `EXTERNAL_AI`, `LOCAL_PERSISTENCE`, `SHARING_AND_EXPORT`, `LOGGING_AND_DIAGNOSTICS`, and `FUTURE_CLOUD_SYNC`.

---

## 4. User Rights & Lifecycle Controls

- **Consent at Onboarding & Settings**: Mandatory Privacy Acknowledgement paired with independent opt-in switches for Gemini AI assistance and notification channels, logged under `users/{uid}/consents/`.
- **Secure Sign-Out**: Cancels active Firestore listeners, clears `MemoryCacheSettings` memory, wipes in-memory avatar & transient temp folders, clears Credential Manager session state, and signs out of Firebase Auth.
- **Permanent Account Deletion (`AccountDeletionScreen`)**: Requires typing `DELETE` and recent login reauthentication (< 5 min), deletes Storage avatars, recursively wipes all Firestore subcollections + root `users/{uid}` document, deletes the Firebase Auth account, and wipes any residual local files before signing out.
