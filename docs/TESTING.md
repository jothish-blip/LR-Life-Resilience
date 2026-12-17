# Testing Guide — LR (Life & Resilience)

LR uses fast JVM unit tests, Robolectric Android/Room integration tests, and Jetpack Compose UI tests—without requiring an emulator or ADB.

---

## 1. Test Suites (`app/src/test/java/com/example/`)

| Test File | Scope | Runner / Count |
|---|---|---|
| `TestCryptoEngine.kt` | Test-only AES-256-GCM / isolated JVM `CryptoEngine` helper used strictly inside `app/src/test/` (excluded from release builds). | Test helper |
| `SecurityHardeningTest.kt` | SEC-01..SEC-09 regression suite: fail-closed production `CryptoManager`, all 6 `SanitizationPolicy` modes, EN/HI/TE/Indic-digit secret redaction, prompt-injection/tag breakout neutralization, `GeminiSafetyEngine` timeout failover, non-transient 403 abort, `CancellationException` preservation, malformed JSON handling, `UniversalAnalysisCoordinator` App Check / offline / pure-secret gates, APK magic-byte & size cap, host-only URL homograph check, USSD dial codes, `CloudSyncPreparation` sync redaction. | JUnit 4 + Coroutines Test + Robolectric (14 tests) |
| `AnalysisEnginesTest.kt` | Deterministic detection across `ContentTypeDetector`, `MessageAnalyzer`, `UrlAnalyzer`, `CallAnalyzer`, `PaymentAnalyzer`, `EmailAnalyzer`, `QrAnalyzer`, `IdentityAnalyzer`, `SensitiveDataRedactor`, `InputSanitizer`. | Pure JUnit 4 (12 tests) |
| `LrDatabaseAndRepositoryTest.kt` | In-memory Room CRUD, Room `MIGRATION_1_2` schema verification, fail-closed `CryptoManager()` test in JVM, controlled `jvm:v1:` legacy contact migration (`migrateLegacyTrustedContacts()`), encrypted contact round-trip with `TestCryptoEngine`, checklist persistence, and full local wipe (`deleteAllLocalData`). | Robolectric 4.16.1 (`@Config(sdk = [36])`, 5 tests) |
| `LrComposeUiTest.kt` | Compose UI state progression across all 4 `OnboardingScreen` steps and dark-mode rendering/semantics of `HomeScreen`. | Robolectric + Compose UI Test (`@Config(sdk = [36])`, 2 tests) |
| `ExampleRobolectricTest.kt` | Android application context & string resource verification (`app_name`). | Robolectric (`@Config(sdk = [36])`, 1 test) |
| `ExampleUnitTest.kt` | Baseline JVM sanity test. | JUnit 4 (1 test) |

---

## 2. Running Tests, Build & Lint

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:lintDebug --console=plain
```

### Offline Robolectric Cache Support
`app/build.gradle.kts` automatically detects locally cached Robolectric SDK artifacts (`~/.m2/repository/org/robolectric/android-all-instrumented/16-robolectric-13921718-i7` or `/home/appuser/.m2/...`) and sets `robolectric.offline=true` and `robolectric.dependency.dir` for the forked test worker JVM when present.

---

## 3. Verification Status (Latest Phase 01 Run)

- `./gradlew :app:testDebugUnitTest --console=plain`: **35/35 tests passed, 0 failed, 0 skipped**.
- `./gradlew :app:assembleDebug --console=plain`: **BUILD SUCCESSFUL**.
- `./gradlew :app:lintDebug --console=plain`: **0 errors, 50 warnings** (warnings limited to upstream dependency/targetSdk/unused-resource advisories; zero code-hygiene errors).
