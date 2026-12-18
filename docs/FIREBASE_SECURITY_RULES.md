# Firebase Security Rules — LR (Life & Resilience)

LR enforces backend multi-tenant isolation in `/firestore.rules` (deployed live to `ai-studio-android-lr-817b442a-fef0-47ef-acc1-e9dc0bd794ad`) and `/storage.rules`.

---

## 1. Firestore Security Rules (`/firestore.rules`)

### Core Principles
- **Default Deny**: `match /{document=**} { allow read, write: if false; }` locks out all undefined root collections and arbitrary subcollections.
- **UID Ownership (`isOwner(uid)` + Production-Ready `isOwnerVerified(uid)`)**: Requires `request.auth != null && request.auth.uid == uid` and bounded `isValidId()` (`1..128` chars) on single-document operations, strictly preventing any cross-user read or write (`Alice` vs `Bob`). Under Phase 05's temporary dev/testing policy (aligned with `AuthVerificationPolicy.REQUIRE_EMAIL_VERIFICATION_FOR_ACCESS = false`), `/firestore.rules` authorizes `isOwner(uid)` while keeping `isEmailVerifiedIfPasswordProvider()` and `isOwnerVerified(uid)` defined in-place so strict `email_verified == true` enforcement for password accounts is restored with a single-line rule swap prior to production launch.
- **Deletion Tombstone Lock & Recent-Auth Gate (`/deletionTombstones/{uid}`, `/users/{uid}`)**:
  - Permanent, zero-PII (`status == 'DELETED'`, `schemaVersion`, `createdAt <= request.time`) tombstone created before final `/users/{uid}` deletion (`allow update, delete: if false;`, `allow list: if false;`).
  - `/users/{uid}` `allow create` explicitly checks `!exists(/databases/$(database)/documents/deletionTombstones/$(uid))` so stale tokens or re-auth attempts under a tombstoned UID cannot resurrect deleted accounts.
  - Transitioning `/users/{uid}` to `accountStatus == 'DELETING'` requires `isRecentlyAuthenticated()` (`auth_time` within 300s), and `/users/{uid}` `allow delete` requires `resource.data.accountStatus == 'DELETING' && exists(/databases/$(database)/documents/deletionTombstones/$(uid)) && isRecentlyAuthenticated()`.
- **`DELETING`-State Write Lock (`isAccountNotDeleting(uid)`)**:
  - Blocks creating `/users/{uid}` directly with `accountStatus == 'DELETING'`.
  - Blocks further profile updates once `accountStatus == 'DELETING'` (`resource.data.accountStatus != 'DELETING'`), preventing state reversion (`DELETING -> ACTIVE`).
  - Blocks all subcollection `create` and `update` operations while `users/{uid}.accountStatus == 'DELETING'`, while preserving `allow delete` for verified client-side recursive cleanup.
- **Denial-of-Wallet Ordering**: Evaluates static auth and payload validation helpers (`isOwner`, `isValidId`, `isValid[Entity]`) before relational `exists()` / `getAfter()` lookups.
- **Anti-Enumeration**: `match /users/{uid}` and `match /deletionTombstones/{uid}` explicitly set `allow list: if false;`.
- **Strict Field Allow-Lists, Element-Wise Array Guards, Provider Allowlist, Immutability & Timestamp Bounds**:
  - `hasOnly` / `hasAll` reject privilege escalation fields (`role`, `isAdmin`, `subscriptionTier`), forbidden secret keys (`password`, `rawSms`, `otp`), and `@DocumentId` `id` keys.
  - `linkedProviders` uses an explicit allowlist (`google.com`, `password`, `phone`) via element-wise nested short-circuiting (`isValidProviderList`).
  - `analyses` enforces exact enum allowlists (`contentType`, `assessment`, `processingMode`, `syncStatus` in `['LOCAL_ONLY', 'PENDING_SYNC', 'SYNCED', 'RETRY_REQUIRED']`), element-wise `isStringList(..., maxLen)` type/length validation up to 15 elements, and immutable `createdAt` + `analysisTimestamp` on updates (`toUpdateMap`).
  - `trustedContacts` enforces immutable `createdAt` and `addedAt` on updates.
  - `notifications` enforces content immutability on client updates (`affectedKeys().hasOnly(['read'])` with unchanged `title`, `body`, `category`, `schemaVersion`, and `createdAt`).
  - `reports` enforces `status in ['DRAFT', 'SUBMITTED']`, `sanitizedSummary <= 1200`, optional `referenceNumber <= 64`, and immutable `createdAt` on updates.
  - Enforces `createdAt <= request.time` and `updatedAt <= request.time` (`isValidTimestamp`), `ageEligible == true`, `age` strictly `18..120`, `prefId == 'main'`, `dataRetentionDays` bounded `1..365`, and rejects orphaned subcollection writes.

### Emulator Verification (`/firestore.test.js`)
Executed via `firebase emulators:exec --only firestore --project demo-no-project "FIRESTORE_EMULATOR_HOST='127.0.0.1:8085' node --test firestore.test.js"` (**31/31 passed**, including temporary unverified-email dev parity + cross-user denial, recent `auth_time <= 300s` & tombstone-ordered deletion lock, tombstone recreate lock, element-wise list validation beyond index 0 + disallowed `linkedProviders`, `toUpdateMap` update immutability + retention prune query, partial updates, notification content immutability, saved-only paginated query, enum guards, orphaned subcollection denial, and atomic `WriteBatch` operations).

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
- **Spark Deferral Note**: Profile photo uploads remain gated off (`profile_photo_upload_enabled = false`) under LR's zero-cost Spark policy.
