# User Onboarding — LR (Life & Resilience)

LR replaces its earlier generic local-only tutorial with an **authenticated, 6-step personalized onboarding workflow** (`features/onboarding/PersonalizedOnboardingScreen.kt`), completed once per Firebase UID and persisted directly to Cloud Firestore.

---

## 1. Trigger & Navigation Rules

- After authenticating (and verifying email if using password-only registration), `LrMainViewModel.handleAuthUserChanged()` fetches `/users/{uid}` from Firestore.
- If no profile exists or `onboardingCompleted == false`, `sessionState` transitions to `AuthSessionState.AuthenticatedOnboardingIncomplete(user, sessionGeneration)` and `LrAppRoot` renders `PersonalizedOnboardingScreen` scoped by `key(session.user.uid)`.
- `BackHandler` steps backward within `0..5` rather than bypassing onboarding. Users can also tap **Sign Out** if they wish to switch accounts.

---

## 2. Six-Step Progressive Flow

| Step | Fields Collected | Validation / Notes |
|---|---|---|
| **1. Identity & Age Eligibility** | `firstName`, `lastName`, `ageEligible` (`13+` confirmation checkbox) | Pre-fills First/Last Name when provided by Google Display Name. Both names non-blank + `ageEligible == true` required (enforced both client-side and in `firestore.rules`). |
| **2. Location & Language** | `country` (default `"India"`), `stateOrRegion`, `cityOrTown` (optional), `preferredLanguage` (`en`, `te`, `hi`) | Selecting a language calls `onLanguagePreview` immediately so onboarding copy updates live in English, Telugu, or Hindi. `country` and `stateOrRegion` required. |
| **3. Profession** | Quick presets (`Student`, `Salaried`, `Self-employed`, `Business`, `Homemaker`, `Senior Citizen`, `Other`) or custom `profession` text | Required (`<= 80` chars). Helps contextualize LR guidance. |
| **4. Discovery Source & Optional Photo** | Optional `discoverySource` (`Friend or family`, `News`, `School / College`, `Social media`, `Search`) + optional profile photo via Android Photo Picker | Completely optional (can skip). Photo is cropped square and EXIF-stripped in RAM (`ProfilePhotoManager.decodeAndCompressFromUri`) pending completion. |
| **5. Privacy & AI Consent** | Mandatory `privacyAcknowledged` checkbox + independent optional `aiConsentGranted` toggle | Clearly distinguishes cloud-synced safety records (`MemoryCacheSettings`) from optional redacted Gemini AI. `privacyAcknowledged == true` required. |
| **6. Review & Complete** | Summary card of entered details + **Complete Setup** CTA (`onboarding_primary_button`) | Uploads optional avatar to Storage (`users/{uid}/profile/avatar.jpg`), writes `CloudUserProfile` (`onboardingCompleted = true`), `CloudUserPreferences`, and auditable `Consents` (`PRIVACY_POLICY`, `EXTERNAL_GEMINI_AI`) to Firestore. |

Verified end-to-end across all 6 steps in `LrComposeUiTest`.
