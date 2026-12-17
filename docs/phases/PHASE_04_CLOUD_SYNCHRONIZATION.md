# LR-C02 — Phase 04: Cloud Data & Synchronization Report

**Cycle / Phase:** `LR-C02` — Phase 04  
**Primary Modules:** `data/model/CloudModels.kt`, `data/remote/CloudUserRepository.kt`, `data/local/DevicePreferencesRepository.kt`, `data/repository/LegacyRoomMigrationManager.kt`, `core/navigation/LrAppRoot.kt`, `features/common/LrMainViewModel.kt`

---

## 1. Cloud-First Data Architecture

1. **Authoritative Cloud Store (`CloudUserRepository`)**:
   - Real-time `snapshots(MetadataChanges.INCLUDE)` streams and CRUD across all user collections (`users/{uid}`, `preferences/main`, `analyses`, `trustedContacts`, `safetyChecklists`, `consents`, `reports`, `notifications`) inside named Firestore DB `ai-studio-android-lr-817b442a-fef0-47ef-acc1-e9dc0bd794ad`.
   - `MemoryCacheSettings` disables Firestore offline SQLite persistence so authenticated data resides strictly in memory during active sessions.
   - `CloudAnalysisRecord.toCreateMap` and `CloudIncidentReport.toCreateMap` unconditionally apply `SanitizationPolicy.FUTURE_CLOUD_SYNC` before every write and exclude `@DocumentId` `id` keys to match strict `firestore.rules`.
2. **Account Isolation (`LrAppRoot`, `LrMainViewModel`)**:
   - Compose `key(session.user.uid)` resets full UI & navigation state on any UID switch.
   - Monotonic `sessionGeneration` and `activeUid` guards drop stale emissions/callbacks, while `teardownAccountScope()` cancels all listeners, resets all `StateFlow`s, purges temp directories, clears RAM avatars, and wipes Firestore memory cache.
3. **Device-Only Preferences (`DevicePreferencesRepository`)**:
   - Stores strictly non-identifying `themeMode` and `language` shell defaults in `lr_device_only_preferences`.
4. **Explicit-Consent Legacy Migration (`LegacyRoomMigrationManager`)**:
   - Only inspects `lr_safety_database.db` when the file already exists on disk; never auto-associates legacy data silently. Authenticated owners confirm uploading & wiping or deleting without upload via `LegacyMigrationDialog`.

---

## 2. Verification Summary

- `Cycle02AuthAndCloudTest`: Confirms `CloudAnalysisRecord` / `CloudIncidentReport` redaction & `@DocumentId` exclusion, `CloudTrustedContact` / `CloudUserProfile` schema parity, `DevicePreferencesRepository` isolation, and non-upload legacy DB deletion.
- Static code check (`grep` across `app/src/main/`): **0** `signInAnonymously`, default-DB `FirebaseFirestore.getInstance()`, or `PersistentCacheSettings` usages.
- Full Android suite (`48/48` tests), Debug APK assembly (`:app:assembleDebug`), and Android Lint (`:app:lintDebug`, `0` errors) all passed.
