# Testing Guide — LR (Life & Resilience)

LR validates core business logic, security boundaries, cloud schemas, Remote Config invariants, UI workflows, and Firestore security rules through **Android JVM/Robolectric/Compose UI tests** (`app/src/test/`) and **Firebase Emulator rules unit tests** (`firestore.test.js`).

---

## 1. Android Test Suites (`app/src/test/java/com/example/`)

| Test File | Scope | Runner / Count |
|---|---|---|
| `TestCryptoEngine.kt` | Test-only AES-256-GCM / isolated JVM `CryptoEngine` helper used strictly inside `app/src/test/` (excluded from release APKs). | Test helper |
| `SecurityHardeningTest.kt` | SEC-01..SEC-12 & Workstream Zero regression suite: fail-closed production `CryptoManager` & `protectAtRest` artifact omission, `DisabledCloudSyncGateway` honest failures, `AppCheckHelper` provider vs token separation, all 6 `SanitizationPolicy` modes, EN/HI/TE/Indic-digit secret redaction, prompt-injection neutralization, `GeminiSafetyEngine` failover & `CancellationException`, `UniversalAnalysisCoordinator` gates, APK magic-byte & size cap, host-only URL homographs, USSD dial codes, `CloudSyncPreparation`. | JUnit 4 + Coroutines Test + Robolectric (16 tests) |
| `AnalysisEnginesTest.kt` | Deterministic detection across `ContentTypeDetector`, `MessageAnalyzer`, `UrlAnalyzer`, `CallAnalyzer`, `PaymentAnalyzer`, `EmailAnalyzer`, `QrAnalyzer`, `IdentityAnalyzer`, `SensitiveDataRedactor`, `InputSanitizer`. | Pure JUnit 4 (12 tests) |
| `LrDatabaseAndRepositoryTest.kt` | Legacy Room CRUD, `MIGRATION_1_2`, fail-closed `CryptoManager()` test in JVM, `jvm:v1:` legacy contact migration (`migrateLegacyTrustedContacts()`), encrypted contact round-trip with `TestCryptoEngine`, checklist persistence, and full local wipe (`deleteAllLocalData`). | Robolectric 4.16.1 (`@Config(sdk = [36])`, 6 tests) |
| `Cycle02AuthAndCloudTest.kt` | E.164 phone normalization, email/password strength & SMS cooldown math, `CloudAnalysisRecord.toCreateMap` (`@DocumentId` exclusion & secret redaction), `CloudUserProfile` optional null pruning & initials, `CloudIncidentReport` & `CloudTrustedContact` schema parity, `DevicePreferencesRepository` isolation, explicit legacy DB inspection & non-upload wipe, `ProfilePhotoManager` EXIF-stripped JPEG compression, and Firebase `17006` / reCAPTCHA Enterprise failure classification. | Robolectric 4.16.1 (`@Config(sdk = [36])`, 9 tests) |
| `Phase02InfrastructureTest.kt` | Phase 02 `RemoteConfigHelper` Spark defaults & security-override immunity, `FirebaseProvider` named DB alignment + `MemoryCacheSettings` + `BuildConfig.DEBUG` emulator guard, `AppCheckHelper` external AI gate, and `DisabledCloudSyncGateway` fail-closed contract. | Robolectric 4.16.1 (`@Config(sdk = [36])`, 5 tests) |
| `Phase03AuthAndSecurityTest.kt` | Phase 03 `LR-SEC-001`..`LR-SEC-012` verification: password confirmation & `validateAdultAgeYears(18..120)`, `CloudUserProfile` optional integer `age`, `AccountDisabled`/`AuthUnavailable` classification, `ProfileLoadFailed` vs `NotCreatedYet`, Spark Phone OTP non-console rejection, unowned Room DB quarantine (`QuarantinedUnowned`) + `closeAndResetInstance()`, `terminateAndClearFirestoreCache`, and `AuthRepository` exclusion of `microsoft.com` & `emailLink`. | Robolectric 4.16.1 (`@Config(sdk = [36])`, 8 tests) |
| `Phase04CloudSyncTest.kt` | Phase 04 sync priority (`CloudSyncMetadataResolver`), `FieldValue.delete()` profile/avatar/report update maps & secret redaction, opt-out default (`saveAnalysisHistory == false`), `LrMainViewModel` Phase 04 initial state, Onboarding Step 5 history opt-in switch (`onboarding_save_history_switch`), `ActivityScreen` saved-only filter / retry badge / pagination controls, `AnalysisResultScreen` retry banner, and `CybercrimeReportingScreen` saved cloud drafts edit/delete CRUD. | Robolectric 4.16.1 + Compose UI Test (`@Config(sdk = [36], qualifiers = "w411dp-h915dp")`, 9 tests) |
| `Phase04Phase05CorrectiveTest.kt` | Phase 04 & Phase 05 corrective engineering verification: `GeminiSafetyEngine` indicator redaction + UID/generation scoping, `ResilientAiOrchestrator` mid-retry consent revocation guard, `LrNotificationHelper` `VISIBILITY_PRIVATE` + generic lock-screen `publicVersion` + UID intent extra, PII-free `LrRoutes` + session-gated `SelectedAnalysisUiState` / handoff enforcement, and `AuthDeletionOutcome` + `AccountDeletionTombstoned` locked recovery. | Robolectric 4.16.1 (`@Config(sdk = [36])`, 5 tests) |
| `Phase05CloseoutAndUiTest.kt` | Phase 05 closeout & UI/UX tests: `executeTerminateAndClear` timeout/failure/`CancellationException` handling, `CloudSyncMetadataResolver.resolveSnapshotBanner`, `CloudAnalysisRecord.toUpdateMap` immutable-timestamp omission, `AuthVerificationPolicy` deferred email verification policy (`emailVerified` integrity), `LrMainViewModel` notification state & operations, `LrLanguageDropdown` switching (Auth EN->HI, Onboarding Step 2, Profile Dark mode), `HomeScreen` 320dp responsive header + 3 tool groups, `LrNotificationsSheet` mark-read/delete interactions, and deferred verification state in `ProfileScreen` / `AccountSecurityScreen`. | Robolectric 4.16.1 + Compose UI Test (`@Config(sdk = [36], qualifiers = "w411dp-h915dp")`, 9 tests) |
| `LrComposeUiTest.kt` | `AuthFlowRoot` (Confirm Password mismatch, Account Recovery route), full 6-step `PersonalizedOnboardingScreen` flow with numeric `age` 18–120, Dark-mode `HomeScreen`, and `ProfileScreen` -> `AccountDeletionScreen` (`DELETE` keyword gate + Spark token-expiry notice). | Robolectric + Compose UI Test (`@Config(sdk = [36], qualifiers = "w411dp-h915dp")`, 5 tests) |
| `EnhancementAndReliabilityTest.kt` | Legacy disk draft cleanup (`AnalysisDraftStore.purgeLegacyDraftFiles`) + redacted volatile `AnalysisDraft`, `ResilientAiOrchestrator` (duplicate suppression, failover, circuit breaker, rate limit, cancellation), `UrlContentInspector` disabled live HTTP inspection + SSRF target validation, PEM/API-key/OCR masking, 50-sample `P50`/`P95` latency benchmarks, 3 notification channels + deep-link `PendingIntent`, `navigateTopLevelDestination` nav fix (`Analyze -> Home`), `AnalyzeScreen` volatile session draft banner, redesigned 8-section `AnalysisResultScreen` (`w411dp` Light & `w320dp` Dark + live AI banner + Retry Cloud Save + Feedback), and `SettingsScreen` notification permission rationale + export masking. | Robolectric 4.16.1 + Compose UI Test (`@Config(sdk = [36])`, `w411dp` & `w320dp`, Light & Dark, 13 tests) |
| `ExampleRobolectricTest.kt` | Android application context & string resource verification (`app_name`). | Robolectric (`@Config(sdk = [36])`, 1 test) |
| `ExampleUnitTest.kt` | Baseline JVM sanity test. | JUnit 4 (1 test) |

**Total Android Automated Tests: 99 tests.**

---

## 2. Firestore Security Rules Suite (`/firestore.test.js`)

Runs against `@firebase/rules-unit-testing` and the local Firebase Firestore Emulator (`127.0.0.1:8085` defined in `/firebase.json`) covering **31 end-to-end scenarios** (documented in `docs/FIREBASE_EMULATOR_TESTING.md`):
- Unauthenticated read/write rejections & `/users` / `/deletionTombstones` enumeration denial.
- Cross-user isolation (`Alice` vs `Bob`).
- Deferred verification parity (`email_verified: false` allowed for own `/users/{uid}` while cross-user isolation remains denied; `isOwnerVerified` retained for production swap).
- `DELETING`-state lock, `isRecentlyAuthenticated()` (`auth_time <= 300s`), tombstone-ordered `/users/{uid}` delete, and immutable `/deletionTombstones/{uid}` recreation guard.
- Immutable `uid` / `createdAt` / `analysisTimestamp` / `addedAt` / notification content, `@DocumentId` `id` rejection, privilege/secret field rejection, strict enum & element-wise list type guards (`linkedProviders` allowlist, arrays up to 15 items), adult `age` (`18..120`) bounds, oversized fields/IDs, future timestamp rejection (`> request.time`), `preferences/main` enforcement, Kotlin saved-only & ordered query alignment, orphaned subcollection denial, atomic onboarding/consent `WriteBatch` operations, full `toUpdateMap` update immutability + retention prune query validation, and default-deny on undefined paths.

**Total Firestore Rules Emulator Tests: 31 test cases.**

---

## 3. Running Verification Commands

```bash
# 1. Android unit/Robolectric/Compose UI tests, Debug APK build & Lint
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:lintDebug --console=plain

# 2. Firestore security rules tests against local emulator
firebase emulators:exec --only firestore --project demo-no-project "FIRESTORE_EMULATOR_HOST='127.0.0.1:8085' node --test firestore.test.js"
```

---

## 4. Latest Verified Results (Phase 04 & Phase 05 Final Corrective Verification)

- `./gradlew :app:testDebugUnitTest --console=plain`: **99/99 tests passed, 0 failed, 0 errors, 0 skipped**
- `./gradlew :app:assembleDebug`: **BUILD SUCCESSFUL**
- `./gradlew :app:lintDebug`: **BUILD SUCCESSFUL (0 errors)**
- `firebase emulators:exec --only firestore --project demo-no-project "FIRESTORE_EMULATOR_HOST='127.0.0.1:8085' node --test firestore.test.js"`: **31/31 tests passed, 0 failed**
- Live rules deployment (`fax.DeployRules` RPC): **Succeeded**
- Code-to-Rules parity & security static scan across `app/src/main/java/com/example/`: **0 violations**
