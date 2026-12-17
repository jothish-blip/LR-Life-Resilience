# Analysis Engine — LR (Life & Resilience)

LR combines fast, deterministic local analyzers with optional, redacted Gemini contextual reasoning (`UniversalAnalysisCoordinator`).

---

## 1. Content Auto-Detection (`ContentTypeDetector`)

When users submit input in **Auto** mode, `ContentTypeDetector` classifies it using structural heuristics:
1. `upi://...` or VPA patterns (`name@bankpsp`) -> `AnalysisType.PAYMENT`
2. Email headers (`Authentication-Results`, `Received:`, `Return-Path:`) or email-styled input -> `AnalysisType.EMAIL`
3. `http://`, `https://`, domain names, or `.apk` URLs -> `AnalysisType.URL`
4. Phone numbers (`+91...`, 10-digit mobile, `1800...`, `*401*...` forwarding codes) -> `AnalysisType.CALL`
5. Raw QR schemes (`WIFI:`, `BEGIN:VCARD`, `MATMSG:`) -> `AnalysisType.QR`
6. Default fallback -> `AnalysisType.MESSAGE`

---

## 2. Deterministic Analyzers (`domain/analysis/`)

- **`MessageAnalyzer`**: Pattern-matches India-specific fraud archetypes: Digital Arrest / CBI / NCB / Cyber Police extortion, KYC/PAN/Aadhaar expiry, unpaid electricity/fastag/challan threats, lottery/prize lures, work-from-home task scams, courier/customs seizures, OTP/PIN solicitation, urgency timers, and embedded suspicious URLs.
- **`UrlAnalyzer`**: Uses `java.net.URI` parsing for raw IP hosts, `http://` cleartext, IDN punycode (`xn--`), typosquatted Indian banks/UPI/gov domains (`sbi`, `hdfc`, `icici`, `paytm`, `phonepe`, `uidai`, `npci`, `parivahan`), risky TLDs (`.xyz`, `.top`, `.click`, `.loan`, `.tk`), shorteners (`bit.ly`, `tinyurl.com`), `@` credential deception, and `.apk` direct downloads.
- **`CallAnalyzer`**: Detects call-forwarding USSD traps (`*401*`, `*21*`), authority/police impersonation cues, international VoIP prefixes impersonating Indian agencies (`+92`, `+44`, `+1`, `+855`, etc.), and suspicious toll-free/IVR patterns.
- **`PaymentAnalyzer`**: Parses `upi://pay` URI parameters (`pa`, `pn`, `am`, `cu`, `tn`, `mode`, `mc`, `mam`), checks VPA handle quality and impersonation terms (`refund`, `support`, `prize`, `cashback`, `kyc`), differentiates Pay vs. Collect flows, and highlights the core rule: **UPI PIN is never required to receive money**.
- **`EmailAnalyzer`**: Inspects raw email headers for `spf=fail/softfail/pass`, `dkim=fail/pass`, `dmarc=fail/pass`, `From` vs. `Reply-To`/`Return-Path` domain mismatch, and risky attachment extensions (`.html`, `.apk`, `.zip`, `.exe`). Explicitly reports `Needs Verification` when raw headers are missing rather than guessing authentication results.
- **`QrAnalyzer`**: Parses decoded QR text into URL, UPI, Wi-Fi, Phone, or plain text, delegating sub-analysis without auto-launching any URI.
- **`ApkAnalyzer`**: Evaluates installed packages and picked `.apk` files for non-Play installer sources (`com.android.vending` vs. sideload/unknown), dangerous permissions (`BIND_ACCESSIBILITY_SERVICE`, `READ_SMS`, `RECEIVE_SMS`, `SYSTEM_ALERT_WINDOW`, `REQUEST_INSTALL_PACKAGES`, `READ_CALL_LOG`, `READ_CONTACTS`), and toxic permission combinations.
- **`OcrAndImageHelper`**: Runs on-device ML Kit `TextRecognition` on user-selected screenshots and routes extracted text to `UniversalAnalysisCoordinator`.
- **`IdentityAnalyzer`**: Evaluates user-provided breach/account risk scenarios (shared password reuse, suspicious login alert, missing 2FA, SIM swap symptoms) and generates immediate containment steps.

---

## 3. Optional AI Enhancement (`GeminiSafetyEngine`)

- Invoked **only** when `aiAnalysisEnabled == true`, `offlineStrictMode == false`, `isOffline == false`, and the user did not choose local-only mode.
- Uses `Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel("gemini-2.5-flash")` with structured JSON prompting.
- **Deterministic Risk Floor**: Cloud AI can clarify context and explain manipulation tactics, but it **never lowers** a `HIGH_RISK` deterministic finding to `LIKELY_SAFE`.
