# Analysis Engine — LR (Life & Resilience)

LR combines fast, deterministic local analyzers with dual-gated, redacted Gemini contextual reasoning (`UniversalAnalysisCoordinator`).

---

## 1. Content Auto-Detection (`ContentTypeDetector`)

Before classification, `InputSanitizer` normalizes NFKC Unicode variants and folds Unicode/Indic digits (Devanagari/Telugu/Arabic-Indic numerals). `ContentTypeDetector` then routes inputs:
1. `upi://...` or VPA patterns (`name@bankpsp`) -> `AnalysisType.PAYMENT`
2. Email headers (`Authentication-Results`, `Received:`, `Return-Path:`) or explicit email structure -> `AnalysisType.EMAIL`
3. `http://`, `https://`, domain names, or `.apk` URLs -> `AnalysisType.URL`
4. Phone numbers (`+91...`, 10-digit mobile, `1800...`, USSD call-forwarding dial codes `*401*...`, `*21*...`) -> `AnalysisType.CALL`
5. Raw QR schemes (`WIFI:`, `BEGIN:VCARD`, `MATMSG:`) -> `AnalysisType.QR`
6. Default fallback -> `AnalysisType.MESSAGE`

---

## 2. Deterministic Analyzers (`domain/analysis/`)

- **`MessageAnalyzer`**: Pattern-matches India-specific fraud archetypes across normalized English/Unicode cues: Digital Arrest / CBI / NCB / Cyber Police extortion, KYC/PAN/Aadhaar expiry, unpaid electricity/FASTag/challan threats, lottery/prize lures, work-from-home task scams, courier/customs seizures, OTP/PIN solicitation, urgency timers, and embedded suspicious URLs.
- **`UrlAnalyzer` & `UrlContentInspector`**: Uses `java.net.URI` parsing for raw IP hosts, `localhost`/`.local`/private network ranges, `http://` cleartext, IDN punycode (`xn--`), non-ASCII homograph spoofing strictly on the extracted **host** (preventing false positives on localized Hindi/Telugu query strings), typosquatted Indian banks/UPI/gov domains (`sbi`, `hdfc`, `icici`, `paytm`, `phonepe`, `uidai`, `npci`, `parivahan`), risky TLDs, shorteners, `@` credential deception, `.apk` downloads, and redacts persisted URL parameters. Automatic live HTTP webpage inspection is disabled (`LIVE_URL_INSPECTION_ENABLED = false`) pending Phase 06 DNS-pinned/per-hop SSRF networking.
- **`CallAnalyzer`**: Detects call-forwarding USSD traps (`*401*`, `*21*`) across Unicode-digit variants, authority/police impersonation cues, international VoIP prefixes impersonating Indian agencies, and suspicious toll-free/IVR patterns.
- **`PaymentAnalyzer`**: Parses `upi://pay` URI parameters (`pa`, `pn`, `am`, `cu`, `tn`, `mode`, `mc`, `mam`), checks VPA handle quality and impersonation terms, differentiates Pay vs. Collect flows, and highlights that **UPI PIN is never required to receive money**.
- **`EmailAnalyzer`**: Inspects user-pasted raw email headers for `spf=`, `dkim=`, `dmarc=` tokens, `From` vs. `Reply-To`/`Return-Path` domain mismatch, and risky attachments (`.html`, `.apk`, `.zip`, `.exe`). Explicitly clarifies that pasted headers are user-supplied text (not DNS-verified) and masks extracted email addresses before persistence.
- **`QrAnalyzer`**: Parses decoded QR text into URL, UPI, Wi-Fi, Phone, or plain text, redacts persisted URL values, and delegates sub-analysis without auto-launching any URI.
- **`ApkAnalyzer`**: Inspects installed apps and `content://`-backed `.apk` streams via `copyAndValidateApkStream` (verifying `PK\x03\x04` ZIP headers, enforcing a 150 MB size cap, cleaning stale temp files, and auditing via `PackageManager`) without installing or executing APKs.
- **`OcrAndImageHelper`**: Enforces `content://` image URIs and bitmap decode bounds (`12,000 px` max edge / `50M` max pixels) before running on-device ML Kit `TextRecognition`.
- **`IdentityAnalyzer`**: Evaluates user-provided breach/account risk scenarios (shared password reuse, suspicious login alert, missing 2FA, SIM swap symptoms) and generates immediate containment steps.

---

## 3. Optional AI Enhancement (`GeminiSafetyEngine`)

- **Gate Check & Retry Guard**: Invoked **only** when `aiAnalysisEnabled == true`, `offlineStrictMode == false`, `forceLocalOnly == false`, `isNetworkOnline() == true`, `AppCheckHelper.isExternalAiPermitted() == true`, `canDispatchExternalAi() == true` (checked before dispatch, before failover, and before retries in `ResilientAiOrchestrator`), and redacted text still contains meaningful non-placeholder content.
- **Redaction, Request Scoping & Review**: Both user input and `observedIndicators` are redacted under `SanitizationPolicy.EXTERNAL_AI` (`maskContactIdentifiers = true`), wrapped in `<untrusted_input>...</untrusted_input>`, keyed by `(sessionUid, sessionGeneration, contentType, language, sha256(redactedInput))` to prevent cross-account coalescing, and surfaced in an in-app review preview before submission when PII/secrets are detected.
- **Models & Fallback**: Calls `Firebase.ai.generativeModel("gemini-4-hydrogen")` (`ThinkingLevel.LOW`, `6s` timeout) with bounded streaming (`16,384` chars) and fails over on transient timeouts/429/503/504 errors to `"gemini-3.5-flash-lite"` (`ThinkingLevel.MINIMAL`, `3.5s` timeout). Non-transient 400/401/403/App Check failures return directly to deterministic local results.
- **Deterministic Risk Floor**: Cloud AI output is sanitized via `InputSanitizer.sanitizeAiText()` and **never lowers** a `HIGH_RISK` or `POTENTIAL_RISK` deterministic finding.
