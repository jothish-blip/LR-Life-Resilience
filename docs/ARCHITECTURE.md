# Architecture — LR (Life & Resilience)

LR uses a modular **Clean Architecture + MVVM** structure inside the `com.example` package, separating pure Kotlin analysis engines, Android platform integrations, encrypted/Room local storage, and Jetpack Compose UI.

---

## 1. Layer Breakdown

```text
UI / Features (Jetpack Compose)
   └── LrMainViewModel (StateFlow + Coroutines)
          └── LrRepository (Room + CryptoManager + UserPreferencesRepository)
          └── UniversalAnalysisCoordinator
                 ├── Local Deterministic Analyzers (Pure Kotlin / Android PackageManager / ML Kit)
                 └── GeminiSafetyEngine (Optional Firebase AI Logic + Redaction)
```

### Presentation Layer (`features/`, `core/navigation/`, `core/design/`, `ui/theme/`)
- **State Holder**: `LrMainViewModel` exposes immutable `StateFlow` streams (`preferences`, `analyzeUiState`, `analysisHistory`, `trustedContacts`, `checklistStates`, `qrScanState`, `installedAppsState`) and coordinates async jobs on `viewModelScope`.
- **Type-Safe Navigation (`LrRoutes.kt`, `LrAppRoot.kt`)**: Uses `@Serializable` route objects (`OnboardingRoute`, `HomeRoute`, `AnalyzeRoute`, `ResultRoute`, `QrScannerRoute`, `ApkInspectorRoute`, `ActivityRoute`, `SafetyRoute`, `IdentityRoute`, `ReportingRoute`, `TrustedContactsRoute`, `SettingsRoute`, `AttackLabRoute`).
- **System Share Intake**: `MainActivity` accepts `ACTION_SEND` (`text/plain` and `image/*`) and forwards shared content directly into `LrMainViewModel` so users can check suspicious SMS/WhatsApp forwards or screenshots in one tap.

### Domain Layer (`domain/model/`, `domain/analysis/`)
- Pure models in `LrModels.kt`: `AnalysisType`, `RiskLevel`, `AnalysisResult`, `SignalItem`, `TrustedContact`, `AppInspectionSummary`, `IdentityExposureInput`, `SafetyPlaybook`, `AttackLabScenario`.
- **UniversalAnalysisCoordinator**: Auto-detects input category via `ContentTypeDetector`, runs the specialized deterministic analyzer, and—only if online, AI consent is granted, and not forced local-only—requests structured verification notes from `GeminiSafetyEngine`.

### Data & Security Layer (`data/local/`, `data/repository/`, `core/security/`)
- **Room (`LrDatabase`)**: Stores `AnalysisRecordEntity`, `EncryptedTrustedContactEntity`, and `ChecklistStateEntity`.
- **DataStore (`UserPreferencesRepository`)**: Stores `onboardingCompleted`, `themeMode`, `language`, `aiAnalysisEnabled`, and `offlineStrictMode`.
- **Encryption (`CryptoManager`)**: Encrypts/decrypts trusted contact handles with `AndroidKeyStore` AES-256-GCM.
- **App Check (`AppCheckHelper`)**: Installs `DebugAppCheckProviderFactory` in debug builds and `PlayIntegrityAppCheckProviderFactory` (with graceful setup) in release builds before Compose mounts.

---

## 2. Offline & Degradation Guarantees

- All core screens and deterministic analyzers operate **100% offline**.
- If network is absent or `offlineStrictMode = true`, `UniversalAnalysisCoordinator` returns the complete local deterministic report with `usedAiEnhancement = false` and never blocks on cloud timeouts.
- If `GeminiSafetyEngine` throws or App Check is unconfigured, the coordinator catches the exception safely and appends an informational note while preserving the local verdict.
