# Account Deletion Architecture — LR (Life & Resilience)

LR provides verified, permanent, end-to-end account deletion across UI (`AccountDeletionScreen`), Android ViewModel orchestration (`LrMainViewModel.executeCompleteAccountDeletion()`), and verified client-side recursive Firestore + Auth + cache wipe (Cloud Functions remain excluded under the strict zero-cost Spark policy).

---

## 1. User Safeguards & Pre-Mutation Recent Reauthentication (`LR-SEC-002`)

1. **Explicit `DELETE` Keyword Confirmation (`AccountDeletionScreen`)**:
   - Displays a clear inventory of permanently deleted cloud data (profile, preferences, analysis history, trusted contacts, checklists, consent logs, reports, notifications, and Firebase Auth account) plus a transparent **Spark-tier session token-expiry notice** (explaining that Admin refresh-token revocation requires Blaze Cloud Functions, so any secondary logged-in devices cannot write after Firestore deletion and lose tokens on expiry).
   - The execute CTA (`account_delete_execute_button`) stays disabled until the user types exact `DELETE` (stored in volatile `remember`, never `rememberSaveable`). Verified in `LrComposeUiTest`.
2. **Pre-Mutation Recent Login Check (`hasRecentAuthentication(300L)`)**:
   - `LrMainViewModel.executeCompleteAccountDeletion()` checks `authRepository.hasRecentAuthentication(300L)` **before** marking `/users/{uid}` as `DELETING` or deleting any cloud document (`LR-SEC-002`).
   - If the session is older than 5 minutes (or Firebase throws `ERROR_REQUIRES_RECENT_LOGIN`), LR prompts `ReauthenticationDialog` (Google or Email/Password; debug-emulator Phone OTP) before retrying cleanly.

---

## 2. Verified Deletion Execution Pipeline

1. **Step 1 (`deleteAllUserFirestoreData`)**: Marks `/users/{uid}` with `accountStatus = "DELETING"` (blocking all further subcollection writes and profile reverts via `firestore.rules`) and recursively deletes all 7 subcollections (`analyses`, `preferences`, `trustedContacts`, `safetyChecklists`, `consents`, `reports`, `notifications`) plus `/users/{uid}`. Any failure aborts cleanly with `AccountDeletionStatus.Failed` without claiming deletion succeeded.
2. **Step 2 (`deleteCurrentAuthUser`)**: Deletes the Firebase Auth user account (`FirebaseAuthRecentLoginRequiredException` transitions cleanly into `AccountDeletionStatus.RequiresReauthentication`).
3. **Step 3 (`NonCancellable` Local & Cache Purge)**: Safely purges any local legacy Room DB (`LegacyRoomMigrationManager.purgeLegacyLocalStores()` using `LrDatabase.closeAndResetInstance()`), calls `teardownAccountScope()`, executes `FirebaseProvider.terminateAndClearFirestoreCache(appContext)` (`LR-SEC-006`), calls `authRepository.signOutCompletely()`, and transitions cleanly to `AuthSessionState.Unauthenticated`.
