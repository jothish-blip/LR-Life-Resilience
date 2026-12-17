# Security Policy & Architecture — LR (Life & Resilience)

LR is engineered on **privacy-by-design**, **strict Firebase UID account isolation**, **zero local persistence of user-associated data**, **fail-closed cryptography**, **least-privilege Android permissions**, and **zero-trust handling of untrusted inputs**.

---

## 1. Core Security Principles

1. **Zero-Trust Backend Isolation (`firestore.rules`, `storage.rules`)**:
   - Cloud Firestore (`ai-studio-android-lr-817b442a-fef0-47ef-acc1-e9dc0bd794ad`) is the authoritative source of truth for all user-associated data (`users/{uid}`, `preferences/main`, `analyses`, `trustedContacts`, `safetyChecklists`, `consents`, `reports`, `notifications`).
   - Every Firestore path enforces `request.auth != null && request.auth.uid == uid`, enforces `email_verified == true` for `password` provider tokens (`isEmailVerifiedIfPasswordProvider()`), blocks subcollection writes and profile reverts while `accountStatus == 'DELETING'` (`isAccountNotDeleting(uid)`), denies root listing (`allow list: if false` on `/users`), validates strict field allow-lists/sizes/types (including adult integer `age` `18..120` when present and `ageEligible == true`), validates `<= request.time` timestamps, preserves immutable `uid`/`createdAt` fields, and denies all unspecified paths (`match /{document=**}`).
   - **Never Store Auth Secrets**: Passwords, SMS OTPs, UPI PINs, banking OTPs, CVVs, and raw API keys are never persisted to Firestore or client storage and are stripped via `SensitiveDataRedactor`.
2. **Volatile-Memory Cloud Caching, Remote Config & Clean UID Boundaries**:
   - `FirebaseProvider.firestore(context)` enforces `MemoryCacheSettings` (disabling Firestore's disk SQLite cache completely) and restricts emulator connections strictly to `BuildConfig.DEBUG`.
   - `FirebaseProvider.terminateAndClearFirestoreCache(context)` deterministically terminates the active Firestore client (with bounded `withTimeoutOrNull(2_000L)`) and clears persistence/singleton state during sign-out or account deletion (`LR-SEC-006`).
   - `RemoteConfigHelper` enforces safe Spark defaults and security-override immunity (Remote Config cannot disable redaction, App Check, UID isolation, or rules).
   - `ProfilePhotoManager` compresses profile photos to square EXIF-stripped JPEGs in RAM (`<= 512 px`, `<= 512 KB`) and rejects Cloud Storage uploads (`profile_photo_upload_enabled = false`) on Spark tier; UI renders monochrome initials avatars cleanly.
   - `LrAppRoot` wraps authenticated composables in `key(session.user.uid)`. `LrMainViewModel` guards all coroutine collectors and mutating operations with `isSameSession(originUid, originGen)` + monotonic `sessionGeneration` (`LR-SEC-004`), resets `_cloudPreferencesLoaded` (`LR-SEC-001`), verifies session validity (`verifyActiveSessionNotRevokedOrDisabled`), distinguishes `ProfileLoadFailed` from `NotCreatedYet` (`LR-SEC-011`), and purges temporary directories (`apk_inspect`, `ocr_tmp`, `share_tmp`, `ocr_cache`) upon logout or deletion.
   - Sensitive user inputs (passwords, confirm-passwords, OTPs, emails, personal names, locations, contacts, analysis/report payloads, QR decoded text) use volatile `remember` instead of `rememberSaveable` (`LR-SEC-010`) so PII is never serialized into Android saved-instance Bundles.
   - Local storage contains **only** non-sensitive shell defaults (`themeMode` and `language` in `DevicePreferencesRepository`).
3. **Authentication Hygiene & Account Deletion**:
   - Active Google Sign-In (`CredentialManager`) + Email/Password (`password` with confirmation validation, password reset, account recovery flow, and `email_verified` rule enforcement) + debug-emulator-only Phone SMS OTP (`BuildConfig.DEBUG && FirebaseProvider.isAuthEmulatorConfigured()`).
   - Anonymous authentication (`signInAnonymously()`), Microsoft OAuth (`microsoft.com`), and Email-Link (`emailLink`) are completely absent from production code.
   - No mandatory MFA is enabled during onboarding.
   - Sensitive actions (linking/unlinking providers, password/email updates, account deletion) enforce recent reauthentication (`hasRecentAuthentication(300L)` verified **before** mutating Firestore to `DELETING`, `LR-SEC-002`).
   - Legacy pre-cloud Room databases (`lr_safety_database.db`) never auto-attach to accounts on startup; unowned legacy DBs lacking ownership metadata are quarantined as `QuarantinedUnowned` (delete-only or keep quarantined, never uploaded to any user's cloud account, `LR-SEC-009`).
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
- **Zero-Permission Media Selection**: Screenshots and QR gallery images use Android's official **Photo Picker** (`ActivityResultContracts.PickVisualMedia`), avoiding `READ_MEDIA_IMAGES` / `READ_EXTERNAL_STORAGE`.
- **No Restricted Permissions**: Omits `READ_SMS`, `READ_CALL_LOG`, `BIND_ACCESSIBILITY_SERVICE`, and `SYSTEM_ALERT_WINDOW`.

---

## 4. OWASP MASVS Alignment

| MASVS Category | LR Phase 03 Control |
|---|---|
| **MASVS-STORAGE** | Cloud-first Firestore with `MemoryCacheSettings` + `terminateAndClearFirestoreCache` on sign-out/deletion; volatile `remember` PII inputs; zero user PII/secrets in `rememberSaveable` or disk storage; unowned legacy Room quarantine; `allowBackup="false"` + XML exclusions; `DELETING`-state lock + verified recursive deletion. |
| **MASVS-CRYPTO** | Standard `AndroidKeyStore` AES/GCM/NoPadding (`128`-bit tag, random 12-byte IV) with strict validation and zero Base64 production fallback (`TestCryptoEngine` isolated in `src/test/`). |
| **MASVS-AUTH / NETWORK** | Google Sign-In (`CredentialManager`) + Email/Password (confirm password, recovery, `email_verified` rule enforcement) + debug-emulator-only Phone OTP; revoked/disabled session check; `hasRecentAuthentication(300L)` pre-mutation gate; zero anonymous/Microsoft/Email-Link auth; `network_security_config.xml` blocks cleartext HTTP; `AppCheckHelper` gates external AI. |
| **MASVS-PLATFORM** | Authenticated `ACTION_SEND` intake validation (`content://` + length cap); `content://`-only APK/OCR streams with ZIP & bitmap bounds; no auto-launching URLs/QRs; least-privilege permissions. |
| **MASVS-CODE / RESILIENCE** | NFKC + Indic-digit input sanitization, `<untrusted_input>` prompt isolation, 6-policy redaction (`FUTURE_CLOUD_SYNC` enforced before all cloud writes), deterministic offline severity floor, `63/63` Android unit/Robolectric/Compose UI tests + `22/22` Firestore emulator rules tests + `0` Lint errors. |

---

## 5. Reporting a Security Issue

Do not include real user PII, OTPs, PINs, or credentials when documenting reproduction steps. Detailed audit reports reside in `docs/phases/PHASE_01_SECURITY_REMEDIATION.md`, `docs/phases/PHASE_02_FIREBASE_INFRASTRUCTURE.md`, `docs/phases/PHASE_03_AUTHENTICATION.md`, and `docs/FIREBASE_SECURITY_RULES.md`.
