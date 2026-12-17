# User Onboarding — LR (Life & Resilience)

LR replaces its earlier generic local-only tutorial with an **authenticated, 6-step personalized onboarding workflow** (`features/onboarding/PersonalizedOnboardingScreen.kt`), completed once per Firebase UID and persisted directly to Cloud Firestore.

---

## 1. Trigger & Navigation Rules

- After authenticating (and verifying email if using password-only registration), `LrMainViewModel.handleAuthUserChanged()` verifies the active session is not revoked or disabled and fetches `/users/{uid}` via `CloudUserRepository.fetchUserProfileDetailed(uid)`.
- Transient Firestore failures enter `AuthSessionState.ProfileLoadFailed` (never misrouting an existing account into new onboarding).
- Only when the server confirms the profile does not exist (`NotCreatedYet`) or `onboardingCompleted == false` does `sessionState` transition to `AuthSessionState.AuthenticatedOnboardingIncomplete(user, sessionGeneration)` and render `PersonalizedOnboardingScreen` scoped by `key(session.user.uid)`.
- `BackHandler` steps backward within `0..5` rather than bypassing onboarding. Users can also tap **Sign Out** if they wish to switch accounts.

---

## 2. Six-Step Progressive Flow

| Step | Fields Collected | Validation / Notes |
|---|---|---|
| **1. Identity & Adult Age** | `firstName`, `lastName`, numeric `age` (years) | Pre-fills First/Last Name when provided by Google Display Name. Both names non-blank + integer `age` in **`18..120`** (`AuthValidators.validateAdultAgeYears`) required (enforced both client-side and in `firestore.rules`). Held strictly in volatile `remember(user.uid)`. |
| **2. Location & Language** | `country` (default `"India"`), `stateOrRegion`, `cityOrTown` (optional), `preferredLanguage` (`en`, `te`, `hi`) | Selecting a language calls `onLanguagePreview` immediately so onboarding copy updates live in English, Telugu, or Hindi. `country` and `stateOrRegion` required. |
| **3. Profession** | Quick presets (`Student`, `Salaried`, `Self-employed`, `Business`, `Homemaker`, `Senior Citizen`, `Other`) or custom `profession` text | Required (`<= 80` chars). Helps contextualize LR guidance. |
| **4. Discovery Source & Initials Preview** | Optional `discoverySource` (`Friend or family`, `News`, `School / College`, `Social media`, `Search`) + monochrome initials avatar preview (`ProfileAvatarCircle`) | Completely optional (can skip). Cloud Storage photo upload is omitted on the Spark free tier. |
| **5. Privacy & AI Consent** | Mandatory `privacyAcknowledged` checkbox + independent optional `aiConsentGranted` toggle | Clearly distinguishes cloud-synced safety records (`MemoryCacheSettings`) from optional redacted Gemini AI. `privacyAcknowledged == true` required. |
| **6. Review & Complete** | Summary card of entered details (including `age`) + **Complete Setup** CTA (`onboarding_primary_button`) | Commits `CloudUserProfile` (`onboardingCompleted = true`), `CloudUserPreferences`, auditable `Consents` (`PRIVACY_POLICY`, `EXTERNAL_GEMINI_AI`), and welcome notification **atomically** in one Firestore `WriteBatch` (`completeOnboardingAtomically`). |

Verified end-to-end across all 6 steps in `LrComposeUiTest`.
