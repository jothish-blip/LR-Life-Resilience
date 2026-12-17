# Profile Management & Avatar Privacy — LR (Life & Resilience)

LR provides full self-service profile editing, EXIF-stripped RAM-cached avatar management, and connected sign-in management inside `features/profile/ProfileAndAvatarScreens.kt` and `data/remote/ProfilePhotoManager.kt`.

---

## 1. Profile Screen (`ProfileScreen`)

Accessible directly from the **Home Screen profile shortcut chip** (`home_profile_shortcut`) or **Settings**:
- Displays the user's `ProfileAvatarCircle` (RAM `ImageBitmap` or computed initials badge), `fullName`, primary UID email/phone, `CloudSyncStatusChip`, and editable fields:
  - `firstName`, `lastName`
  - `country`, `stateOrRegion`, `cityOrTown`
  - `profession`, `discoverySource`
  - `preferredLanguage` (`en`, `te`, `hi`)
- Saving calls `LrMainViewModel.updateProfile()` -> `CloudUserRepository.updateProfileFields()` (also syncing `language` to cloud preferences and device shell).
- Includes direct entry points for **Account Security & Linked Methods** (`AccountSecurityRoute`), **Sign Out**, and **Delete Account Permanently** (`AccountDeletionRoute`).

---

## 2. Privacy-Preserving Avatar Pipeline (`ProfilePhotoManager`)

LR treats profile photos carefully so neither EXIF metadata nor shared-device disk caches expose users:
1. **Zero-Permission Photo Intake**:
   - **Gallery (`PickVisualMedia`)**: Uses Android Photo Picker (`content://` URIs) with zero storage permissions.
   - **Camera (`TakePicturePreview`)**: Requests `Manifest.permission.CAMERA` cleanly at runtime via `ActivityResultContracts.RequestPermission()`.
2. **EXIF Metadata Stripping & Bounded Compression**:
   - `ProfilePhotoManager.prepareSquareExifStrippedJpeg(bitmap)` crops center-square, scales to at most `512 x 512 px`, and re-encodes as fresh JPEG bytes (`<= 512 KB`), discarding GPS/device EXIF tags completely.
3. **Volatile-Memory Cache Only (Zero Disk Cache)**:
   - Rendered avatars are held strictly in `MutableStateFlow<ImageBitmap?>` keyed by `activeOwnerUid`.
   - Zero images are written to `cacheDir` or Coil/Glide disk caches.
   - Calling `clearInMemoryCache()` on sign-out or account change wipes the bitmap immediately from memory.
4. **Cloud Storage & Fallback**:
   - Uploads go to `users/{uid}/profile/avatar.jpg` under `storage.rules` (`<= 2 MB`).
   - Deleting a photo removes both the Storage object (`deleteAvatar`) and `photoStoragePath`/`photoDownloadUrl` fields on `users/{uid}`.
   - If the Firebase Storage bucket is not yet enabled in Console, upload reports `requiresConsoleStorage = true` cleanly without crashing or faking upload success.
