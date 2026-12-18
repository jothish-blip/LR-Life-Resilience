# LR-P04 — Phase 04: Cloud Data, Synchronization & Account Isolation Report

**Cycle / Phase:** `LR-P04` — Phase 04  
**Primary Modules:** `data/model/CloudModels.kt`, `data/remote/CloudUserRepository.kt`, `core/authentication/AuthModels.kt`, `core/common/NotificationHelper.kt`, `domain/analysis/UniversalAnalysisCoordinator.kt`, `core/navigation/LrAppRoot.kt`, `features/common/LrMainViewModel.kt`, `features/onboarding/PersonalizedOnboardingScreen.kt`, `features/analyze/AnalysisResultScreen.kt`, `features/activity/ActivityScreen.kt`, `features/reporting/CybercrimeReportingScreen.kt`, `features/profile/ProfileAndAvatarScreens.kt`, `/firestore.rules`, `/firestore.test.js`, `/firebase-blueprint.json`

---

## 1. Cloud-First Data Architecture & Synchronization

1. **Authoritative Cloud Store (`CloudUserRepository`)**:
   - Real-time `snapshots(MetadataChanges.INCLUDE)` streams and CRUD across all 8 user-scoped paths (`users/{uid}`, `preferences/main`, `analyses`, `trustedContacts`, `safetyChecklists`, `consents`, `reports`, `notifications`) inside the single named Firestore DB `ai-studio-android-lr-817b442a-fef0-47ef-acc1-e9dc0bd794ad` (`MemoryCacheSettings` only; zero persistent SQLite Firestore cache).
   - **Cursor Pagination & Saved Filter**: `observeAnalyses(uid, limit = 50L, savedOnly)` pairs with `fetchMoreAnalyses(uid, afterSnapshot, savedOnly, limit = 50L)` (`Source.SERVER`) and `mergeAnalysisPages` in `LrMainViewModel`. `ActivityScreen` exposes `"Saved only"` (`activity_saved_only_chip`), `"Load older records"` (`activity_load_more_button`), retry handling (`activity_retry_load_more_button`), and dismissible operation status banners.
   - **Partial Field Updates & `FieldValue.delete()`**: `CloudUserProfile.toProfileDetailsUpdateMap(...)`, `toClearAvatarUpdateMap()`, `CloudUserRepository.updatePreferenceFields(...)`, and `CloudIncidentReport.toUpdateMap(...)` update only modified fields and remove cleared optional attributes using `FieldValue.delete()` rather than writing `null` keys.
   - **Atomic Consent + Preference Batching**: `updateConsentAndPreferenceAtomically(...)` updates `preferences/main`, `users/{uid}.aiConsentGranted` (for `EXTERNAL_GEMINI_AI`), and `consents/{consentId}` in one `WriteBatch`, with ViewModel rollback on failure.
   - **Sanitized Incident Report Draft CRUD**: `CybercrimeReportingScreen` supports creating, editing in-place, and deleting saved private incident drafts (`users/{uid}/reports`), redacting OTPs/PINs/contact identifiers via `SanitizationPolicy.FUTURE_CLOUD_SYNC` on every create and update.
   - **Bounded Writes & Retry Surfaces**: `persistAnalysisFromCoordinator` checks connectivity, session ownership, and non-deleting status with a `10_000L` timeout; offline or timed-out writes surface `SyncStatus.RETRY_REQUIRED` + `result_cloud_save_error_banner` on `AnalysisResultScreen` without blocking analysis output.
2. **Privacy-First Opt-In & Account Isolation (`LrAppRoot`, `LrMainViewModel`)**:
   - **History Opt-In Default**: `PersonalizedOnboardingDraft.saveAnalysisHistory` and onboarding Step 5 (`onboarding_save_history_switch`) default to `false` so new accounts opt in explicitly before storing sanitized history.
   - **Deletion Tombstone Lock**: `isAccountTombstoned(uid)` (`Source.SERVER`) and `DELETING` profile guards route tombstoned sessions into `AuthSessionState.AccountDeletionTombstoned` with Auth-deletion retry and sign-out controls. `deleteAllUserFirestoreData(uid)` idempotently creates `/deletionTombstones/{uid}` before removing `/users/{uid}`.
   - **Session Teardown & Notification Hygiene**: `teardownAccountScope()` and `signOut()` cancel WorkManager reminder work and active notifications (`LrNotificationHelper.clearAccountNotifications(context)`), reset pagination/operation state, purge temp dirs, clear RAM avatars, and terminate/clear the Firestore memory cache.
   - **AI Dispatch Guard**: `UniversalAnalysisCoordinator` checks `canDispatchExternalAi` before invoking remote Gemini inference.

---

## 2. Hardened Security Rules & Live Deployment

- **`/firestore.rules`** (synced with `/firebase-blueprint.json`):
  - Enforces `!exists(/databases/$(database)/documents/deletionTombstones/$(uid))` on `/users/{uid}` `create`.
  - Orders static validation (`isOwnerVerified`, `isValidId`, `isValid[Entity]`) before DB lookups (`exists`/`getAfter`).
  - Adds strict enum allowlists (`contentType`, `assessment`, `processingMode`, `syncStatus`) and `isStringList(..., maxLen)` element checks on `analyses`.
  - Locks `analysisTimestamp` immutable on `analyses` updates, `addedAt` immutable on `trustedContacts` updates, and `title`/`body`/`category`/`schemaVersion`/`createdAt` immutable on `notifications` updates (`affectedKeys().hasOnly(['read'])`).
- Deployed verified rules live via `DeployRules` RPC (`fax.DeployRules`).

---

## 3. Verification Summary

- **Live Rules Deployment (`fax.DeployRules`)**: **Succeeded**.
- **Phase 04 Closeout Addendum (completed in `LR-P05`)**:
  - `FirebaseProvider.terminateAndClearFirestoreCache` now fails closed on termination/cleanup timeouts (`executeTerminateAndClear`) and uses a direct `Task` executor in `awaitResult()` to avoid main-looper deadlocks.
  - All 8 real-time listeners classify `SYNCING`, `OFFLINE_MEMORY_ONLY`, `SYNCED`, and error states via `CloudSyncMetadataResolver.resolveSnapshotBanner(...)` and `toStreamError(...)`.
  - Separated `CloudAnalysisRecord.toCreateMap` vs `toUpdateMap` (`updatedAt` only) + `createAnalysis`/`updateAnalysis`/`saveAnalysis` so immutable `createdAt`/`analysisTimestamp` are preserved on updates, and rewrote `pruneExpiredAnalyses` with paginated `Source.SERVER` batches (`PAGE_SIZE = 100`) preserving `saved == true`.
  - Latest combined verification: **81/81 Android unit/Robolectric/Compose UI tests**, **29/29 Firestore emulator rules tests**, **BUILD SUCCESSFUL**, and **0 Lint errors**.
