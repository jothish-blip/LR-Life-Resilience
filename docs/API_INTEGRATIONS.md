# API & SDK Integrations — LR (Life & Resilience)

## 1. Firebase Platform & Google Identity Services (`google-services.json`, `firebase_applet_config.xml`)

- **Provisioned Project**: `gen-lang-client-0489032990`
- **Firebase Authentication (`com.google.firebase:firebase-auth`)**:
  - **Google Sign-In**: Jetpack **Credential Manager** (`androidx.credentials:credentials`, `androidx.credentials:credentials-play-services-auth`, `com.google.android.libraries.identity.googleid:googleid`) using `GetSignInWithGoogleOption` and `GetGoogleIdOption` bound to `R.string.default_web_client_id`. Debug APK SHA-1 (`6E:F8:32:DD:99:80:DA:CA:37:07:BC:D0:B4:09:1F:14:FF:47:6A:30`) registered in `app/google-services.json`.
  - **Email & Password**: Registration, sign-in, password reset, email verification gating (`email_verified` enforced in UI & `firestore.rules`; enable in Firebase Console).
  - **Microsoft OAuth (`microsoft.com`)**: Prepared via `OAuthProvider.newBuilder("microsoft.com")` with zero embedded secrets (requires Entra ID app registration + Firebase Console setup).
  - **Email-Link Passwordless Auth**: Prepared via `ActionCodeSettings` and `EmailLinkAuthValidator` with zero discontinued Firebase Dynamic Links (requires Firebase Console Email-Link toggle + verified HTTPS App Link domain).
  - **Phone SMS OTP**: `PhoneAuthProvider` flow prepared with E.164 normalization (`+91` default); live SMS delivery deferred under Spark free-tier policy (`phone_otp_live_sms_enabled = false`).
- **Firebase Remote Config (`com.google.firebase:firebase-config`)**:
  - `RemoteConfigHelper` manages Spark feature gates, 12-hour release fetch cadence (`43,200s`), allowlisted free Gemini model IDs, banner sanitization, and strict security-override immunity.
- **Cloud Firestore (`com.google.firebase:firebase-firestore`)**:
  - Named Enterprise database **`ai-studio-android-lr-817b442a-fef0-47ef-acc1-e9dc0bd794ad`** (`R.string.firestore_database_id`), accessed exclusively through `FirebaseProvider.firestore(context)`.
  - Configured with **`MemoryCacheSettings`** (persistent disk cache disabled), `BuildConfig.DEBUG`-only emulator guard, bounded `.limit(...)` queries, and hardened live-deployed `firestore.rules`.
- **Cloud Storage (`com.google.firebase:firebase-storage`) & Cloud Functions (`com.google.firebase:firebase-functions`)**:
  - Both services are gated **off** by default under LR-P02's Spark zero-cost policy (`profile_photo_upload_enabled = false`, `cloud_functions_deletion_enabled = false`). LR renders initials avatars and runs verified client-side recursive Firestore + Auth deletion (`CloudUserRepository.deleteAllUserFirestoreData` + `AuthRepository.deleteCurrentAuthUser`).
- **Firebase AI Logic (`com.google.firebase:firebase-ai`) & App Check**:
  - Models (`GeminiModelConfig`): `gemini-4-hydrogen` (`ThinkingLevel.LOW`, `25s` timeout) primary; `gemini-3.5-flash-lite` (`ThinkingLevel.MINIMAL`, `35s` timeout) transient fallback.
  - Gated by **Firebase App Check (`AppCheckHelper`)**: `DebugAppCheckProviderFactory` (debug only) and `RecaptchaAppCheckProviderFactory` with `R.string.recaptcha_site_key` (release), plus separate `tokenAttestationVerified` probing and Remote Config `ai_assisted_feature_flag`. Zero client `GEMINI_API_KEY` secrets.

---

## 2. On-Device ML Kit & CameraX

- **Barcode / QR Scanning**: `com.google.mlkit:barcode-scanning` (`17.3.0`) + `androidx.camera:camera-*` (`1.5.0`) + Android Photo Picker `content://` image decoding (`100%` on-device).
- **Screenshot OCR**: `com.google.mlkit:text-recognition` (`16.0.1`) running `100%` on-device over `content://` URIs bounded to `12,000 px` max edge / `50M` pixels.

---

## 3. Android Platform APIs

- **Shell Preferences**: Jetpack DataStore Preferences (`lr_device_only_preferences`) for non-user `themeMode` & `language` only.
- **Legacy Upgrade Inspection**: Room (`2.7.0`, DB v2 with `MIGRATION_1_2`) + `AndroidKeyStore` AES-256-GCM (`CryptoManager`) invoked strictly by `LegacyRoomMigrationManager` only when a pre-cloud `lr_safety_database.db` file already exists on disk.
- **App/APK Audit**: Android `PackageManager` (`getInstalledApplications`, `getPackageInfo`, `getPackageArchiveInfo`) over `content://` streams checked for ZIP `PK\x03\x04` headers and a `150 MB` limit.
- **Voice Guidance**: Android `TextToSpeech` for emergency safety playbooks.
- **Cybercrime Links**: Standard `ACTION_DIAL` (`tel:1930`) and `ACTION_VIEW` (`https://cybercrime.gov.in`, `https://sancharsaathi.gov.in`) on explicit user tap.

---

## 4. External Threat-Intelligence Feeds (Locked Off)

LR does **not** fabricate external reputation API responses. The `External reputation checks` toggle in Settings remains disabled (`checked = false, enabled = false`) until a dedicated backend reputation proxy is integrated.
