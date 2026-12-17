# Account Deletion Architecture — LR (Life & Resilience)

LR provides verified, permanent, end-to-end account deletion across UI (`AccountDeletionScreen`), Android ViewModel orchestration (`LrMainViewModel.executeCompleteAccountDeletion()`), privileged server Cloud Functions (`functions/src/index.ts`), and client-verified fallback cleanup.

---

## 1. User Safeguards & Recent Reauthentication

1. **Explicit `DELETE` Keyword Confirmation (`AccountDeletionScreen`)**:
   - Displays a clear inventory of permanently deleted cloud data (profile, preferences, analysis history, trusted contacts, checklists, consent logs, reports, notifications, avatar photo, and Firebase Auth account).
   - The execute CTA (`account_delete_execute_button`) stays disabled until the user types exact `DELETE`. (Verified in `LrComposeUiTest`).
2. **Recent Login Enforcement**:
   - If the active session exceeds the recent-login threshold (`ERROR_REQUIRES_RECENT_LOGIN` on client or `auth_time > 300s` on the Cloud Function), LR displays `ReauthenticationDialog` supporting Google, Password, or Phone OTP reauthentication before retrying automatically.

---

## 2. Two-Tier Verified Execution Pipeline

### Tier 1 — Privileged Server Callable (`deleteUserAccountData`)
Defined in `functions/src/index.ts` (`enforceAppCheck: true`, requires Firebase Blaze plan deployment):
1. Validates `request.auth?.uid` and `auth_time` <= 300s (`failed-precondition` if stale).
2. Calls `db.recursiveDelete(db.collection("users").doc(uid))` on named Firestore DB `ai-studio-android-lr-817b442a-fef0-47ef-acc1-e9dc0bd794ad`.
3. Deletes all Cloud Storage files under prefix `users/{uid}/`.
4. Calls `admin.auth().revokeRefreshTokens(uid)` and `admin.auth().deleteUser(uid)` idempotently.

### Tier 2 — Verified Client Fallback (Active Automatically When Callable Unavailable)
If the Cloud Function has not been deployed (e.g., Spark plan):
1. **Step 1**: Deletes profile avatar (`ProfilePhotoManager.deleteAvatar`) and executes `CloudUserRepository.deleteAllUserFirestoreData(uid)` across all 7 subcollections (`analyses`, `preferences`, `trustedContacts`, `safetyChecklists`, `consents`, `reports`, `notifications`) plus `/users/{uid}`. Any failure aborts honestly with `AccountDeletionStatus.Failed` and restores the session rather than claiming success.
2. **Step 2**: Executes `AuthRepository.deleteCurrentAuthUser()`. `FirebaseAuthRecentLoginRequiredException` transitions cleanly into `AccountDeletionStatus.RequiresReauthentication`.
3. **Step 3**: Inside `NonCancellable`, removes any legacy local DB, calls `teardownAccountScope()`, `FirebaseProvider.clearFirestoreMemoryCache()`, and `authRepository.signOutCompletely()`, transitioning cleanly to `AuthSessionState.Unauthenticated`.
