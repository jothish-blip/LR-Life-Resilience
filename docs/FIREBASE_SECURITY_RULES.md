# Firebase Security Rules — LR (Life & Resilience)

LR enforces backend multi-tenant isolation in `/firestore.rules` (deployed live to `ai-studio-android-lr-817b442a-fef0-47ef-acc1-e9dc0bd794ad`) and `/storage.rules`.

---

## 1. Firestore Security Rules (`/firestore.rules`)

### Core Principles
- **Default Deny**: `match /{document=**} { allow read, write: if false; }` locks out all undefined root collections and arbitrary subcollections.
- **UID Ownership (`isOwnerVerified(uid)`)**: Requires `request.auth != null && request.auth.uid == uid` AND enforces `request.auth.token.email_verified == true` whenever `sign_in_provider == 'password'` (`isEmailVerifiedIfPasswordProvider()`).
- **`DELETING`-State Write Lock (`isAccountNotDeleting(uid)`)**:
  - Blocks creating a `/users/{uid}` profile directly with `accountStatus == 'DELETING'`.
  - Blocks further profile updates once `accountStatus == 'DELETING'` (`resource.data.accountStatus != 'DELETING'`), preventing state reversion (`DELETING -> ACTIVE`).
  - Blocks all subcollection `create` and `update` operations while `users/{uid}.accountStatus == 'DELETING'`, while preserving `allow delete: if isOwnerVerified(uid)` for verified client-side recursive cleanup.
- **Anti-Enumeration**: `match /users/{uid}` explicitly sets `allow list: if false;` to block root `/users` queries.
- **Strict Field Allow-Lists, Size/Type Caps & Timestamp Bounds**:
  - Uses `hasOnly` / `hasAll` to reject privilege escalation fields (`role`, `isAdmin`, `subscriptionTier`), forbidden secret fields (`password`, `rawSms`, `otp`), and `@DocumentId` `id` keys.
  - Enforces `createdAt <= request.time` and `updatedAt <= request.time` (`isValidTimestamp`) and preserves immutable `uid` and `createdAt` on updates.
  - Enforces `data.ageEligible == true`, optional integer `age` strictly in `18..120`, `prefId == 'main'`, and `dataRetentionDays` bounded `1..365`.
  - Rejects orphaned subcollection writes when `/users/{uid}` does not exist (using `getAfter(...)` inside atomic `WriteBatch` onboarding writes).

### Emulator Verification (`/firestore.test.js`)
Executed via `FIRESTORE_EMULATOR_HOST="127.0.0.1:8085" node --test firestore.test.js` (**22/22 passed**, including orphaned subcollection denial and atomic onboarding `WriteBatch` tests).

---

## 2. Cloud Storage Security Rules (`/storage.rules`)

```javascript
match /users/{uid}/profile/{fileName} {
  allow read: if isOwner(uid);
  allow create, update: if isOwner(uid)
    && (fileName == 'avatar.jpg' || fileName == 'avatar.png' || fileName == 'avatar.webp')
    && request.resource != null
    && request.resource.size > 0
    && request.resource.size <= 2 * 1024 * 1024
    && request.resource.contentType.matches('image/(jpeg|png|webp)');
  allow delete: if isOwner(uid);
}
```

- Locked to owning UID, strict image filenames/MIME types, and `2 MB` size limit.
- **Spark Deferral Note**: Profile photo uploads are gated off (`profile_photo_upload_enabled = false`) until Cloud Storage bucket creation is approved outside zero-cost Spark development.
