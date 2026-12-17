# Testing Guide — LR (Life & Resilience)

LR uses fast JVM unit tests, Robolectric Android/Room integration tests, and Jetpack Compose UI tests—without requiring an emulator or ADB.

---

## 1. Test Suites (`app/src/test/java/com/example/`)

| Test File | Scope | Runner |
|---|---|---|
| `AnalysisEnginesTest.kt` | Deterministic detection across `ContentTypeDetector`, `MessageAnalyzer`, `UrlAnalyzer`, `CallAnalyzer`, `PaymentAnalyzer`, `EmailAnalyzer`, `QrAnalyzer`, `IdentityAnalyzer`, `SensitiveDataRedactor`, `InputSanitizer`. | Pure JUnit 4 (12 tests) |
| `LrDatabaseAndRepositoryTest.kt` | In-memory Room `LrDatabase` CRUD, AES-256-GCM `CryptoManager` encryption/decryption of trusted contacts, checklist persistence, and full local wipe (`deleteAllLocalData`). | Robolectric 4.16.1 (`@Config(sdk = [36])`, 2 tests) |
| `LrComposeUiTest.kt` | Compose UI state progression across all 4 `OnboardingScreen` steps and dark-mode rendering/semantics of `HomeScreen`. | Robolectric + Compose UI Test (`@Config(sdk = [36])`, 2 tests) |
| `ExampleRobolectricTest.kt` | Android application context & string resource verification (`app_name`). | Robolectric (`@Config(sdk = [36])`, 1 test) |
| `ExampleUnitTest.kt` | Baseline JVM test sanity check. | JUnit 4 (1 test) |

---

## 2. Running Tests

```bash
./gradlew :app:testDebugUnitTest --console=plain
```

### Offline Robolectric Cache Support
`app/build.gradle.kts` automatically detects locally cached Robolectric SDK artifacts (`~/.m2/repository/org/robolectric/android-all-instrumented/16-robolectric-13921718-i7` or `/home/appuser/.m2/...`) and sets `robolectric.offline=true` and `robolectric.dependency.dir` for the forked test worker JVM when present.

---

## 3. Verification Status (Latest Run)

- `./gradlew :app:testDebugUnitTest --console=plain`: **18/18 tests passed, 0 failed, 0 skipped**.
