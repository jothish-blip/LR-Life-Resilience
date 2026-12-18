# LR-P05 — Phase 05: Engineering Closeout, Native Android UI/UX Refinement & Navigation Report

**Cycle / Phase:** `LR-P05` — Phase 05  
**Primary Modules:** `core/firebase/FirebaseProvider.kt`, `data/model/CloudModels.kt`, `data/remote/CloudUserRepository.kt`, `core/authentication/AuthModels.kt`, `core/authentication/AuthRepository.kt`, `core/localization/LocalizedStrings.kt`, `core/design/LrComponents.kt`, `core/navigation/LrAppRoot.kt`, `features/authentication/AuthScreens.kt`, `features/onboarding/PersonalizedOnboardingScreen.kt`, `features/home/HomeScreen.kt`, `features/analyze/AnalyzeScreen.kt`, `features/profile/ProfileAndAvatarScreens.kt`, `features/profile/AccountSecurityScreen.kt`, `features/common/LrMainViewModel.kt`, `/firestore.rules`, `/firestore.test.js`

---

## 1. Workstream 01 — Phase 04 Engineering Closeout

1. **Deterministic Firestore Cache Teardown (`FirebaseProvider`)**:
   - `terminateAndClearFirestoreCache(context)` delegates to testable `executeTerminateAndClear(...)` with explicit timeout detection (`TimeoutException` returned via `Result.failure`, never falsely returning success when `terminate()` or `clearPersistence()` hangs or fails) and `CancellationException` rethrow.
   - `Task<T>.awaitResult()` uses a direct `Executor` (`addOnCompleteListener(directTaskExecutor)`) matching `kotlinx-coroutines-play-services` behavior so awaiting Firebase Tasks never deadlocks on `Looper.getMainLooper()`.
2. **Accurate Multi-Listener Metadata & Error Classification (`CloudUserRepository`, `CloudModels`)**:
   - Added `CloudSyncMetadataResolver.resolveSnapshotBanner(hasPendingWrites, isFromCache, isOnline)` distinguishing `SYNCING` (`hasPendingWrites && isOnline`), `OFFLINE_MEMORY_ONLY` (`hasPendingWrites || isFromCache || !isOnline`), and `SYNCED`.
   - Wired `snapshotBanner(metadata.hasPendingWrites(), metadata.isFromCache)` and `toStreamError(...)` (`PERMISSION_DENIED`, `SESSION_EXPIRED`, `OFFLINE_MEMORY_ONLY`, `ERROR`) consistently across **all 8** Firestore real-time listeners (`profile`, `preferences`, `analyses`, `trustedContacts`, `safetyChecklists`, `consents`, `reports`, `notifications`).
3. **Immutable Timestamp Separation on Analysis Create vs Update**:
   - Separated `CloudAnalysisRecord.toCreateMap(result)` (sets `createdAt` + `analysisTimestamp`) from `CloudAnalysisRecord.toUpdateMap(result)` (sets `updatedAt` only and omits `createdAt` and `analysisTimestamp`).
   - Added `createAnalysis`, `updateAnalysis`, and `saveAnalysis` (`saved` state & existing-record lookup on `Source.SERVER`) so updates never trip Firestore's immutable-timestamp rules.
4. **Paginated Retention Pruning (`pruneExpiredAnalyses`)**:
   - Loops through `Source.SERVER` batches (`PAGE_SIZE = 100`) using cursor `startAfter(lastVisible)`, skipping `saved == true` records (client + server query alignment) and deleting batches (`<= 500` writes) so >100 expired records are cleaned safely without infinite-looping on saved records.
   - Guarded in `LrMainViewModel` with `isRetentionPruneInFlight` and `hasRunSessionRetentionPrune` (only flipping `hasRunSessionRetentionPrune = true` after `pruneRes.isSuccess`, matching current `originUid`/`originGen`).
5. **Tombstoned Auth-Deletion Retry (`LrMainViewModel`, `AuthRepository`)**:
   - Added `retryAuthDeletionOnTombstoned()` on `AccountDeletionTombstoned`, propagating `AccountDeletionInProgress` / `RequiresRecentLogin` / failure feedback and keeping Spark token-expiry disclosure explicit.

---

## 2. Workstream 02 — Native Android UI/UX Refinement & Navigation

1. **Unified Native Material 3 Language Dropdown (`LrLanguageDropdown`)**:
   - Replaced the 3 horizontal EN/TE/HI boxes on the Auth Welcome screen and the vertical `RadioButton` language stacks on Onboarding Step 2 and Profile with **one clean M3 `ExposedDropdownMenuBox`-style dropdown component** (`LrLanguageDropdown`) localized across English, Telugu (`తెలుగు`), and Hindi (`हिन्दी`) with `48.dp+` touch targets.
2. **In-App Cloud Notifications Sheet & Unread Badge (`HomeScreen`, `LrNotificationsSheet`, `LrAppRoot`)**:
   - Added `LrNotificationsSheet` (`ModalBottomSheet`) bound to `LrMainViewModel.cloudNotifications`, supporting `markNotificationRead` (`notification_mark_read_{id}`) and `deleteNotification` (`notification_delete_{id}`).
   - Added `home_notifications_button` with a monochrome `BadgedBox` unread counter in the responsive `HomeScreen` header while keeping `LrWordmark` + `CloudSyncStatusChip` cleanly flex-weighted on `320.dp` compact viewports.
3. **Scannable Security Tools Organization (`HomeScreen`)**:
   - Organized the 9 security tools under 3 trilingual category subheaders (`Core Checks`, `Device & Identity`, `Learn & Verify`) while preserving every existing `home_tool_*` navigation route and `testTag`.
4. **Keyboard Ergonomics (`imePadding` & `ImeAction`)**:
   - Added `imePadding()` and `ImeAction.Next` / `ImeAction.Done` + `KeyboardActions` across `AuthScreens` (Welcome, Phone, OTP, Email Sign-In/Register, Recovery), `PersonalizedOnboardingScreen`, `ProfileAndAvatarScreens`, `AccountSecurityScreen`, and `AnalyzeScreen`.
   - Standardized registration CTA wording to `"Create Account"`.

---

## 3. Workstream 03 — Auth Repair & Temporary Email Verification Policy

1. **Genuine Email Verification Diagnostics (`AuthRepository`)**:
   - Stopped silently swallowing `sendEmailVerification()` failures; reports honest `verificationEmailSent` and `verificationDispatchNotice` states in `AuthOperationOutcome.Success` and surfaces non-blocking `"Verify Your Email"` cards in `ProfileScreen` (`profile_verification_pending_card`) and `AccountSecurityScreen` (`security_verification_pending_card`) with **Resend verification** and **Check status** actions.
2. **Temporary Dev/Testing Policy (1-Line Reversible Toggle)**:
   - `AuthVerificationPolicy.REQUIRE_EMAIL_VERIFICATION_FOR_ACCESS = false` (in `core/authentication/AuthModels.kt`) and `isOwner(uid)` in `/firestore.rules` allow unverified Email & Password accounts to test Personalized Onboarding and Home during active development/testing **without ever spoofing `user.emailVerified`**.
   - Strict UID ownership (`request.auth.uid == uid`), deletion tombstones, `DELETING` locks, and full schema validation remain enforced.
   - **Production Restoration (2 steps)**:
     1. Set `AuthVerificationPolicy.REQUIRE_EMAIL_VERIFICATION_FOR_ACCESS = true` in `AuthModels.kt`.
     2. Restore `isOwnerVerified(uid)` (`isOwner(uid) && isEmailVerifiedIfPasswordProvider()`) in `/firestore.rules` and deploy via `DeployRules`.

---

## 4. Workstream 04 & 05 — Zero-Cost Spark Compliance & Verification Summary

- **Zero-Cost Spark Policy Preserved**: Single named DB `ai-studio-android-lr-817b442a-fef0-47ef-acc1-e9dc0bd794ad`, no Blaze billing, no Cloud Functions, no paid SMS delivery, and no Cloud Storage avatar uploads.
- **Android Automated Suite (`./gradlew :app:testDebugUnitTest --console=plain`)**: **81/81 passed, 0 failed, 0 errors, 0 skipped** (including 9 new Phase 05 unit, ViewModel, and Compose UI tests in `Phase05CloseoutAndUiTest.kt` across `w411dp` & `w320dp`, Light & Dark modes, EN/HI/TE).
- **Firestore Emulator Rules (`firestore.test.js`)**: **29/29 passed, 0 failed** (including updated Case 07 temporary email policy + cross-user denial and Case 29 `toUpdateMap` update immutability + retention pruning query).
- **Live Rules Deployment (`fax.DeployRules`)**: **Succeeded**.
- **Debug APK Build (`compile_applet`)**: **Build succeeded**.
- **Android Lint (`lint_applet`)**: **BUILD SUCCESSFUL (0 errors)**.
- **Static Security Scan (`app/src/main/java/com/example/`)**: **0** violations for `signInAnonymously`, default-DB `FirebaseFirestore.getInstance()` / `Firebase.firestore`, `PersistentCacheSettings`, or hardcoded `Color(0x...)` in feature screens.
