# Firebase Emulator Testing Guide — LR (Life & Resilience)

LR validates Firestore backend rules locally without cloud writes or billing using `@firebase/rules-unit-testing` and the Cloud Firestore Emulator on `127.0.0.1:8085`.

---

## 1. Environment & Emulator Separation

- **Configuration (`/firebase.json`)**:
  - Declares **only** the single named Firestore database (`ai-studio-android-lr-817b442a-fef0-47ef-acc1-e9dc0bd794ad`) bound to `firestore.rules`. (Multiple DB entries are omitted because Cloud Firestore Emulator silently bypasses rules evaluation when more than one DB is listed.)
  - Uses port `8085` (host `127.0.0.1`) to avoid conflict with container port `8080`.
- **Android Build Isolation (`FirebaseProvider`)**:
  - Production/release builds NEVER connect to any emulator (`FirebaseProvider.isEmulatorAllowedInCurrentBuild()` returns `BuildConfig.DEBUG`).
  - `FirebaseProvider.configureEmulatorForDebugOnly(...)` refuses non-debug execution and allows only `127.0.0.1`, `localhost`, or `10.0.2.2`. It is never auto-invoked on startup.

---

## 2. Running the 31-Case Security Rules Suite (`/firestore.test.js`)

Start the Firestore emulator once (detached) if not already listening on `127.0.0.1:8085`:

```bash
curl -s -o /dev/null http://127.0.0.1:8085 || (setsid nohup firebase emulators:start --only firestore --project demo-no-project > /tmp/firebase-emulators.log 2>&1 < /dev/null &)
for i in $(seq 1 90); do curl -s -o /dev/null http://127.0.0.1:8085 && break; sleep 1; done
```

Run the suite against the warm emulator:

```bash
FIRESTORE_EMULATOR_HOST="127.0.0.1:8085" node --test firestore.test.js
```

---

## 3. Coverage Matrix (All 31 Scenarios Passing)

1. Unauthenticated reads rejected across `users/{uid}`, `/users`, subcollections, and unknown paths.
2. Unauthenticated writes rejected across `users/{uid}` and subcollections.
3. Authenticated owner profile create and read succeeds.
4. Authenticated owner `/users` root listing rejected (anti-enumeration).
5. Cross-user (`Bob`) read denial on `Alice`'s profile, analyses, and preferences.
6. Cross-user (`Bob`) write, update, and delete denial across `Alice`'s profile and subcollections.
7. Password-provider user with `email_verified: false` is permitted on own profile under temporary deferred-verification parity (`isOwner`) while blocked from cross-user access; `isOwnerVerified` helper remains defined for production swap.
8. Password-provider user with `email_verified: true` succeeds on own profile and subcollections.
9. Owner `analyses` create, partial update (`saved`), `createdAt` immutability, `@DocumentId` `id` rejection, and delete.
10. Profile rejects forged `uid` on create and rejects mutating immutable `uid` / `createdAt` on update.
11. Rejects forged privilege fields (`role`, `isAdmin`, `subscriptionTier`) and raw secret keys (`password`, `rawSms`).
12. Rejects invalid field types (`ageEligible: false`, unsupported language, invalid `dataRetentionDays`, string `threatCategories`).
13. Rejects oversized strings and arrays (`firstName > 80`, `linkedProviders > 5`, `summary > 800`).
14. Rejects tampered future timestamps (`createdAt` / `updatedAt > request.time`).
15. Enforces strict `preferences/main` document ID (denies `preferences/other`).
16. Verifies owner CRUD & `createdAt` immutability across `trustedContacts`, `safetyChecklists`, `consents`, `reports`, and `notifications`.
17. Verifies Kotlin-mirrored ordered & `.limit(...)` queries succeed cleanly on empty subcollections.
18. Enforces `accountStatus == 'DELETING'` lock (blocks subcollection creates/updates and profile revert `DELETING -> ACTIVE`, while permitting owner `delete` across subcollections and user root).
19. Undefined root collections (`/admin`, `/public`, `/config`) denied by default-deny rule.
20. Arbitrary unmodeled subcollections (`/users/{uid}/privateVault`) denied by default-deny rule.
21. Orphaned subcollection writes fail when `/users/{uid}` does not exist yet.
22. Atomic onboarding `WriteBatch` creates profile, preferences, consents, and welcome notification together.
23. Deletion tombstones allow owner create/get and block listing, cross-user access, and mutation/deletion.
24. Deletion tombstones reject PII fields (`email`), invalid status, or future timestamps.
25. Tombstoned UID cannot recreate `/users/{uid}` profile after deletion.
26. Partial updates across `users/{uid}`, `preferences/main`, `reports`, and `notifications` enforce immutability (only `read` mutable on notifications; invalid report status, >1200 summary, and `createdAt` changes rejected).
27. Kotlin-mirrored saved-only `analyses` query (`where("saved", "==", true).orderBy("analysisTimestamp", "desc").limit(50)`) succeeds for owner, fails cross-user, rejects immutable `analysisTimestamp` mutation, invalid enums, and non-string list entries.
28. Atomic consent + preference + profile `WriteBatch` update succeeds and oversized document IDs (`> 128` chars) fail `isValidId`.
29. Analysis `toUpdateMap`-style full update preserves immutable timestamps and retention prune query succeeds.
30. Element-wise string list validation rejects invalid elements beyond index 0 and disallowed `linkedProviders`.
31. Stale `auth_time` (`> 300s`) blocks `DELETING` transition and tombstone-ordered `/users/{uid}` deletion (direct delete without tombstone blocked).
