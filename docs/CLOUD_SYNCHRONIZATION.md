# Cloud Synchronization — LR (Life & Resilience)

LR operates on a **cloud-first, single named Firestore database** architecture with disk persistence disabled (`MemoryCacheSettings`).

---

## 1. Sync Engine (`CloudUserRepository` + `LrMainViewModel`)

- **Named Database Binding**: `FirebaseProvider.firestore(context)` binds strictly to `ai-studio-android-lr-817b442a-fef0-47ef-acc1-e9dc0bd794ad` (`R.string.firestore_database_id`) with `MemoryCacheSettings` enabled.
- **Real-Time Listeners**: On authenticated session activation (`attachAccountScopedListeners`), `LrMainViewModel` attaches `snapshots(MetadataChanges.INCLUDE)` Flow collectors scoped to the active `uid` and `sessionGeneration` across:
  1. `users/{uid}` (Profile)
  2. `users/{uid}/preferences/main` (Settings + Retention pruning trigger)
  3. `users/{uid}/analyses` (`orderBy("analysisTimestamp", DESCENDING).limit(100)`)
  4. `users/{uid}/trustedContacts`
  5. `users/{uid}/safetyChecklists`
  6. `users/{uid}/consents`
  7. `users/{uid}/reports`
  8. `users/{uid}/notifications`

---

## 2. Pre-Sync Sanitization (`SanitizationPolicy.FUTURE_CLOUD_SYNC`)

Before writing any analysis result or cybercrime incident draft to Firestore:
- `CloudAnalysisRecord.toCreateMap(result)` runs every text field and list (`sanitizedTitle`, `summary`, `whyItMatters`, `observedIndicators`, `inferredIndicators`, `recommendedActions`, `verificationSteps`, `limitations`, `evidenceSources`, `extractedArtifacts`, `technicalDetails`) through `InputSanitizer` + `SensitiveDataRedactor` using `SanitizationPolicy.FUTURE_CLOUD_SYNC` (`maskContactIdentifiers = true`), guaranteeing OTPs, banking/UPI PINs, passwords, CVVs, tokens, Aadhaar, and contact numbers never enter cloud records.
- `CloudIncidentReport.toCreateMap(...)` likewise sanitizes incident notes before saving to `users/{uid}/reports`.

---

## 3. Sync Status Reporting (`CloudSyncStatusBanner`)

LR surfaces honest sync state in the UI (`CloudSyncStatusChip` on Home & Profile):
- `SYNCED` — Real-time server snapshot acknowledged.
- `SYNCING` — Initial load or active transaction in flight.
- `OFFLINE_MEMORY_ONLY` — Pending writes or memory-only snapshot while disconnected.
- `PERMISSION_DENIED` — Firestore security rule denied access (surfaces explicit session verification message).
- `ERROR` — Transient network/server failure (`FirebaseProvider.toUserSafeErrorMessage`).

Write operations (`saveUserProfile`, `saveAnalysis`, `savePreferences`, `upsertTrustedContact`, `saveReportDraft`) return explicit `Result<Unit>` and never report success on failure.
