# Local Storage Policy — LR (Life & Resilience)

LR enforces a **strict zero-user-data local persistence policy**: all authenticated user data lives in Cloud Firestore (`MemoryCacheSettings`) and RAM caches only, never in device SQLite databases, files, or SharedPreferences.

---

## 1. Strictly Permitted On-Device Data

Only two non-identifying UI shell preferences are stored locally via `DevicePreferencesRepository` (`lr_device_only_preferences`):
- `themeMode` (`LIGHT`, `DARK`, `SYSTEM`)
- `language` (`en`, `te`, `hi`)

These defaults ensure the pre-authentication welcome screen renders in the user's preferred visual contrast and language immediately on startup without storing UIDs, emails, phone numbers, names, analyses, contacts, checklists, or consents.

---

## 2. Prohibited On-Device Persistence

| Mechanism | LR-P03 Policy | Enforcement |
|---|---|---|
| **Firestore Offline SQLite Cache (`PersistentCacheSettings`)** | **Prohibited** | `FirebaseProvider.firestore()` enforces `MemoryCacheSettings.newBuilder().build()` and `terminateAndClearFirestoreCache()` terminates/clears the client deterministically on sign-out and deletion. |
| **Room Database (`lr_safety_database.db`)** | **Quarantined / Migration-Only** | Never opened or recreated unless `lr_safety_database.db` already exists from a pre-cloud install. Verifies ownership metadata; unowned DBs enter `QuarantinedUnowned` (delete-only, never uploaded). `purgeLegacyLocalStores` uses `LrDatabase.closeAndResetInstance()`. |
| **Saved-Instance Bundles (`rememberSaveable`) for PII** | **Prohibited** | Passwords, confirm passwords, OTPs, emails, personal names, locations, contacts, analysis payloads, and decoded QR payloads strictly use volatile `remember` (`LR-SEC-010`). |
| **Analysis Drafts (`AnalysisDraftStore`)** | **Volatile RAM Only** | Drafts live strictly in volatile `LrMainViewModel` memory scoped to `(uid, sessionGeneration)` and clear on sign-out or account deletion; `AnalysisDraftStore.purgeLegacyDraftFiles()` wipes any legacy `lr_encrypted_drafts` / `drafts_v1_*` files on startup. |
| **Navigation Arguments (`LrRoutes`)** | **No Free-Text PII** | `AnalyzeRoute` and `CybercrimeReportRoute` carry no free-text message/summary parameters; handoffs use session-gated volatile `LrMainViewModel` flows cleared on teardown. |
| **Legacy `UserPreferencesRepository` (`lr_preferences`)** | **Deprecated / Wiped on Purge** | Contains legacy booleans from pre-cloud builds; deleted cleanly during legacy wipe. |
| **Profile Avatar Disk Caching** | **Prohibited** | Initials avatars render cleanly without Storage or disk image loaders; `ProfilePhotoManager.clearInMemoryCache()` clears any in-memory bitmap immediately. |
| **Remote Config Cache (`RemoteConfigHelper`)** | **Non-PII Flags Only** | Stores only feature availability booleans, allowlisted free Gemini model names, and non-PII banner strings; holds zero user data or secrets. |
| **Device Cloud / ADB Backups** | **Blocked** | `AndroidManifest.xml` enforces `android:allowBackup="false"` with explicit exclusions in `backup_rules.xml` and `data_extraction_rules.xml`. |
| **Temporary Inspection Files** (`apk_inspect`, `ocr_tmp`, `share_tmp`, `ocr_cache`) | **Transient Only** | Bounded to `cacheDir`, swept per operation and purged on `teardownAccountScope()`. |
