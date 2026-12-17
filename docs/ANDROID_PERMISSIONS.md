# Android Permissions & Play Policy Compliance

LR follows strict **least-privilege** manifest declarations aligned with Google Play Developer Program policies.

---

## 1. Declared Permissions (`AndroidManifest.xml`)

| Permission | Type | Why Required | Runtime Flow |
|---|---|---|---|
| `android.permission.INTERNET` | Normal | Optional Firebase AI Logic (`Firebase.ai`) and App Check verification when user opts in. | Install-time only |
| `android.permission.ACCESS_NETWORK_STATE` | Normal | Check connectivity before attempting optional AI analysis; cleanly fall back offline. | Install-time only |
| `android.permission.CAMERA` | Dangerous (`required="false"`) | Live QR code scanning inside `QrScannerScreen`. | Requested in-context via `ActivityResultContracts.RequestPermission()`; Photo Picker fallback remains available if denied. |
| `android.permission.POST_NOTIFICATIONS` | Dangerous (API 33+) | Optional safety reminder notifications via `NotificationHelper`. | Requested only when user opts into reminders. |

`<uses-feature android:name="android.hardware.camera" android:required="false" />` ensures Chromebooks, tablets, or devices without cameras can still install LR.

---

## 2. Manifest, Network & Backup Hardening

- **Cleartext Network Disabled**: `android:networkSecurityConfig="@xml/network_security_config"` (`cleartextTrafficPermitted="false"`) prevents unencrypted HTTP transport at the OS layer across all SDKs and app code.
- **Backup & Device Transfer Disabled**: `android:allowBackup="false"` paired with `backup_rules.xml` and `data_extraction_rules.xml` explicitly excludes `room`/`databases/`, `datastore/`, and `cache/` directories from Auto Backup and Device-to-Device transfer.
- **Safe Launcher Configuration**: `MainActivity` sets `launchMode="singleTop"` and validates incoming `ACTION_SEND` payloads (`content://` images and length-bounded text).

---

## 3. Zero-Permission & Intent Alternatives Used

- **Screenshots & QR Gallery Images**: Uses `ActivityResultContracts.PickVisualMedia` (Android Photo Picker) enforcing `content://` URIs. `READ_EXTERNAL_STORAGE` and `READ_MEDIA_IMAGES` are **never** declared.
- **Share Intake (`ACTION_SEND`)**: Accepts shared `text/plain` and `image/*` explicitly sent by the user from SMS, WhatsApp, or browsers—no `READ_SMS` or `BIND_ACCESSIBILITY_SERVICE`.
- **Installed App Audit (`<queries>`)**: Uses standard `<intent>` queries for `ACTION_MAIN` + `CATEGORY_LAUNCHER`, `https`, and `ACTION_DIAL`, avoiding broad `QUERY_ALL_PACKAGES`.
