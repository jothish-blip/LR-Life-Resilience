# Firestore Data Model — LR (Life & Resilience)

LR stores all user-associated data inside named Firestore database **`ai-studio-android-lr-817b442a-fef0-47ef-acc1-e9dc0bd794ad`** under strict per-UID hierarchy (`/users/{uid}/...`), matching `/firebase-blueprint.json` and `/app/src/main/java/com/example/data/model/CloudModels.kt`.

---

## 1. Collection Hierarchy

```text
/users/{uid}                                 (CloudUserProfile)
   ├── /preferences/main                     (CloudUserPreferences)
   ├── /analyses/{analysisId}                (CloudAnalysisRecord)
   ├── /trustedContacts/{contactId}          (CloudTrustedContact)
   ├── /safetyChecklists/{checklistDocId}    (SafetyChecklistDoc)
   ├── /consents/{consentId}                 (CloudConsentRecord)
   ├── /reports/{reportId}                   (CloudIncidentReport)
   └── /notifications/{notificationId}       (CloudNotificationRecord)
```

---

## 2. Document Schemas & Constraints

### `/users/{uid}` (`CloudUserProfile`)
- **Required fields**: `uid` (must match path `{uid}`), `firstName` (`1..80`), `lastName` (`1..80`), `ageEligible` (must be `true`), `country` (`1..80`), `stateOrRegion` (`1..80`), `preferredLanguage` (`en` | `te` | `hi`), `profession` (`1..80`), `onboardingCompleted` (bool), `privacyAcknowledged` (bool), `aiConsentGranted` (bool), `accountStatus` (`ACTIVE` | `DELETING`), `schemaVersion` (`1`), `createdAt` (immutable server timestamp), `updatedAt` (server timestamp).
- **Optional fields**: `age` (integer `18..120`), `cityOrTown`, `discoverySource`, `photoStoragePath`, `photoDownloadUrl`, `linkedProviders` (list, `<= 5`). Null optionals are stripped in `CloudUserProfile.toCreateMap()`.

### `/users/{uid}/preferences/main` (`CloudUserPreferences`)
- Strict document ID **`main`** enforced by `firestore.rules`.
- Fields: `themeMode` (`LIGHT` | `DARK` | `SYSTEM`), `language` (`en` | `te` | `hi`), `localOnlyProcessing`, `aiAssistedAnalysis`, `externalAiConsentGranted`, `saveAnalysisHistory`, `redactSensitiveInfo`, `dataRetentionDays` (`1..365`), `notificationsEnabled`, `safetyRemindersEnabled`, `analysisNotificationsEnabled`, `schemaVersion`, `updatedAt`.

### `/users/{uid}/analyses/{analysisId}` (`CloudAnalysisRecord`)
- Represents a **complete sanitized analysis record** (`toCreateMap()` passes all strings/lists through `InputSanitizer` + `SensitiveDataRedactor` with `SanitizationPolicy.FUTURE_CLOUD_SYNC` and `maskContactIdentifiers = true`).
- Fields: `contentType`, `sanitizedTitle`, `assessment`, `threatCategories`, `summary`, `whyItMatters`, `observedIndicators`, `inferredIndicators`, `recommendedActions`, `verificationSteps`, `limitations`, `evidenceSources`, `extractedArtifacts`, `technicalDetails`, `processingMode`, `analysisTimestamp`, `saved`, `syncStatus`, `schemaVersion`, `createdAt`, `updatedAt`.
- `@DocumentId val id` is read-only in Kotlin and intentionally **omitted** from Firestore write payloads to satisfy strict `keys().hasOnly(...)` rules.

### `/users/{uid}/trustedContacts/{contactId}` (`CloudTrustedContact`)
- Fields: `name` (`1..80`), `phoneOrHandle` (`<= 64`), `relationship` (`1..40`), `addedAt`, `schemaVersion`, `createdAt`, `updatedAt`.

### `/users/{uid}/safetyChecklists/{checklistDocId}` (`SafetyChecklistDoc`)
- Fields: `checklistId`, `itemId`, `checked` (bool), `schemaVersion`, `updatedAt`.

### `/users/{uid}/consents/{consentId}` (`CloudConsentRecord`)
- Auditable privacy, AI, and legacy migration consent logs: `consentType`, `granted`, `policyVersion`, `recordedAt`, `schemaVersion`, `updatedAt`.

### `/users/{uid}/reports/{reportId}` (`CloudIncidentReport`)
- Sanitized cybercrime incident drafts/references (`SanitizationPolicy.FUTURE_CLOUD_SYNC` applied before write): `title`, `category`, `sanitizedSummary`, `referenceNumber` (optional), `status` (`DRAFT` | `SUBMITTED`), `schemaVersion`, `createdAt`, `updatedAt`.

### `/users/{uid}/notifications/{notificationId}` (`CloudNotificationRecord`)
- Fields: `title`, `body`, `category`, `read` (bool), `schemaVersion`, `createdAt`.

---

## 3. Composite Indexes (`/firestore.indexes.json`)

1. `analyses`: `saved ASC, analysisTimestamp DESC`
2. `analyses`: `contentType ASC, analysisTimestamp DESC`
3. `notifications`: `read ASC, createdAt DESC`
