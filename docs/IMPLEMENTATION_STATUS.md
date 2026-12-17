# Implementation Status — LR (Life & Resilience)

Status categories:
- **Implemented and tested**: Complete implementation covered by automated tests in `app/src/test/`.
- **Implemented, runtime verification pending**: Complete implementation verified via compilation, static checks, and/or unit mocks; requires physical device hardware, live network, or Firebase Console verification for end-to-end runtime testing.
- **Requires external configuration / deferred phase**: Intentionally gated, disabled, or isolated ahead of future roadmap phases or external API/backend setup.
- **Restricted by Android**: Cannot run silently in the background without privileged/restricted OS roles omitted by design for privacy and Google Play compliance.

---

| Feature / Module | Status | Notes |
|---|---|---|
| **Monochrome Light / Dark / System Theme (`Theme.kt`, `Color.kt`, `Type.kt`)** | Implemented and tested | Strict B&W palette, bundled `Inter` font, verified in `LrComposeUiTest`. |
| **4-Step Onboarding (`OnboardingScreen`)** | Implemented and tested | Language, monochrome theme, and AI opt-in flow verified in `LrComposeUiTest`. |
| **Content Type Auto-Detection (`ContentTypeDetector`)** | Implemented and tested | Normalizes Unicode/Indic digits and routes Message, URL, Call, Payment, Email, QR payloads. |
| **Message Fraud Analyzer (`MessageAnalyzer`)** | Implemented and tested | Detects digital arrest, OTP/PIN phishing, KYC/electricity scams, courier lures. |
| **URL Analyzer (`UrlAnalyzer`)** | Implemented and tested | Checks IP literals, localhost/private ranges, punycode, host-only homographs, typosquatting, shorteners, `.apk` links, HTTP; redacts persisted URLs. |
| **Call & Number Analyzer (`CallAnalyzer`)** | Implemented and tested | Detects USSD forwarding codes (`*401*`, `*21*` incl. Indic digits), VoIP agency spoofing, extortion cues. |
| **UPI & Payment Analyzer (`PaymentAnalyzer`)** | Implemented and tested | Parses `upi://pay`, Collect vs. Pay, merchant/handle red flags. |
| **Email Header Analyzer (`EmailAnalyzer`)** | Implemented and tested | Parses pasted SPF/DKIM/DMARC headers clearly marked as unverified text without live DNS lookups; redacts persisted headers. |
| **QR Payload Analyzer (`QrAnalyzer`)** | Implemented and tested | Safe non-executing QR URI/payload breakdown with persisted URL redaction. |
| **Identity Risk Analyzer (`IdentityAnalyzer`)** | Implemented and tested | Password reuse, alert triage, 2FA/SIM-lock risk scoring. |
| **6-Policy PII Redaction & Prompt Isolation (`SensitiveDataRedactor`, `InputSanitizer`)** | Implemented and tested | EN/HI/TE/Indic-digit coverage across all 6 `SanitizationPolicy` modes, NFKC normalization, `<untrusted_input>` breakout defense, unsafe URI stripping (`SecurityHardeningTest`). |
| **Fail-Closed Hardware Crypto (`CryptoManager`, `CryptoEngine`)** | Implemented and tested | Production `AndroidKeyStore` AES-256-GCM without Base64 fallback; isolated `TestCryptoEngine` in `src/test/`; `jvm:v1:` legacy migration tested in `LrDatabaseAndRepositoryTest` & `SecurityHardeningTest`. |
| **Room DB v2, History At-Rest Encryption & Purge (`LrDatabase`, `LrRepository`)** | Implemented and tested | `MIGRATION_1_2` (`syncStatus`, `updatedAt`), encrypted `extractedArtifactsJson` + `technicalDetails`, sanitized persistence, full purge + temp cleanup tested. |
| **AI Gating, Fallback & Resiliency (`GeminiSafetyEngine`, `UniversalAnalysisCoordinator`)** | Implemented and tested (mocked gateway) | Dual gating, `gemini-4-hydrogen` -> `gemini-3.5-flash-lite` transient failover, `CancellationException` safety, deterministic floor, JSON recovery tested via `GeminiModelGateway`. |
| **APK Magic-Byte & Size Validation (`ApkAnalyzer`)** | Implemented and tested | `content://` check, ZIP `PK\x03\x04` check, `150 MB` limit, stale temp wipe verified in `SecurityHardeningTest`. |
| **Home Screen (`HomeScreen`)** | Implemented and tested | Renders actions, quick tools, recent activity, dark mode in `LrComposeUiTest`. |
| **Reviewable Masked AI Preview & Share Safety (`AnalyzeScreen`, `TrustedContactsScreen`, `PlatformHelpers`)** | Implemented, runtime verification pending | Compiled and wired to sanitized policies; visual dialog & system Share Sheet handoff pending physical/emulator runtime click-through. |
| **Live App Check & Gemini Network Calls (`AppCheckHelper`, `GeminiSafetyEngine`)** | Implemented, runtime verification pending | `RecaptchaAppCheckProviderFactory` (release) & `DebugAppCheckProviderFactory` (debug) wired cleanly; requires live Firebase Console attestation/token verification on hardware. |
| **Live CameraX QR Scanner & Photo Picker OCR (`QrScannerScreen`, `OcrAndImageHelper`)** | Implemented, runtime verification pending | `content://` + bitmap dimension caps added; requires physical camera / device image fixture runtime test. |
| **Backup & Network Manifest Hardening (`AndroidManifest.xml`, `network_security_config.xml`, `backup_rules.xml`, `data_extraction_rules.xml`)** | Implemented, runtime verification pending | Cleartext HTTP blocked, `allowBackup="false"`, DB/DataStore/cache excluded; verified by manifest lint (`0` errors) and APK build. |
| **Safety Center, Reporting, Attack Lab & Settings (`SafetyCenterScreen`, `CybercrimeReportingScreen`, `AttackLabScreen`, `SettingsScreen`)** | Implemented, runtime verification pending | Compiled with `BuildConfig.VERSION_NAME`, locked Threat-Intel toggle, redacted share templates, Activity filter precedence fix. |
| **Phase 02 Cloud Auth & Firestore Sync (`CloudSyncPreparation`)** | Requires external configuration / deferred phase | Pre-sanitized sync model helper tested; Google Sign-In + Firestore sync intentionally deferred to Phase 02. |
| **External Live URL Reputation / Breach Database API** | Requires external configuration / deferred phase | Settings switch intentionally disabled (`checked = false, enabled = false`) until a verified backend lookup service is configured in a later phase. |
| **Automatic Background SMS / WhatsApp / Call Interception** | Restricted by Android | Intentionally omitted to avoid `READ_SMS`, `READ_CALL_LOG`, and `BIND_ACCESSIBILITY_SERVICE` Play policy restrictions; users inspect via Paste or Share. |
