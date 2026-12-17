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

| Mechanism | LR-P02 Policy | Enforcement |
|---|---|---|
| **Firestore Offline SQLite Cache (`PersistentCacheSettings`)** | **Prohibited** | `FirebaseProvider.firestore()` enforces `MemoryCacheSettings.newBuilder().build()`; verified by static scan (`0` violations). |
| **Room Database (`lr_safety_database.db`)** | **Deprecated / Migration-Only** | Never opened or recreated unless `lr_safety_database.db` already exists from a pre-cloud install. Automatically wiped after consented upload or explicit decline (`LegacyRoomMigrationManager`). |
| **Legacy `UserPreferencesRepository` (`lr_preferences`)** | **Deprecated / Wiped on Migration** | Contains legacy booleans from pre-cloud builds; deleted cleanly once migrated or declined. |
| **Profile Avatar Disk Caching** | **Prohibited** | `ProfilePhotoManager` decodes, crops, strips EXIF, and caches `ImageBitmap` strictly in RAM (`StateFlow`), never writing avatars to `cacheDir` or disk image loaders; Storage uploads are deferred on Spark tier. |
| **Remote Config Cache (`RemoteConfigHelper`)** | **Non-PII Flags Only** | Stores only feature availability booleans, allowlisted free Gemini model names, and non-PII banner strings; holds zero user data or secrets. |
| **Device Cloud / ADB Backups** | **Blocked** | `AndroidManifest.xml` enforces `android:allowBackup="false"` with explicit exclusions in `backup_rules.xml` and `data_extraction_rules.xml`. |
| **Temporary Inspection Files** (`apk_inspect`, `ocr_tmp`, `share_tmp`, `ocr_cache`) | **Transient Only** | Bounded to `cacheDir`, swept per operation and purged on `teardownAccountScope()`. |
