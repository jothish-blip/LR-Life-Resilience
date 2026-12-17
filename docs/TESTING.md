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
| `Phase02InfrastructureTest.kt` | Phase 02 `RemoteConfigHelper` Spark defaults & security-override immunity, `FirebaseProvider` named DB alignment + `MemoryCacheSettings` + `BuildConfig.DEBUG` emulator guard, `AuthRepository` HTTPS Email-Link validation & 5-provider readiness catalog, `DisabledCloudSyncGateway` fail-closed contract, and `AppCheckHelper` external AI gate. | Robolectric 4.16.1 (`@Config(sdk = [36])`, 5 tests) |
| `LrComposeUiTest.kt` | `AuthFlowRoot`, full 6-step `PersonalizedOnboardingScreen` flow, Dark-mode `HomeScreen`, and `ProfileScreen` -> `AccountDeletionScreen` (`DELETE` keyword gate). | Robolectric + Compose UI Test (`@Config(sdk = [36], qualifiers = "w411dp-h915dp")`, 4 tests) |
| `ExampleRobolectricTest.kt` | Android application context & string resource verification (`app_name`). | Robolectric (`@Config(sdk = [36])`, 1 test) |
| `ExampleUnitTest.kt` | Baseline JVM sanity test. | JUnit 4 (1 test) |

**Total Android Automated Tests: 54 tests.**

---

## 2. Firestore Security Rules Suite (`/firestore.test.js`)

Runs against `@firebase/rules-unit-testing` and the local Firebase Firestore Emulator (`127.0.0.1:8085` defined in `/firebase.json`) covering **20 end-to-end scenarios** (documented in `docs/FIREBASE_EMULATOR_TESTING.md`):
- Unauthenticated read/write rejections & `/users` enumeration denial.
- Cross-user isolation (`Alice` vs `Bob`).
- `email_verified` enforcement for `password` provider accounts (`false` denied, `true` permitted).
- `DELETING`-state lock blocking subcollection creates/updates & profile reverts while permitting owner deletes.
- Immutable `uid` / `createdAt`, `@DocumentId` `id` rejection, privilege/secret field rejection, invalid types, oversized fields, future timestamp rejection (`> request.time`), `preferences/main` enforcement, empty Kotlin query alignment, and default-deny on undefined paths.

**Total Firestore Rules Emulator Tests: 20 test cases.**

---

## 3. Running Verification Commands

```bash
# 1. Android unit/Robolectric/Compose UI tests & Debug APK build
./gradlew :app:testDebugUnitTest :app:assembleDebug --console=plain

# 2. Firestore security rules tests against local emulator
FIRESTORE_EMULATOR_HOST="127.0.0.1:8085" node --test firestore.test.js
```

---

## 4. Latest Verified Results (Phase 02 Completion)

- `./gradlew :app:testDebugUnitTest --console=plain`: **54/54 tests passed, 0 failed, 0 skipped**
- `./gradlew :app:assembleDebug --console=plain`: **BUILD SUCCESSFUL**
- `FIRESTORE_EMULATOR_HOST="127.0.0.1:8085" node --test firestore.test.js`: **20/20 tests passed, 0 failed**
- Live rules deployment (`DeployRules` RPC): **Succeeded**
- Prohibited-pattern static scan (`signInAnonymously`, unconfigured default `FirebaseFirestore.getInstance()` / `Firebase.firestore`, `PersistentCacheSettings`) across `app/src/main/`: **0 violations**
