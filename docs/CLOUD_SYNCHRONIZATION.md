# Cloud Synchronization — LR (Life & Resilience)

LR operates on a **cloud-first, single named Firestore database** architecture with disk persistence disabled (`MemoryCacheSettings`).

---

## 1. Sync Engine (`CloudUserRepository` + `LrMainViewModel`)

- **Named Database Binding**: `FirebaseProvider.firestore(context)` binds strictly to `ai-studio-android-lr-817b442a-fef0-47ef-acc1-e9dc0bd794ad` (`R.string.firestore_database_id`) with `MemoryCacheSettings` enabled.
- **Tombstone & Account Deletion Guards**:
  - Before profile hydration (`handleAuthUserChanged`), `isAccountTombstoned(uid)` queries `/deletionTombstones/{uid}` (`Source.SERVER`). Tombstoned or `accountStatus == "DELETING"` accounts enter `AuthSessionState.AccountDeletionTombstoned` with retry/sign-out controls, blocking stale-session profile recreation.
  - `canDispatchExternalAi` is wired into `UniversalAnalysisCoordinator` to block external Gemini calls when preferences are unloaded or account deletion is active.
- **Real-Time Listeners & Cursor Pagination**: On authenticated session activation (`attachAccountScopedListeners`), `LrMainViewModel` attaches `snapshots(MetadataChanges.INCLUDE)` Flow collectors scoped to the active `uid` and `sessionGeneration` across:
  1. `users/{uid}` (Profile — switches to tombstoned state if `DELETING`)
  2. `users/{uid}/preferences/main` (Settings + once-per-session `hasRunSessionRetentionPrune` retention cleanup trigger)
  3. `users/{uid}/analyses` (`orderBy("analysisTimestamp", DESCENDING).limit(50)`, optionally filtered with `whereEqualTo("saved", true)` when `savedOnlyFilter` is enabled; cursor pagination via `fetchMoreAnalyses(..., afterSnapshot, limit = 50L)` merges cleanly into `allActivity`; `toCreateMap` vs `toUpdateMap` preserves immutable `createdAt` & `analysisTimestamp`; `pruneExpiredAnalyses` paginates `Source.SERVER` batches of `100` while preserving `saved == true`)
  4. `users/{uid}/trustedContacts` (`limit(50)`)
  5. `users/{uid}/safetyChecklists` (`limit(100)`)
  6. `users/{uid}/consents` (`limit(100)`)
  7. `users/{uid}/reports` (`limit(50)` — saved incident drafts CRUD)
  8. `users/{uid}/notifications` (`limit(30)` — wired to `LrNotificationsSheet` + `HomeScreen` unread badge for read toggle & deletion)
- **Sign-Out & Notification Cleanup**: `teardownAccountScope()` and `signOut()` cancel scheduled WorkManager reminders and system notifications (`LrNotificationHelper.clearAccountNotifications(context)`), reset pagination/stream banners/operation state, purge temp cache, and deterministically terminate/clear the Firestore memory cache (`executeTerminateAndClear` with explicit timeout & failure reporting).

---

## 2. Pre-Sync Sanitization & Privacy Defaults (`SanitizationPolicy.FUTURE_CLOUD_SYNC`)

- **Opt-In History Default**: Onboarding Step 5 (`onboarding_save_history_switch`) and `PersonalizedOnboardingDraft.saveAnalysisHistory` default to `false` for privacy; users explicitly opt in to save sanitized analysis summaries to Firestore.
- Before writing any analysis result or cybercrime incident draft to Firestore:
  - `CloudAnalysisRecord.toCreateMap(result)` and `toUpdateMap(result)` run every text field and list (`sanitizedTitle`, `summary`, `whyItMatters`, `observedIndicators`, `inferredIndicators`, `recommendedActions`, `verificationSteps`, `limitations`, `evidenceSources`, `extractedArtifacts`, `technicalDetails`) through `InputSanitizer` + `SensitiveDataRedactor` using `SanitizationPolicy.FUTURE_CLOUD_SYNC` (`maskContactIdentifiers = true`), guaranteeing OTPs, banking/UPI PINs, passwords, CVVs, tokens, Aadhaar, and contact numbers never enter cloud records.
  - `CloudIncidentReport.toCreateMap(...)` and `toUpdateMap(...)` likewise sanitize incident notes and delete blank `referenceNumber` fields (`FieldValue.delete()`) during edits in `users/{uid}/reports`.
  - `CloudUserProfile.toProfileDetailsUpdateMap(...)` and `toClearAvatarUpdateMap()` use `FieldValue.delete()` for cleared optional attributes instead of persisting `null` keys.

---

## 3. Sync Status & Operation Feedback (`CloudSyncStatusBanner` & `CloudOperationState`)

LR surfaces honest multi-stream sync priority via `CloudSyncMetadataResolver.resolveSnapshotBanner(...)` and `combineBanners(...)` across **all 8** listeners (`CloudSyncStatusChip` on Home & Profile):
- `PERMISSION_DENIED` — Firestore security rule denied access (highest alert priority).
- `SESSION_EXPIRED` — Unauthenticated / revoked token state requiring fresh sign-in.
- `RETRY_REQUIRED` — Bounded `10s` write timeout or offline write (`SyncStatus.RETRY_REQUIRED` on `AnalysisResult` + `result_cloud_save_error_banner` on `AnalysisResultScreen` / `ActivityScreen`).
- `ERROR` — Transient network/server failure (`FirebaseProvider.toUserSafeErrorMessage`).
- `OFFLINE_MEMORY_ONLY` — Pending writes or memory-only snapshot while disconnected.
- `SYNCING` — Initial load or active online transaction with pending writes.
- `CONFLICT_RECOVERED` — Post-conflict reconciliation recovery notice.
- `SYNCED` — Real-time server snapshot acknowledged.

Per-action feedback uses `sealed interface CloudOperationState` (`Idle`, `Saving`, `Succeeded`, `PermissionDenied`, `SessionExpired`, `NetworkUnavailable`, `Failed`) with rollback on optimistic preference and atomic `WriteBatch` consent+preference updates (`updateConsentAndPreferenceAtomically`), and explicit `Result` callbacks for report draft create/update/delete (`CybercrimeReportingScreen`).
