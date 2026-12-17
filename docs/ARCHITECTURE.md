# Architecture — LR (Life & Resilience)

LR uses a modular **Clean Architecture + MVVM** structure inside the `com.example` package, separating pure Kotlin analysis engines, Android platform integrations, fail-closed encrypted/Room storage, and Jetpack Compose UI.

---

## 1. Layer Breakdown

```text
UI / Features (Jetpack Compose)
   └── LrMainViewModel (StateFlow + Coroutines + Application context)
          └── LrRepository (Room v2 + CryptoManager + UserPreferencesRepository + Temp Cleanup)
          └── UniversalAnalysisCoordinator
                 ├── InputSanitizer & SensitiveDataRedactor (6 Sanitization Policies)
                 ├── Local Deterministic Analyzers (Pure Kotlin / Android PackageManager / ML Kit)
                 └── GeminiSafetyEngine (Optional Firebase AI Logic + AppCheckHelper Gate)
```

### Presentation Layer (`features/`, `core/navigation/`, `core/design/`, `ui/theme/`)
- **State Holder**: `LrMainViewModel` (`AndroidViewModel`) exposes immutable `StateFlow` streams (`preferences`, `analyzeUiState`, `qrOcrState`, `analysisHistory`, `trustedContacts`, `checklistStates`, `qrScanState`, `installedAppsState`, `contactSaveError`, `legacyMigrationNotice`), awaits initial DataStore preferences before startup retention pruning and legacy contact migration, and executes async work on `viewModelScope`.
- **Type-Safe Navigation (`LrRoutes.kt`, `LrAppRoot.kt`)**: Uses `@Serializable` route objects (`OnboardingRoute`, `HomeRoute`, `AnalyzeRoute`, `ResultRoute`, `QrScannerRoute`, `ApkInspectorRoute`, `ActivityRoute`, `SafetyRoute`, `IdentityRoute`, `ReportingRoute`, `TrustedContactsRoute`, `SettingsRoute`, `AttackLabRoute`).
- **System Share Intake**: `MainActivity` validates incoming `ACTION_SEND` (`text/plain` length bounds and `content://` image URI schemes) and forwards sanitized intake requests directly into `LrMainViewModel`.

### Domain Layer (`domain/model/`, `domain/analysis/`)
- Pure models in `LrModels.kt`: `AnalysisType`, `AssessmentLevel`, `ProcessingMode`, `AnalysisResult`, `SignalItem`, `TrustedContact`, `AppInspectionSummary`, `IdentityExposureInput`, `SafetyPlaybook`, `AttackLabScenario`.
- **UniversalAnalysisCoordinator**: Normalizes/detects category via `ContentTypeDetector`, validates that the input is non-empty, computes deterministic local analysis immediately, optionally stages a **reviewable redacted submission preview** when sensitive data is detected, and calls `GeminiSafetyEngine` only when all security gates pass (`!offlineStrictMode`, `!forceLocalOnly`, `aiAnalysisEnabled`, `isNetworkOnline()`, `AppCheckHelper.isExternalAiPermitted()`, and non-secret-only content).

### Data & Security Layer (`data/local/`, `data/repository/`, `core/security/`)
- **Room (`LrDatabase` v2 with `MIGRATION_1_2`)**: Stores `AnalysisRecordEntity` (with forward-compatible `syncStatus` and `updatedAt` columns plus encrypted `extractedArtifactsJson` and `technicalDetails`), `EncryptedTrustedContactEntity`, and `ChecklistStateEntity`.
- **Phase 02 Sync Preparation (`CloudSyncPreparation.kt`)**: Pure preparation helpers (`toSanitizedCloudPayload()`) applying `SanitizationPolicy.FUTURE_CLOUD_SYNC` ahead of Phase 02 Firebase Auth & Firestore integration.
- **DataStore (`UserPreferencesRepository`)**: Stores `onboardingCompleted`, `themeMode`, `language`, `aiAnalysisEnabled`, `offlineStrictMode`, and `maskContactsOnExport`.
- **Encryption (`CryptoEngine`, `CryptoManager`)**: Fail-closed `AndroidKeyStore` AES-256-GCM implementation (`TestCryptoEngine` isolated in `app/src/test/`).
- **App Check (`AppCheckHelper`)**: Installs `DebugAppCheckProviderFactory` in debug builds and `RecaptchaAppCheckProviderFactory` (`R.string.recaptcha_site_key`) in release builds, tracking initialization status so unverified release builds fail closed on cloud AI requests.

---

## 2. Offline & Degradation Guarantees

- All core screens and deterministic analyzers operate **100% offline**.
- If network is absent, `offlineStrictMode = true`, or `AppCheckHelper.isExternalAiPermitted()` is `false`, `UniversalAnalysisCoordinator` returns the complete local deterministic report (`LOCAL_ONLY` or `LOCAL_FALLBACK_*`) without blocking on network timeouts.
- `GeminiSafetyEngine` enforces per-model coroutine timeouts (`25s` primary `gemini-4-hydrogen`, `35s` fallback `gemini-3.5-flash-lite`), preserves `CancellationException`, validates JSON payloads safely, and preserves the deterministic severity floor.
