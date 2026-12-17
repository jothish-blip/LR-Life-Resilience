# Product Specification — LR (Life & Resilience)

## 1. Vision & Audience

**LR — Life & Resilience** ("Check before you trust") is a calm, dignified, high-contrast digital safety companion designed for Indian digital users—including families, students, senior citizens, and first-time smartphone users across Tier-2/3 cities and rural areas.

Instead of fear-mongering dashboards, neon warning banners, or fake antivirus percentages, LR gives users a fast, readable second opinion before they click a link, pay a UPI request, scan a QR code, answer a threatening call, or install an APK.

---

## 2. Core User Journeys

1. **First-Run Onboarding (`OnboardingScreen`)**:
   - 4 uncluttered steps: Welcome (`LR.`), Protection Scope, Privacy & AI Consent (Explicit Local-Only vs. Optional AI toggle), and Language & Monochrome Theme selection (`English`, `తెలుగు`, `हिन्दी`; Light / Dark / System).
2. **Quick Safety Check (`HomeScreen` -> `AnalyzeScreen` -> `AnalysisResultScreen`)**:
   - Paste or Share any message, URL, phone number, UPI URI/VPA, or email header.
   - Automatic content-type detection (`ContentTypeDetector`) with manual mode override (`Message`, `URL`, `Phone`, `UPI`, `Email`, `QR`, `Account`).
   - Deterministic result immediately rendered with Risk Level (`Likely Safe`, `Caution`, `High Risk`, `Needs Verification`), plain-language explanation, detected patterns, red flags, verified signals, and checklist of next steps.
3. **QR Code Verification (`QrScannerScreen`)**:
   - Live CameraX preview or Photo Picker image scan via ML Kit Barcode Scanning.
   - Decodes payload into plain text and analyzes URL / UPI / Phone / Wi-Fi / Text **without ever auto-opening**.
4. **Screenshot OCR Inspection (`AnalyzeScreen` -> `OcrAndImageHelper`)**:
   - Pick any chat/payment/SMS screenshot via Photo Picker; extract text on-device via ML Kit Text Recognition; inspect via Universal Analysis.
5. **App & APK Audit (`ApkInspectorScreen`)**:
   - Browse installed user apps or inspect a shared `.apk` file via `PackageManager`: installer origin (sideload vs. store), dangerous permissions, and high-risk combinations (e.g., Accessibility + SMS/Overlay + Unknown Installer).
6. **Personal Safety, Scam Library & Emergency Playbooks (`SafetyCenterScreen`)**:
   - Categorized guidance for Digital Arrest, UPI Collect Fraud, KYC/Electricity Scams, Fake Jobs, Parcel Scams, Sextortion, and Senior Citizen Fraud.
   - Interactive Emergency Playbooks with one-tap Text-to-Speech (TTS) audio readout.
7. **India Cybercrime Reporting (`CybercrimeReportingScreen`)**:
   - Actionable guidance and one-tap dial/open actions for **1930** Helpline, `cybercrime.gov.in`, and **Sanchar Saathi** (`sancharsaathi.gov.in`), plus structured incident note export.
8. **Trusted Contacts & Identity Checklists (`TrustedContactsScreen`, `IdentitySafetyScreen`)**:
   - Store encrypted family/friend verification contacts and track completion of WhatsApp, UPI, Banking, Email, and SIM hardening steps.
9. **Activity & Attack Laboratory (`ActivityScreen`, `AttackLabScreen`, `SettingsScreen`)**:
   - Review, search, filter, export, and delete past inspections; test synthetic India scam cases in Attack Lab; customize theme, language, AI consent, and offline preferences.
