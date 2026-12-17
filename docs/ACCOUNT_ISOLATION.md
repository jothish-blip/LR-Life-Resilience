# Account Isolation Architecture — LR (Life & Resilience)

Every LR session enforces strict multi-tenant separation across both Firebase backend storage and Android process memory so that switching users, signing out, or deleting an account leaves **zero cross-user leakage**.

---

## 1. Backend Isolation (`firestore.rules`, `storage.rules`)

- **Path Partitioning**: Every user record sits exclusively beneath `/users/{uid}` in Firestore and `/users/{uid}/profile/` in Cloud Storage.
- **Zero Root Queries**: `allow list: if false` on `/users` ensures no client can query users across tenants.
- **Owner Verification**: Every rule evaluates `request.auth != null && request.auth.uid == uid` and verifies `data.uid == uid` on profile writes.

---

## 2. In-Memory & Compose State Isolation

LR enforces a four-layer client isolation barrier whenever authentication changes (`LrMainViewModel`, `LrAppRoot`):

1. **Monotonic `sessionGeneration` + `isSameSession(originUid, originGen)` (`LR-SEC-004`)**:
   - Incremented inside both `teardownAccountScope()` and `handleAuthUserChanged()`.
   - Every Firestore snapshot listener, avatar cleanup, analysis save, OCR, APK, activity, trusted contact, checklist, report, preference, retention, and profile update checks `isSameSession(originUid, originGen)` before updating `StateFlow` or writing to Firestore.
2. **Cloud Preference Readiness Gate (`LR-SEC-001`)**:
   - `_cloudPreferencesLoaded` resets to `false` alongside `defaultUnloadedPreferences()` in `teardownAccountScope()`, preventing cross-account leakage of AI consent or retention settings and blocking preference-dependent writes until the owning user's preferences finish loading.
3. **Immediate `teardownAccountScope()` on Sign-Out / Switch**:
   - Cancels `activeAnalysisJob` and all `sessionJobs` snapshot collectors.
   - Resets all `StateFlow`s (`_allActivity`, `_recentActivity`, `_trustedContacts`, `_checklistStates`, `_consentRecords`, `_cloudReports`, `_cloudNotifications`, `_cloudProfile`, `_selectedResult`, `_legacySummary`, `_analysisState`, OCR states).
   - Calls `photoManager.clearInMemoryCache()` and purges transient `cacheDir` folders (`apk_inspect`, `ocr_tmp`, `share_tmp`, `ocr_cache`).
4. **Deterministic Firestore Client Termination (`LR-SEC-006`)**:
   - `FirebaseProvider.terminateAndClearFirestoreCache(appContext)` terminates the active Firestore client (with bounded `withTimeoutOrNull(2_000L)`), clears persistence, and resets the singleton handle during sign-out or deletion.
5. **Volatile PII State (`LR-SEC-010`) & Unowned Legacy DB Quarantine (`LR-SEC-009`)**:
   - PII, passwords, OTPs, contacts, and analysis/report payloads use volatile `remember` (not `rememberSaveable`), preventing saved-instance Bundle leakage across process restarts.
   - Unowned legacy Room DBs (`lr_safety_database.db`) enter `QuarantinedUnowned` and can never be uploaded into a newly signed-in user's cloud account.
6. **Compose Tree Keying (`key(session.user.uid)`)**:
   - `LrAppRoot` wraps `PersonalizedOnboardingScreen`, `ProfileLoadFailed`, and the entire authenticated `NavHost` + ViewModel bindings in `key(session.user.uid)`, forcing Compose to dispose screen-local `remember` state and start a clean backstack on every UID change.
