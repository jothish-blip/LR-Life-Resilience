# Firebase Free-Tier (Spark) Policy — LR (Life & Resilience)

LR operates strictly under a **Zero-Cost Infrastructure Policy** during Phase 02 development and validation: no Cloud Billing account linkage, no Blaze plan upgrade, and zero chargeable API usage.

---

## 1. Billing & Plan Boundary

- **Target Project**: `gen-lang-client-0489032990` (Project Number `366025025785`, provisioned under Google AI Studio's managed no-cost Firebase arrangement for `firestore` + `ai_logic`).
- **Automated Verification Limit**: Standard Android SDK/CLI tooling inside this environment cannot read live GCP Cloud Billing IAM bindings directly; the project owner must confirm in *Firebase Console > Project Settings > Usage and billing* that the project remains on the no-cost Spark / Google-managed arrangement prior to adding external production traffic.
- **Prohibited Actions**: Upgrading to Blaze, linking credit/billing accounts, enabling paid trial credits, deploying Cloud Functions, creating paid Cloud Storage buckets, activating live SMS OTP billing, or switching Gemini calls to Vertex AI billable endpoints.

---

## 2. Service-by-Service Spark Classification

| Service | Status in LR-P05 | Spark Justification & Protection |
|---|---|---|
| **Cloud Firestore** (`ai-studio-android-lr-817b442a-fef0-47ef-acc1-e9dc0bd794ad`) | **Active (No-Cost)** | Uses bounded queries (`limit(30)`–`limit(100)`), per-UID paths, `MemoryCacheSettings` (no disk bloat), and paginated (`<= 100`/page) `Source.SERVER` retention pruning. |
| **Firebase Authentication** (`Google`, `Email/Password`, debug-emulator `Phone`) | **Active / Prepared (No-Cost)** | Free on Spark plan. Anonymous auth, Microsoft, Email-Link, and mandatory MFA are completely absent. |
| **Firebase App Check** (`Debug` / `reCAPTCHA Enterprise`) | **Active (No-Cost tier)** | Configured via `R.string.recaptcha_site_key` in release and `DebugAppCheckProviderFactory` in debug. |
| **Firebase AI Logic (`Firebase.ai`)** | **Active (Google AI Studio / Gemini Developer API)** | Uses `gemini-4-hydrogen` (primary) and `gemini-3.5-flash-lite` (fallback) with local rate/consent/App Check/redaction gates and optional `RemoteConfig` pause switch. |
| **Firebase Remote Config (`RemoteConfigHelper`)** | **Active (No-Cost)** | Feature flags & allowlisted free-tier Gemini models only; 12-hour production minimum fetch interval (`43,200s`) protects quota. |
| **Phone SMS OTP (live delivery)** | **Deferred** | Live SMS delivery beyond Console test numbers requires Blaze SMS pricing. Remote Config flag `phone_otp_live_sms_enabled` defaults to `false`. |
| **Cloud Storage for Firebase (Profile Photo upload)** | **Deferred** | Default Cloud Storage buckets on newer projects require Blaze linking. Remote Config flag `profile_photo_upload_enabled` defaults to `false`; LR falls back cleanly to crisp **initials avatars** in UI and RAM. |
| **Cloud Functions (`deleteUserAccountData`)** | **Deferred** | Deployment requires Blaze + Cloud Build billing. Remote Config flag `cloud_functions_deletion_enabled` defaults to `false`; `LrMainViewModel.executeCompleteAccountDeletion()` executes verified client-side recursive Firestore deletion (`CloudUserRepository.deleteAllUserFirestoreData`) + `AuthRepository.deleteCurrentAuthUser()` directly. |
| **Firestore PITR / Automated GCS Backups / Paid Threat-Intel Feeds** | **Deferred** | Not enabled or queried (`threat_intel_enabled = false`). |

---

## 3. Quota & Abuse Prevention Controls

1. Every real-time Firestore collection observer enforces explicit `.limit(...)` caps (`30` notifications, `50` contacts/reports, `100` analyses/checklists/consents).
2. `RemoteConfigHelper` enforces a `43,200s` (12h) fetch interval in release (`300s` in debug).
3. `GeminiSafetyEngine` blocks external AI calls whenever offline, App Check provider is missing, consent is withheld, local-only mode is active, input consists solely of redacted PII placeholders, or `ai_assisted_feature_flag` is disabled.
