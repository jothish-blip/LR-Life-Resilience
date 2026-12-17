# Firebase Configuration — LR (Life & Resilience)

This document details the provisioned Firebase infrastructure, Remote Config safety gates, and client wiring for LR (`LR-P02`).

---

## 1. Provisioned Project & Client Config

- **Firebase Project ID**: `gen-lang-client-0489032990` (Project Number `366025025785`)
- **Android Application ID**: `com.aistudio.liferesilience.lrwqvm` (`namespace = "com.example"`)
- **Provisioned Products**: `firestore`, `ai_logic` (+ `firebase-config` Remote Config SDK via BoM `35.1.0`)
- **Named Firestore Database ID**: `ai-studio-android-lr-817b442a-fef0-47ef-acc1-e9dc0bd794ad`
- **Config Artifacts**:
  - `app/google-services.json` — Contains Android OAuth client bound to debug keystore SHA-1 (`6e:f8:32:dd:99:80:da:ca:37:07:bc:d0:b4:09:1f:14:ff:47:6a:30`) and Web OAuth client (`366025025785-l1r40ric0nc401815g95i1cffaoj833o.apps.googleusercontent.com`).
  - `app/src/main/res/values/firebase_applet_config.xml` — Provides `firestore_database_id` (`ai-studio-android-lr-817b442a-fef0-47ef-acc1-e9dc0bd794ad`), `recaptcha_site_key` (`6Lf420kuAAAAAGlzFNawx_UW3YuUHAE3qcTxY843`), and Google App / Web OAuth resources.
  - `/firebase.json` — Binds single named Firestore database (`ai-studio-android-lr-817b442a-fef0-47ef-acc1-e9dc0bd794ad`, `firestore.rules`, `firestore.indexes.json`), `storage` (`storage.rules`), `functions` (`functions/`), and local Firestore emulator (`127.0.0.1:8085`).
  - `/firebase-blueprint.json` — Canonical entity & path schema for all Firestore user collections.

---

## 2. Single Named Firestore, Memory-Only Cache & Emulator Guard (`FirebaseProvider`)

All runtime Firebase SDK entry points flow through `com.example.core.firebase.FirebaseProvider`:
- `FirebaseProvider.firestore(context)` resolves `FirebaseFirestore.getInstance(dbId)` using `R.string.firestore_database_id` and configures **`MemoryCacheSettings`** (persistent disk SQLite caching disabled).
- `FirebaseProvider.terminateAndClearFirestoreCache(context)` deterministically terminates the active Firestore client (with bounded `withTimeoutOrNull(2_000L)`) and clears persistence/singleton handles during sign-out or account deletion.
- Default `(default)` database calls (`FirebaseFirestore.getInstance()`, `Firebase.firestore`) and `PersistentCacheSettings` are strictly prohibited across `app/src/main/`.
- `FirebaseProvider.configureEmulatorForDebugOnly(...)` blocks non-debug builds and accepts only loopback hosts (`127.0.0.1`, `localhost`, `10.0.2.2`), never auto-enabling in release builds.

---

## 3. Firebase Remote Config (`RemoteConfigHelper`)

- Managed via `com.google.firebase:firebase-config` (`DEFAULT_VALUES` + 12-hour release fetch interval `43,200s`; `300s` debug).
- **Spark-Safe Feature Flags**:
  - `cloud_sync_enabled = true`, `ai_assisted_feature_flag = true`, `google_auth_enabled = true`, `email_password_auth_enabled = true`
  - `profile_photo_upload_enabled = false` (Storage excluded; monochrome initials avatars)
  - `cloud_functions_deletion_enabled = false` (Functions excluded; verified client recursive Firestore + Auth deletion)
  - `phone_otp_live_sms_enabled = false` (live SMS OTP excluded under zero-cost Spark policy; Phone OTP restricted to debug Auth Emulator only)
- **Security-Override Immunity**: Only allowlisted free-tier Gemini models (`gemini-4-hydrogen`, `gemini-3.5-flash-lite`) are accepted; Remote Config can never disable redaction, App Check, UID isolation, or Firestore security rules.

---

## 4. Firebase App Check & AI Logic

- **`AppCheckHelper`**: Installs `DebugAppCheckProviderFactory` in debug builds and `RecaptchaAppCheckProviderFactory.getInstance(siteKey)` in release builds, keeping `isProviderInstalled` distinct from verified token attestation (`probeTokenAttestation`).
- **Gemini AI Logic**: Uses `Firebase.ai` (`gemini-4-hydrogen` primary, `gemini-3.5-flash-lite` transient fallback) with zero embedded `GEMINI_API_KEY`.

---

## 5. Deployment Status vs. Firebase Console Prerequisites

| Component | Current Status | Notes |
|---|---|---|
| Firebase Project, Named DB, AI Logic, Google Sign-In OAuth, Remote Config SDK | **Provisioned & active (No-Cost)** | Configured in `google-services.json`, `firebase_applet_config.xml`, and `RemoteConfigHelper`. |
| Firestore Security Rules (`firestore.rules`) | **Hardened & Deployed Live** | Deployed to `ai-studio-android-lr-817b442a-fef0-47ef-acc1-e9dc0bd794ad` via `DeployRules`; verified `22/22` on emulator. |
| Email/Password (`password`) | **Active Client Flow (Console toggle verify)** | Zero-cost on Spark; verify Email/Password sign-in provider is toggled ON in Firebase Console. |
| Phone Live SMS OTP, Cloud Storage (`storage.rules`), Cloud Functions (`deleteUserAccountData`) | **Excluded (Zero-Cost Spark Policy)** | Disabled/omitted in production flows; initials avatar, debug-emulator Phone OTP, and verified client deletion active. |
