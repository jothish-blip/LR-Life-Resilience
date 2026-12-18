# Authentication Manual Test Guide — LR (Life & Resilience)

This checklist covers the owner-executed **Firebase Console checks** and **interactive device / Streaming Emulator tests** that complement the 81 automated Android tests and 29 Firestore emulator rules tests.

---

## 1. Pre-Test Firebase Console Checklist (Zero-Cost Spark Plan)

1. **Billing Plan Verification**:
   - Open Firebase Console (`gen-lang-client-0489032990`) > **Usage and billing**.
   - Confirm the project remains on the **Spark (No-Cost)** plan with zero linked Cloud Billing account.
   - Leave Cloud Storage avatar upload, Cloud Functions, and live Phone SMS OTP unactivated.
2. **Sign-In Providers (`Authentication > Sign-in method`)**:
   - Confirm **Google** is **Enabled** (already provisioned via `app/google-services.json` and debug keystore SHA-1 `6E:F8:32:DD:99:80:DA:CA:37:07:BC:D0:B4:09:1F:14:FF:47:6A:30`).
   - Confirm **Email/Password** is **Enabled** (zero-cost on Spark; leave **Email link (passwordless)** disabled — removed in LR-P03).
   - Confirm **Anonymous** authentication remains **Disabled**.
3. **App Check Debug Token (Debug Builds Only)**:
   - When running Gemini AI calls on a real device/emulator, capture the debug UUID from Logcat (`DebugAppCheckProvider`) and register it under *Firebase Console > App Check > Apps > Manage debug tokens*.

---

## 2. Interactive Test Scenarios

### Scenario A — Email & Password Registration, Temporary Dev Policy, Verification & Login
1. Launch LR cleanly (`Welcome` screen), verify the single compact **Language** dropdown (`EN` / `TE` / `HI`), and tap **Continue with Email & Password**.
2. Switch to **Create Account**: verify mismatched **Password** and **Confirm Password** are rejected inline; enter valid matching credentials and submit.
3. Verify temporary dev/testing flow (`AuthVerificationPolicy.REQUIRE_EMAIL_VERIFICATION_FOR_ACCESS = false`): LR sends a real verification email (or reports an honest dispatch notice if throttled), transitions directly into **Personalized Onboarding Step 1**, and preserves genuine `emailVerified = false` status.
4. After onboarding, inspect **Profile** and **Account Security**: confirm the non-blocking **"Verify Your Email"** card appears with working **Resend verification** and **Check status** controls, and confirm tapping the Inbox bell icon on Home opens **Notifications** (`LrNotificationsSheet`).
5. Before production release, set `AuthVerificationPolicy.REQUIRE_EMAIL_VERIFICATION_FOR_ACCESS = true` in `AuthModels.kt` and switch `/firestore.rules` back to `isOwnerVerified(uid)`.

### Scenario B — Account Recovery Flow
1. On **Email & Password**, tap **Forgot Password / Account Recovery**.
2. Inspect the guided recovery paths (password reset email, unreceived verification email, lost Google account access, and lost email inbox recovery).
3. Submit a password reset email and verify clean confirmation without leaked sensitive strings.

### Scenario C — Personalized Onboarding (Adult Age & Atomic Write)
1. Step 1: Verify empty/under-18/over-120 ages are rejected with clear guidance; enter valid `First Name`, `Last Name`, and adult `Age` (`18..120`).
2. Step 2: Select Country, State, Language (`en` / `te` / `hi`), and verify immediate trilingual copy preview.
3. Steps 3–5: Select Profession, optional Discovery Source (note initials preview, no avatar upload prompt), confirm mandatory Privacy Acknowledgement, and optionally toggle Gemini AI consent.
4. Step 6: Review summary including adult `age` and tap **Complete Setup**. Verify Firestore Console shows atomic creation of `/users/{uid}`, `/users/{uid}/preferences/main`, `/users/{uid}/consents/*`, and `/users/{uid}/notifications/*`.

### Scenario D — Google Sign-In & Multi-User Isolation
1. Open **Profile** -> verify **Account Overview** shows masked/account info without raw Firebase UID.
2. Tap **Sign Out**, sign in with a **Google** account (distinct UID).
3. Confirm Account A's history, contacts, reports, and AI consent state are completely absent from Account B, and that relaunching or backgrounding preserves zero credentials/PII in Android saved state (`remember`).

### Scenario E — Account Security & Permanent Deletion
1. Open **Profile** -> **Account Security**: test password update confirmation mismatch guard, linked provider badges, and attempt to unlink the sole provider (verify blocked cleanly).
2. Open **Delete Account Permanently**:
   - Verify the Spark-tier token-expiry disclosure note is visible.
   - Verify the Delete CTA stays disabled until exact `DELETE` is typed.
   - Trigger deletion with a stale login session (> 5 min) -> confirm **ReauthenticationDialog** appears *before* `/users/{uid}` is marked `DELETING`.
   - Re-authenticate cleanly and confirm deletion completes, returning to **Welcome** and removing `/users/{uid}` and the Firebase Auth user.
