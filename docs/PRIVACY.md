# Privacy & Data Handling — LR (Life & Resilience)

LR is designed so sensitive personal information stays on the user's device by default.

---

## 1. Local Storage Inventory

| Data Category | Storage Mechanism | Encryption / Protection | Retention |
|---|---|---|---|
| **Analysis History** | Room (`analysis_records` table) | App sandbox private storage; no raw OTP/PIN collection encouraged | User-controlled (single delete or "Delete All Local Data") |
| **Trusted Contacts** | Room (`trusted_contacts` table) | **AES-256-GCM** via `AndroidKeyStore` (`CryptoManager`) | User-controlled (delete per contact or wipe all) |
| **Safety Checklists** | Room (`checklist_states` table) | App sandbox private storage | User-controlled |
| **App Preferences** | Jetpack DataStore (`lr_prefs`) | App sandbox private storage | Persists across restarts until app uninstall or reset |

---

## 2. What Leaves the Device (and When)

- **Default State (`aiAnalysisEnabled = false`)**: **Zero bytes** of user input leave the device.
- **Opt-In State (`aiAnalysisEnabled = true` and user does not tap "Analyze Locally")**:
  - `SensitiveDataRedactor.redactForExternalAi()` masks phone numbers, Aadhaar-like numbers, PAN numbers, UPI handles, card/account digits, OTPs, and emails **before** calling `Firebase.ai`.
  - Redacted content is sent via Firebase AI Logic (protected by Firebase App Check) strictly to generate plain-language safety reasoning.
  - LR does not run a custom backend database, analytics tracker, ad SDK, or telemetry collector.

---

## 3. Data Never Collected

LR **never** asks for, collects, or transmits:
- Bank account credentials or passwords
- UPI PINs, ATM PINs, or card CVVs
- Government ID uploads or biometrics
- Background SMS logs, call logs, or contact lists
- Device location (GPS/Wi-Fi)

---

## 4. User Controls

- **Consent at Onboarding & Settings**: Explicit toggle for Optional AI Assistance and Strict Offline Mode.
- **Per-Scan Control**: Users can analyze locally without cloud AI on any scan.
- **Instant Deletion**: Users can delete individual history entries, clear all history, or execute a full local data wipe from Settings.
- **History Export**: Export analysis summaries as structured JSON via Android's system Share sheet only when triggered by the user.
