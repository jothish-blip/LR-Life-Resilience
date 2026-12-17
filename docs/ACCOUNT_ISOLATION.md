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

1. **Monotonic `sessionGeneration` + `activeUid`**:
   - Incremented inside both `teardownAccountScope()` and `handleAuthUserChanged()`.
   - Every Firestore snapshot listener, avatar download, analysis save callback (`onSaveResult`), and legacy DB check verifies `sessionGeneration.get() == gen && activeUid == uid` before updating any `StateFlow` or writing to Firestore.
2. **Immediate `teardownAccountScope()` on Sign-Out / Switch**:
   - Cancels `activeAnalysisJob` and all `sessionJobs` snapshot collectors.
   - Resets all `StateFlow`s (`_allActivity`, `_recentActivity`, `_trustedContacts`, `_checklistStates`, `_consentRecords`, `_cloudReports`, `_cloudNotifications`, `_cloudProfile`, `_selectedResult`, `_legacySummary`, `_analysisState`, OCR states).
   - Calls `photoManager.clearInMemoryCache()` to discard the active `ImageBitmap` and clears transient `cacheDir` folders (`apk_inspect`, `ocr_tmp`, `share_tmp`, `ocr_cache`).
3. **Volatile Firestore Memory Cache Purge**:
   - Because `FirebaseProvider.firestore()` uses `MemoryCacheSettings`, calling `FirebaseProvider.clearFirestoreMemoryCache(appContext)` resets SDK memory state with zero lingering SQLite rows on disk.
4. **Compose Tree Keying (`key(session.user.uid)`)**:
   - `LrAppRoot` wraps both `PersonalizedOnboardingScreen` and the entire authenticated `NavHost` + ViewModel bindings in `key(session.user.uid)`, forcing Compose to dispose all screen-local `remember` / `rememberSaveable` states and start a clean navigation backstack on every UID change.
