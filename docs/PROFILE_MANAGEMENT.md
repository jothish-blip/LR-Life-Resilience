# Profile Management & Account Security — LR (Life & Resilience)

LR provides self-service profile editing, monochrome initials avatars, and connected sign-in management across `features/profile/ProfileAndAvatarScreens.kt`, `features/profile/AccountSecurityScreen.kt`, and `data/remote/ProfilePhotoManager.kt`.

---

## 1. Profile Screen (`ProfileScreen`)

Accessible directly from the **Home Screen profile shortcut chip** (`home_profile_shortcut`) or **Settings**:
- Displays the user's crisp monochrome **`ProfileAvatarCircle`** (computed initials badge; Cloud Storage upload UI is omitted under LR's zero-cost Spark policy), `fullName`, primary email/sign-in method, `CloudSyncStatusChip`, and an **Account Overview** summary (without exposing raw internal Firebase UIDs).
- Editable fields (held strictly in volatile `remember(profile?.uid, user.uid)`):
  - `firstName`, `lastName`
  - numeric `age` (`18..120`, validated via `AuthValidators.validateAdultAgeYears`)
  - `country`, `stateOrRegion`, `cityOrTown`
  - `profession`, `discoverySource`
  - `preferredLanguage` (`en`, `te`, `hi`)
- Saving calls `LrMainViewModel.updateProfile()` -> `CloudUserRepository.updateProfileFields()` (guarding session generation and syncing `language` to cloud preferences and device shell).
- Includes direct entry points for **Account Security & Linked Methods** (`AccountSecurityScreen`), **Sign Out**, and **Delete Account Permanently** (`AccountDeletionScreen`).

---

## 2. Account Security (`AccountSecurityScreen`)

- Split cleanly from `ProfileAndAvatarScreens.kt` into `features/profile/AccountSecurityScreen.kt` for maintainability.
- Manages linked providers (Google Sign-In and Email/Password, plus Phone OTP strictly when `BuildConfig.DEBUG && FirebaseProvider.isAuthEmulatorConfigured()`), blocks unlinking the last remaining sign-in method, provides password updates with confirmation validation, email updates via `verifyBeforeUpdateEmail`, and `ReauthenticationDialog`.

---

## 3. Avatar Privacy Policy (`ProfilePhotoManager`)

- **Spark Zero-Cost Enforcement**: `RemoteConfigHelper.snapshot.value.profilePhotoUploadEnabled` defaults to `false`, so `ProfilePhotoManager.uploadAvatarBytes` fails closed without issuing Storage uploads, and onboarding/profile screens render initials avatars cleanly without requesting camera/gallery avatar capture.
- **Zero Disk Image Cache**: If decoded in memory, bitmaps are cropped center-square, EXIF-stripped, held strictly in RAM `StateFlow`, and wiped immediately in `clearInMemoryCache()` on sign-out or UID change.
