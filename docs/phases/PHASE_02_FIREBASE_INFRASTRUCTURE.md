# LR-P02 — Phase 02: Complete Firebase Infrastructure Report

**Phase:** `LR-P02` (Phase 02 — Complete Firebase Infrastructure, building on Workstream Zero & LR-C02)  
**Target Project:** `gen-lang-client-0489032990` (Project Number `366025025785`, `com.aistudio.liferesilience.lrwqvm`)

---

## 1. Zero-Cost Policy & Provisioning Verification

- **Billing Status**: Operated strictly under AI Studio's Google-managed no-cost Firebase arrangement (`firestore` + `ai_logic`, single named database `ai-studio-android-lr-817b442a-fef0-47ef-acc1-e9dc0bd794ad`). No Cloud Billing account was linked and no Blaze plan upgrade was triggered. *(Owner should verify zero billing linkage directly in Firebase Console > Usage and billing before external release.)*
- **Blaze-Excluded Services Properly Deferred & Gated**:
  - Live Phone SMS OTP delivery (`phone_otp_live_sms_enabled = false`)
  - Cloud Storage profile avatar upload (`profile_photo_upload_enabled = false`; LR renders clean initials avatars)
  - Cloud Functions `deleteUserAccountData` callable (`cloud_functions_deletion_enabled = false`; LR executes verified client recursive Firestore + Auth deletion)

---

## 2. Phase 01 Security Remediation & Infrastructure Closure

1. `LrRepository.protectAtRest()`: Plaintext fallback completely removed (`toEntityFailClosed()` omits raw artifacts on crypto failure).
2. `DisabledCloudSyncGateway`: All 4 operations return `Result.failure(UnsupportedOperationException(...))` (`Phase02InfrastructureTest` verified).
3. Legacy `lr_safety_database.db`: Never auto-migrated on startup; stays quarantined until explicit authenticated consent (`LegacyRoomMigrationManager`).
4. `AppCheckHelper`: Separates `isProviderInstalled` from `tokenAttestationVerified`, installs `DebugAppCheckProviderFactory` (debug) / `RecaptchaAppCheckProviderFactory` (release), and logs zero secrets.
5. `RemoteConfigHelper`: Added `com.google.firebase:firebase-config` via BoM `35.1.0` with safe defaults, 12-hour prod fetch throttle, free-tier model allowlist, banner sanitization, and strict security-override immunity (cannot disable redaction, App Check, UID isolation, or rules).
6. **Approved Authentication Setup (`AuthRepository.kt`)**:
   - **Active**: Google Sign-In (`CredentialManager` + SHA-1 + Web OAuth client) + Email/Password (`password` with `email_verified == true` enforced in Firestore rules).
   - **Debug-Emulator Only**: Phone SMS OTP (`BuildConfig.DEBUG && FirebaseProvider.isAuthEmulatorConfigured()`); live SMS excluded under Spark policy.
   - **Removed / Prohibited**: Microsoft (`microsoft.com`), Email-Link (`emailLink`), and Anonymous Auth (`0` occurrences verified).
7. **Hardened Firestore Rules (`firestore.rules`)**:
   - Added `isEmailVerifiedIfPasswordProvider()` enforcing `email_verified == true` for `password` provider accounts.
   - Added `isAccountNotDeleting(uid)` blocking subcollection writes and profile edits when `users/{uid}.accountStatus == 'DELETING'`, while preserving owner `delete` permissions.
   - Enforced `<= request.time` timestamp upper bounds on `createdAt`/`updatedAt`, optional adult `age` `18..120`, orphaned subcollection rejection (`getAfter(...)` for atomic onboarding `WriteBatch`), and deployed live to `ai-studio-android-lr-817b442a-fef0-47ef-acc1-e9dc0bd794ad` via `DeployRules` RPC.
8. **Emulator / Release Separation & Quota Bounds**:
   - `FirebaseProvider` enforces `MemoryCacheSettings` (disk SQLite disabled), `terminateAndClearFirestoreCache()` cleanup on sign-out/deletion, `BuildConfig.DEBUG`-only emulator guard, and `.limit(...)` caps (`30`–`100`) on every `CloudUserRepository` listener and prune query.

---

## 3. Verified Infrastructure & Test Summary

- `FIRESTORE_EMULATOR_HOST="127.0.0.1:8085" node --test firestore.test.js`: **22/22 tests passed, 0 failed**
- `DeployRules` RPC to live database: **Succeeded**
- `./gradlew :app:testDebugUnitTest --console=plain`: **63/63 Android tests passed, 0 failed, 0 skipped**
- `./gradlew :app:assembleDebug :app:lintDebug --console=plain`: **BUILD SUCCESSFUL (0 Lint errors)**
- Static security scan (`signInAnonymously`, `microsoft.com`, `emailLink`, `deleteUserAccountData`, `PersistentCacheSettings`): **0 violations in `app/src/main/`**

---

## 4. Phase 03 Completion Handoff

Completed in **`LR-P03`** (`docs/phases/PHASE_03_AUTHENTICATION.md`). Owner manual checklist in `docs/AUTHENTICATION_MANUAL_TEST_GUIDE.md` covers confirming Email/Password activation in Firebase Console, Spark billing verification, and interactive device testing.
