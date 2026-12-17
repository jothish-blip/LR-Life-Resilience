# Legacy Local Data Migration — LR (Life & Resilience)

Users upgrading from pre-cloud LR releases (`Phase 01` / Room `lr_safety_database.db`) may have existing local analysis records, trusted contacts (`AndroidKeyStore` AES-256-GCM or legacy `jvm:v1:`), checklist items, or consent entries on device storage. LR handles these upgrades via **explicit authenticated user consent** (`data/repository/LegacyRoomMigrationManager.kt`).

---

## 1. Anti-Auto-Migration Guarantee

- Silent startup migration (`migrateLegacyTrustedContacts()` on init) was permanently removed in Workstream Zero.
- `LegacyRoomMigrationManager.hasLegacyDatabaseFile()` checks `appContext.getDatabasePath("lr_safety_database.db").exists()` **before** touching Room, ensuring clean installs never create or open a local SQLite database.
- Records on a shared or upgraded device are never automatically linked to the next account that logs in.

---

## 2. Explicit Consent Flow (`LegacyMigrationDialog`)

Once a signed-in user has completed onboarding (`AuthSessionState.AuthenticatedOnboardingComplete`), `LrMainViewModel.checkLegacyLocalDataOnce()` inspects `lr_safety_database.db` on `Dispatchers.IO`. If `summary.hasLegacyData` is true, `LrAppRoot` displays `LegacyMigrationDialog` with exact item counts and two explicit actions:

1. **Confirm & Upload to My Account (`migrateLegacyDataWithConsent`)**:
   - Reads legacy analyses, decrypts/unpacks contacts (`CryptoManager` AES-256-GCM), checklists, and consents.
   - Uploads sanitized records to `users/{uid}/...` via `CloudUserRepository.uploadMigratedLegacyRecords()`.
   - **Fail-Safe Atomicity**: Local Room DB (`lr_safety_database.db`, `-wal`, `-shm`) and legacy `lr_preferences.preferences_pb` are wiped **only if** cloud upload succeeds. If upload fails (`MigrationFailedPreservingLocal`), local records remain intact for retry.
2. **Delete Legacy Data Without Uploading (`deleteLegacyDataWithoutUpload`)**:
   - Permanently deletes `lr_safety_database.db`, `-wal`, `-shm`, and `lr_preferences.preferences_pb` without uploading any record to Firestore.

Both paths are covered by `Cycle02AuthAndCloudTest`.
