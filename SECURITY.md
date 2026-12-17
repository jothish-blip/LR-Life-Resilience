# Security Policy & Architecture — LR (Life & Resilience)

LR is engineered on **privacy-by-design**, **strict Firebase UID account isolation**, **zero local persistence of user-associated data**, **fail-closed cryptography**, **least-privilege Android permissions**, and **zero-trust handling of untrusted inputs**.

---

## 1. Core Security Principles

1. **Zero-Trust Backend Isolation (`firestore.rules`, `storage.rules`)**:
   - Cloud Firestore (`ai-studio-android-lr-817b442a-fef0-47ef-acc1-e9dc0bd794ad`) is the authoritative source of truth for all user-associated data (`users/{uid}`, `preferences/main`, `analyses`, `trustedContacts`, `safetyChecklists`, `consents`, `reports`, `notifications`).
   - Every Firestore path enforces `request.auth != null && request.auth.uid == uid`, enforces `email_verified == true` for `password` provider tokens (`isEmailVerifiedIfPasswordProvider()`), blocks subcollection writes and profile reverts while `accountStatus == 'DELETING'` (`isAccountNotDeleting(uid)`), denies root listing (`allow list: if false` on `/users`), validates strict field allow-lists/sizes/types and `<= request.time` timestamps, blocks underage profiles (`ageEligible == true` required), preserves immutable `uid`/`createdAt` fields, and denies all unspecified paths (`match /{document=**}`).
   - **Never Store Auth Secrets**: Passwords, SMS OTPs, UPI PINs, banking OTPs, CVVs, and raw API keys are never persisted to Firestore or client storage and are stripped via `SensitiveDataRedactor`.
2. **Volatile-Memory Cloud Caching, Remote Config & Clean UID Boundaries**:
   - `FirebaseProvider.firestore(context)` enforces `MemoryCacheSettings` (disabling Firestore's disk SQLite cache completely) and restricts emulator connections strictly to `BuildConfig.DEBUG`.
   - `RemoteConfigHelper` enforces safe Spark defaults and security-override immunity (Remote Config cannot disable redaction, App Check, UID isolation, or rules).
   - `ProfilePhotoManager` compresses profile photos to square EXIF-stripped JPEGs in RAM (`<= 512 px`, `<= 512 KB`), never saves avatars to disk, and clears `_memoryAvatar` immediately on sign-out or account change (Cloud Storage avatar uploads remain deferred under Spark defaults with initials fallback).
   - `LrAppRoot` wraps authenticated composables in `key(session.user.uid)` and `LrMainViewModel` guards all coroutine collectors with a monotonic `sessionGeneration` counter, cancelling listeners and purging temporary directories (`apk_inspect`, `ocr_tmp`, `share_tmp`, `ocr_cache`) upon logout or account deletion.
   - Local storage contains **only** non-sensitive shell defaults (`themeMode` and `language` in `DevicePreferencesRepository`).
3. **Authentication Hygiene & Account Deletion**:
   - Provisioned Google Sign-In (`CredentialManager`) plus client preparation for Email/Password, Microsoft (`microsoft.com` OAuth), and Email-Link (`ActionCodeSettings`, zero Dynamic Links), with deferred live SMS OTP.
   - Anonymous authentication (`signInAnonymously()`) is strictly prohibited and absent from production code.
   - No mandatory MFA is enabled during onboarding.
   - Sensitive actions (linking/unlinking providers, account deletion) enforce recent reauthentication (`ERROR_REQUIRES_RECENT_LOGIN`).
   - Legacy pre-cloud Room databases (`lr_safety_database.db`) never auto-attach to accounts on startup; authenticated users explicitly choose to migrate & wipe or delete without upload (`LegacyRoomMigrationManager`).
4. **Six-Policy Sensitive Data Redaction (`SensitiveDataRedactor`)**:
   - Dedicated policies enforce context-specific protections across `LOCAL_PROCESSING`, `LOCAL_PERSISTENCE`, `EXTERNAL_AI`, `SHARING_AND_EXPORT`, `LOGGING_AND_DIAGNOSTICS`, and `FUTURE_CLOUD_SYNC` (applied before all Firestore `analyses` and `reports` writes in `CloudModels.kt`).
   - Mandatory, non-disableable protection strips/masks: OTPs, passwords, banking/ATM/UPI PINs, card CVVs (English, Hindi, Telugu, and Unicode/Indic digits), JWT/Bearer/session tokens, API keys, recovery codes, Aadhaar numbers, PAN identifiers, bank account numbers, IFSC codes, card numbers, and sensitive URL query parameters.
   - Before cloud AI submission, `AnalyzeScreen` presents a **reviewable masked submission preview** whenever sensitive items are detected; pure-placeholder inputs are aborted locally.
5. **Prompt-Injection & Output-Sanitization Defenses**:
   - `InputSanitizer` applies NFKC normalization, strips zero-width/bidi/control characters, normalizes Unicode/Indic digits, neutralizes tag/delimiter breakouts, and caps external AI payloads (`MAX_AI_INPUT_LENGTH = 4000`).
   - `GeminiSafetyEngine` isolates untrusted text inside `<untrusted_input>...</untrusted_input>` tags, caps streamed responses (`MAX_STREAM_CHARS = 16_384`), strips unsafe URIs (`javascript:`, `vbscript:`, `data:text/html`), and preserves the deterministic risk severity floor.
6. **No Auto-Execution of Untrusted Payloads & Bounded File Intake**:
   - QR scanner (`QrScannerScreen`) and URL/UPI analyzers never auto-launch `upi://`, `http://`, `https://`, `tel:`, or `.apk` intents.
   - `MainActivity` restricts `ACTION_SEND` intake to `content://` image URIs and bounded text inside authenticated sessions only.
   - `ApkAnalyzer` validates ZIP `PK\x03\x04` headers before buffering, enforces a 150 MB cap, never loads or installs APK code dynamically, and cleans temporary files. `OcrAndImageHelper` enforces `content://` URIs and `12,000 px` / `50M` pixel decode caps.

---

## 2. Cryptographic, Attestation & Network Controls

- **Fail-Closed Hardware Keystore (`CryptoManager`)**: Retained strictly for safe inspection/migration of any pre-cloud Room `lr_safety_database.db` records using `AndroidKeyStore` AES-256-GCM (`128`-bit tag, random 12-byte IV). Zero Base64 `jvm:v1:` production fallback exists; `LrRepository.protectAtRest()` omits raw sensitive fields rather than writing unencrypted plaintext; `TestCryptoEngine` is isolated under `app/src/test/`.
- **Backup & Cleartext Network Hardening**: `AndroidManifest.xml` enforces `android:allowBackup="false"`, `android:networkSecurityConfig="@xml/network_security_config"` (`cleartextTrafficPermitted="false"`), plus `backup_rules.xml` and `data_extraction_rules.xml` exclusions.
- **App Check & Zero Hardcoded Keys (`AppCheckHelper`)**:
  - `GeminiSafetyEngine` (`Firebase.ai`) is gated by Firebase App Check.
  - `AppCheckHelper` cleanly separates `isProviderInstalled` from `tokenAttestationVerified` (via real `FirebaseAppCheck.getInstance().getAppCheckToken(forceRefresh)` checks). Debug provider & token injection run strictly inside `BuildConfig.DEBUG` without logging secrets; release builds enforce `RecaptchaAppCheckProviderFactory` (`R.string.recaptcha_site_key`).

---

## 3. Android Permissions & Play Policy Alignment

- **Declared Permissions**: `INTERNET`, `ACCESS_NETWORK_STATE`, `CAMERA` (`required="false"`), `POST_NOTIFICATIONS` (optional runtime).
- **Zero-Permission Media Selection**: Avatars, screenshots, and QR gallery images use Android's official **Photo Picker** (`ActivityResultContracts.PickVisualMedia`), avoiding `READ_MEDIA_IMAGES` / `READ_EXTERNAL_STORAGE`. Camera avatar capture uses runtime `ActivityResultContracts.RequestPermission()`.
- **No Restricted Permissions**: Omits `READ_SMS`, `READ_CALL_LOG`, `BIND_ACCESSIBILITY_SERVICE`, and `SYSTEM_ALERT_WINDOW`.

---

## 4. OWASP MASVS Alignment

| MASVS Category | LR Phase 02 Control |
|---|---|
| **MASVS-STORAGE** | Cloud-first Firestore with `MemoryCacheSettings` (disk SQLite disabled); volatile-memory-only avatar cache; no user PII/secrets in local storage; fail-closed `CryptoManager` for legacy DB migration; `allowBackup="false"` + XML exclusions; `DELETING`-state rule lock + verified recursive deletion wipe. |
| **MASVS-CRYPTO** | Standard `AndroidKeyStore` AES/GCM/NoPadding (`128`-bit tag, random 12-byte IV) with strict validation and zero Base64 production fallback (`TestCryptoEngine` isolated in `src/test/`). |
| **MASVS-AUTH / NETWORK** | Multi-provider Firebase Auth (Google provisioned; Email/Password with `email_verified` rule enforcement, Microsoft OAuth, Email-Link without Dynamic Links; deferred SMS OTP); recent-login reauth; zero anonymous auth; `network_security_config.xml` blocks cleartext HTTP; `AppCheckHelper` gates external AI. |
| **MASVS-PLATFORM** | Authenticated `ACTION_SEND` intake validation (`content://` + length cap); `content://`-only APK/OCR/avatar streams with ZIP & bitmap bounds; no auto-launching URLs/QRs; least-privilege permissions. |
| **MASVS-CODE / RESILIENCE** | NFKC + Indic-digit input sanitization, `<untrusted_input>` prompt isolation, 6-policy redaction (`FUTURE_CLOUD_SYNC` enforced before all cloud writes), deterministic offline severity floor, `54/54` Android unit/Robolectric/Compose UI tests + `20/20` Firestore emulator rules tests. |

---

## 5. Reporting a Security Issue

Do not include real user PII, OTPs, PINs, or credentials when documenting reproduction steps. Detailed audit reports reside in `docs/phases/PHASE_01_SECURITY_REMEDIATION.md`, `docs/FIREBASE_SECURITY_RULES.md`, and `docs/phases/CYCLE_02_COMPLETION_REPORT.md`.
