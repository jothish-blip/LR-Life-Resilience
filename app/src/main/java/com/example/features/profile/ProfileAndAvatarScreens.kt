package com.example.features.profile

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Logout
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.core.authentication.AuthOperationOutcome
import com.example.core.authentication.AuthRepository
import com.example.core.authentication.AuthUserSummary
import com.example.core.authentication.AuthValidators
import com.example.core.authentication.PhoneCodeStartResult
import com.example.core.design.LrConfirmDialog
import com.example.core.design.LrErrorState
import com.example.core.design.LrPrimaryButton
import com.example.core.design.LrSecondaryButton
import com.example.core.design.LrSettingsRow
import com.example.core.design.LrTextInput
import com.example.core.design.LrTopBar
import com.example.core.localization.AppLanguage
import com.example.core.localization.LrStrings
import com.example.data.model.CloudSyncStatusBanner
import com.example.data.model.CloudUserProfile
import com.example.data.remote.AvatarUploadState
import com.example.data.remote.ProfilePhotoManager
import com.example.ui.theme.LocalLrColors
import kotlinx.coroutines.launch

@Composable
fun ProfileAvatarCircle(
    memoryAvatar: ImageBitmap?,
    initials: String,
    sizeDp: Int = 64,
    modifier: Modifier = Modifier
) {
    val colors = LocalLrColors.current
    Surface(
        shape = CircleShape,
        color = colors.secondaryBackground,
        border = BorderStroke(1.dp, colors.border),
        modifier = modifier.size(sizeDp.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (memoryAvatar != null) {
                Image(
                    bitmap = memoryAvatar,
                    contentDescription = "Profile photo",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                )
            } else {
                Text(
                    text = initials.ifBlank { "LR" },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primaryText
                )
            }
        }
    }
}

@Composable
fun CloudSyncStatusChip(
    syncBanner: CloudSyncStatusBanner,
    modifier: Modifier = Modifier
) {
    val colors = LocalLrColors.current
    val (label, icon) = when (syncBanner) {
        CloudSyncStatusBanner.SYNCED -> "Synced" to Icons.Outlined.CloudDone
        CloudSyncStatusBanner.SYNCING -> "Syncing" to Icons.Outlined.CloudSync
        CloudSyncStatusBanner.OFFLINE_MEMORY_ONLY -> "Offline" to Icons.Outlined.CloudOff
        CloudSyncStatusBanner.PERMISSION_DENIED -> "Permission check" to Icons.Outlined.Security
        CloudSyncStatusBanner.ERROR -> "Sync issue" to Icons.Outlined.CloudOff
    }
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = colors.secondaryBackground,
        border = BorderStroke(1.dp, colors.border),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.primaryText,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = colors.primaryText
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileScreen(
    strings: LrStrings,
    user: AuthUserSummary,
    profile: CloudUserProfile?,
    memoryAvatar: ImageBitmap?,
    avatarUploadState: AvatarUploadState,
    syncBanner: CloudSyncStatusBanner,
    photoManager: ProfilePhotoManager,
    saveNotice: String?,
    onClearSaveNotice: () -> Unit,
    onSaveProfile: (
        firstName: String,
        lastName: String,
        country: String,
        stateOrRegion: String,
        cityOrTown: String,
        profession: String,
        discoverySource: String,
        preferredLanguage: AppLanguage
    ) -> Unit,
    onUploadAvatarBytes: (ByteArray) -> Unit,
    onRemoveAvatar: () -> Unit,
    onOpenAccountSecurity: () -> Unit,
    onSignOut: () -> Unit,
    onOpenDeleteAccount: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val colors = LocalLrColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var firstName by rememberSaveable(profile?.uid, profile?.firstName) {
        mutableStateOf(profile?.firstName.orEmpty())
    }
    var lastName by rememberSaveable(profile?.uid, profile?.lastName) {
        mutableStateOf(profile?.lastName.orEmpty())
    }
    var country by rememberSaveable(profile?.uid, profile?.country) {
        mutableStateOf(profile?.country?.ifBlank { "India" } ?: "India")
    }
    var stateOrRegion by rememberSaveable(profile?.uid, profile?.stateOrRegion) {
        mutableStateOf(profile?.stateOrRegion.orEmpty())
    }
    var cityOrTown by rememberSaveable(profile?.uid, profile?.cityOrTown) {
        mutableStateOf(profile?.cityOrTown.orEmpty())
    }
    var profession by rememberSaveable(profile?.uid, profile?.profession) {
        mutableStateOf(profile?.profession.orEmpty())
    }
    var discoverySource by rememberSaveable(profile?.uid, profile?.discoverySource) {
        mutableStateOf(profile?.discoverySource.orEmpty())
    }
    var preferredLanguage by rememberSaveable(profile?.uid, profile?.preferredLanguage) {
        mutableStateOf(AppLanguage.fromCode(profile?.preferredLanguage ?: AppLanguage.ENGLISH.code))
    }
    var localPhotoError by rememberSaveable { mutableStateOf<String?>(null) }
    var showSignOutDialog by rememberSaveable { mutableStateOf(false) }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                photoManager.decodeAndCompressFromUri(uri)
                    .onSuccess { bytes ->
                        localPhotoError = null
                        onUploadAvatarBytes(bytes)
                    }
                    .onFailure { err ->
                        localPhotoError = err.localizedMessage ?: "Could not prepare photo."
                    }
            }
        }
    }

    val cameraPreviewLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicturePreview()
    ) { bmp ->
        if (bmp != null) {
            val bytes = photoManager.prepareSquareExifStrippedJpeg(bmp)
            bmp.recycle()
            localPhotoError = null
            onUploadAvatarBytes(bytes)
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            cameraPreviewLauncher.launch(null)
        } else {
            localPhotoError = "Camera permission is required to capture a new photo."
        }
    }

    if (showSignOutDialog) {
        LrConfirmDialog(
            title = "Sign out of LR?",
            message = "Signing out clears all in-memory profile data, avatar previews, and local session caches. Your data stays safely stored in your cloud account.",
            confirmText = strings.logoutLabel,
            dismissText = "Cancel",
            onConfirm = {
                showSignOutDialog = false
                onSignOut()
            },
            onDismiss = { showSignOutDialog = false }
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.primaryBackground),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
        ) {
            LrTopBar(title = strings.profileTitle, onBack = onBack)

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Header Card with avatar & sync badge
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = colors.secondaryBackground,
                    border = BorderStroke(1.dp, colors.border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            ProfileAvatarCircle(
                                memoryAvatar = memoryAvatar,
                                initials = profile?.initials ?: "LR",
                                sizeDp = 72
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = profile?.fullName?.ifBlank { user.displayName ?: "LR User" } ?: "LR User",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = colors.primaryText
                                )
                                Text(
                                    text = user.email ?: user.phoneNumber ?: "UID: ${user.uid.take(10)}…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.secondaryText
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                CloudSyncStatusChip(syncBanner = syncBanner)
                            }
                        }

                        if (avatarUploadState is AvatarUploadState.Uploading) {
                            LinearProgressIndicator(
                                progress = { avatarUploadState.progress },
                                color = colors.primaryText,
                                trackColor = colors.border,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (avatarUploadState is AvatarUploadState.Error) {
                            LrErrorState(
                                title = if (avatarUploadState.requiresConsoleStorage) "Cloud Storage setup pending" else "Avatar upload issue",
                                message = avatarUploadState.message
                            )
                        }
                        if (!localPhotoError.isNullOrBlank()) {
                            Text(
                                text = localPhotoError!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.secondaryText
                            )
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LrSecondaryButton(
                                text = "Choose photo",
                                icon = Icons.Outlined.PhotoLibrary,
                                onClick = {
                                    photoPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                testTag = "profile_pick_photo_button"
                            )
                            LrSecondaryButton(
                                text = "Take photo",
                                icon = Icons.Outlined.CameraAlt,
                                onClick = {
                                    val granted = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.CAMERA
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (granted) {
                                        cameraPreviewLauncher.launch(null)
                                    } else {
                                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                    }
                                },
                                testTag = "profile_camera_photo_button"
                            )
                            if (memoryAvatar != null || !profile?.photoStoragePath.isNullOrBlank()) {
                                LrSecondaryButton(
                                    text = "Remove photo",
                                    onClick = onRemoveAvatar,
                                    testTag = "profile_remove_photo_button"
                                )
                            }
                        }
                    }
                }

                if (!saveNotice.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = colors.secondaryBackground,
                        border = BorderStroke(1.dp, colors.primaryText),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = saveNotice,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.primaryText,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = onClearSaveNotice,
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Text("OK", color = colors.primaryText)
                            }
                        }
                    }
                }

                Text(
                    text = "Personal details",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.primaryText
                )

                LrTextInput(
                    value = firstName,
                    onValueChange = { firstName = it.take(80) },
                    label = "First name",
                    testTag = "profile_first_name_input"
                )
                LrTextInput(
                    value = lastName,
                    onValueChange = { lastName = it.take(80) },
                    label = "Last name",
                    testTag = "profile_last_name_input"
                )
                LrTextInput(
                    value = country,
                    onValueChange = { country = it.take(80) },
                    label = "Country",
                    testTag = "profile_country_input"
                )
                LrTextInput(
                    value = stateOrRegion,
                    onValueChange = { stateOrRegion = it.take(80) },
                    label = "State / Region",
                    testTag = "profile_state_input"
                )
                LrTextInput(
                    value = cityOrTown,
                    onValueChange = { cityOrTown = it.take(80) },
                    label = "City / Town (optional)",
                    testTag = "profile_city_input"
                )
                LrTextInput(
                    value = profession,
                    onValueChange = { profession = it.take(80) },
                    label = "Profession / Role",
                    testTag = "profile_profession_input"
                )
                LrTextInput(
                    value = discoverySource,
                    onValueChange = { discoverySource = it.take(80) },
                    label = "How you heard about LR (optional)"
                )

                Text(
                    text = strings.languageSection,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.primaryText
                )
                AppLanguage.entries.forEach { lang ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable { preferredLanguage = lang },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = preferredLanguage == lang,
                            onClick = { preferredLanguage = lang },
                            colors = RadioButtonDefaults.colors(selectedColor = colors.primaryText)
                        )
                        Text("${lang.nativeName} (${lang.displayName})", color = colors.primaryText)
                    }
                }

                LrPrimaryButton(
                    text = "Save profile changes",
                    enabled = firstName.isNotBlank() && lastName.isNotBlank() && stateOrRegion.isNotBlank() && profession.isNotBlank(),
                    onClick = {
                        onSaveProfile(
                            firstName,
                            lastName,
                            country,
                            stateOrRegion,
                            cityOrTown,
                            profession,
                            discoverySource,
                            preferredLanguage
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "profile_save_button"
                )

                HorizontalDivider(thickness = 1.dp, color = colors.border)

                Text(
                    text = "Account & Session",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.primaryText
                )

                Text(
                    text = "Firebase UID: ${user.uid}",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.mutedText
                )

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = colors.primaryBackground,
                    border = BorderStroke(1.dp, colors.border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        LrSettingsRow(
                            icon = Icons.Outlined.Security,
                            title = strings.accountSecurityTitle,
                            subtitle = "${user.linkedProviderIds.size} linked method(s)",
                            onClick = onOpenAccountSecurity,
                            modifier = Modifier.testTag("profile_security_row")
                        )
                        LrSettingsRow(
                            icon = Icons.Outlined.Logout,
                            title = strings.logoutLabel,
                            subtitle = "Clear local memory cache & end session",
                            onClick = { showSignOutDialog = true },
                            modifier = Modifier.testTag("profile_logout_row")
                        )
                        LrSettingsRow(
                            icon = Icons.Outlined.DeleteForever,
                            title = strings.deleteAccountLabel,
                            subtitle = "Permanently remove cloud records and authentication",
                            onClick = onOpenDeleteAccount,
                            showDivider = false,
                            modifier = Modifier.testTag("profile_delete_account_row")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
fun AccountSecurityScreen(
    strings: LrStrings,
    user: AuthUserSummary,
    authRepository: AuthRepository,
    onRefreshUserSession: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val colors = LocalLrColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var statusBanner by rememberSaveable { mutableStateOf<String?>(null) }
    var errorBanner by rememberSaveable { mutableStateOf<String?>(null) }
    var showEmailLinkDialog by rememberSaveable { mutableStateOf(false) }
    var showPhoneLinkDialog by rememberSaveable { mutableStateOf(false) }
    var showChangePasswordDialog by rememberSaveable { mutableStateOf(false) }
    var showChangeEmailDialog by rememberSaveable { mutableStateOf(false) }
    var showReauthDialog by rememberSaveable { mutableStateOf(false) }

    var emailInput by rememberSaveable { mutableStateOf("") }
    var passwordInput by rememberSaveable { mutableStateOf("") }
    var phoneInput by rememberSaveable { mutableStateOf("+91") }
    var phoneVerificationId by rememberSaveable { mutableStateOf<String?>(null) }
    var otpInput by rememberSaveable { mutableStateOf("") }

    fun handleOutcome(outcome: AuthOperationOutcome, successMsg: String) {
        when (outcome) {
            is AuthOperationOutcome.Success -> {
                errorBanner = null
                statusBanner = successMsg
                onRefreshUserSession()
            }
            AuthOperationOutcome.VerificationEmailSent -> {
                errorBanner = null
                statusBanner = "Verification link sent. Open your email to confirm."
            }
            is AuthOperationOutcome.RequiresRecentLogin -> {
                errorBanner = outcome.message
                showReauthDialog = true
            }
            is AuthOperationOutcome.Failure -> {
                errorBanner = outcome.userMessage
            }
            AuthOperationOutcome.Cancelled -> {}
            AuthOperationOutcome.VerificationCodeSent -> {}
        }
    }

    if (showEmailLinkDialog) {
        AlertDialog(
            onDismissRequest = { showEmailLinkDialog = false },
            containerColor = colors.elevatedSurface,
            titleContentColor = colors.primaryText,
            title = { Text("Link Email & Password") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LrTextInput(value = emailInput, onValueChange = { emailInput = it }, label = "Email address")
                    OutlinedTextField(
                        value = passwordInput,
                        onValueChange = { passwordInput = it },
                        label = { Text("Password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = colors.primaryText,
                            unfocusedBorderColor = colors.border,
                            focusedTextColor = colors.primaryText,
                            unfocusedTextColor = colors.primaryText
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val e = emailInput
                    val p = passwordInput
                    showEmailLinkDialog = false
                    scope.launch {
                        handleOutcome(authRepository.linkEmailAndPassword(e, p), "Email & Password linked.")
                    }
                }) { Text("Link", color = colors.primaryText) }
            },
            dismissButton = {
                TextButton(onClick = { showEmailLinkDialog = false }) { Text("Cancel", color = colors.secondaryText) }
            }
        )
    }

    if (showPhoneLinkDialog) {
        AlertDialog(
            onDismissRequest = { showPhoneLinkDialog = false },
            containerColor = colors.elevatedSurface,
            titleContentColor = colors.primaryText,
            title = { Text("Link Mobile Number") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (phoneVerificationId == null) {
                        LrTextInput(value = phoneInput, onValueChange = { phoneInput = it }, label = "Mobile number (+91...)")
                    } else {
                        LrTextInput(value = otpInput, onValueChange = { otpInput = it }, label = "6-digit SMS OTP")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (phoneVerificationId == null) {
                        val normalized = AuthValidators.normalizePhoneToE164(phoneInput)
                        if (normalized == null) {
                            errorBanner = "Enter a valid phone number with country code."
                        } else {
                            scope.launch {
                                when (val res = authRepository.startPhoneNumberVerification(context, normalized)) {
                                    is PhoneCodeStartResult.CodeSent -> phoneVerificationId = res.verificationId
                                    is PhoneCodeStartResult.AutoVerified -> {
                                        showPhoneLinkDialog = false
                                        handleOutcome(authRepository.signInWithPhoneCredential(res.credential), "Phone verified.")
                                    }
                                    is PhoneCodeStartResult.Failed -> {
                                        errorBanner = res.message
                                        showPhoneLinkDialog = false
                                    }
                                }
                            }
                        }
                    } else {
                        val vid = phoneVerificationId!!
                        val code = otpInput
                        showPhoneLinkDialog = false
                        phoneVerificationId = null
                        otpInput = ""
                        scope.launch {
                            handleOutcome(authRepository.linkPhoneOtp(vid, code), "Mobile number linked.")
                        }
                    }
                }) { Text(if (phoneVerificationId == null) "Send OTP" else "Verify & Link", color = colors.primaryText) }
            },
            dismissButton = {
                TextButton(onClick = {
                    showPhoneLinkDialog = false
                    phoneVerificationId = null
                }) { Text("Cancel", color = colors.secondaryText) }
            }
        )
    }

    if (showChangePasswordDialog) {
        var newPass by rememberSaveable { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showChangePasswordDialog = false },
            containerColor = colors.elevatedSurface,
            titleContentColor = colors.primaryText,
            title = { Text("Update Password") },
            text = {
                OutlinedTextField(
                    value = newPass,
                    onValueChange = { newPass = it },
                    label = { Text("New password (8+ chars, upper/lower/digit)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.primaryText,
                        unfocusedBorderColor = colors.border,
                        focusedTextColor = colors.primaryText,
                        unfocusedTextColor = colors.primaryText
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showChangePasswordDialog = false
                    scope.launch {
                        handleOutcome(authRepository.updatePassword(newPass), "Password updated.")
                    }
                }) { Text("Update", color = colors.primaryText) }
            },
            dismissButton = {
                TextButton(onClick = { showChangePasswordDialog = false }) { Text("Cancel", color = colors.secondaryText) }
            }
        )
    }

    if (showChangeEmailDialog) {
        var newEmail by rememberSaveable { mutableStateOf(user.email.orEmpty()) }
        AlertDialog(
            onDismissRequest = { showChangeEmailDialog = false },
            containerColor = colors.elevatedSurface,
            titleContentColor = colors.primaryText,
            title = { Text("Update Email Address") },
            text = {
                LrTextInput(value = newEmail, onValueChange = { newEmail = it }, label = "New email address")
            },
            confirmButton = {
                TextButton(onClick = {
                    showChangeEmailDialog = false
                    scope.launch {
                        handleOutcome(authRepository.verifyBeforeUpdateEmail(newEmail), "Verification sent to new email.")
                    }
                }) { Text("Send verification", color = colors.primaryText) }
            },
            dismissButton = {
                TextButton(onClick = { showChangeEmailDialog = false }) { Text("Cancel", color = colors.secondaryText) }
            }
        )
    }

    if (showReauthDialog) {
        ReauthenticationDialog(
            user = user,
            authRepository = authRepository,
            onSuccess = {
                showReauthDialog = false
                errorBanner = null
                statusBanner = "Identity re-verified. You may now retry your sensitive security action."
            },
            onError = { msg -> errorBanner = msg },
            onDismiss = { showReauthDialog = false }
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.primaryBackground),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
        ) {
            LrTopBar(title = strings.accountSecurityTitle, onBack = onBack)

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (!statusBanner.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = colors.secondaryBackground,
                        border = BorderStroke(1.dp, colors.primaryText),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(statusBanner!!, style = MaterialTheme.typography.bodySmall, color = colors.primaryText, modifier = Modifier.padding(12.dp))
                    }
                }
                if (!errorBanner.isNullOrBlank()) {
                    LrErrorState(
                        title = "Security update notice",
                        message = errorBanner!!,
                        retryLabel = "Dismiss",
                        onRetry = { errorBanner = null }
                    )
                }

                Text(
                    text = strings.linkedMethodsTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.primaryText
                )

                val providers = user.linkedProviderIds
                val canUnlink = providers.size > 1
                providers.forEach { providerId ->
                    val label = when (providerId) {
                        "google.com" -> "Google Account (${user.email ?: "Connected"})"
                        "phone" -> "Mobile Number (${user.phoneNumber ?: "Verified"})"
                        "password" -> "Email & Password (${user.email ?: "Active"})"
                        else -> providerId
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = colors.secondaryBackground,
                        border = BorderStroke(1.dp, colors.border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(label, style = MaterialTheme.typography.bodyMedium, color = colors.primaryText, modifier = Modifier.weight(1f))
                            TextButton(
                                enabled = canUnlink,
                                onClick = {
                                    scope.launch {
                                        handleOutcome(authRepository.unlinkProvider(providerId), "Sign-in method unlinked.")
                                    }
                                },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Icon(Icons.Outlined.LinkOff, contentDescription = null, modifier = Modifier.size(16.dp), tint = if (canUnlink) colors.primaryText else colors.mutedText)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Unlink", color = if (canUnlink) colors.primaryText else colors.mutedText)
                            }
                        }
                    }
                }
                if (!canUnlink) {
                    Text(
                        text = "At least one active sign-in method must stay linked to prevent losing access.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.mutedText
                    )
                }

                HorizontalDivider(thickness = 1.dp, color = colors.border)
                Text("Add sign-in methods", style = MaterialTheme.typography.titleMedium, color = colors.primaryText)

                if (!providers.contains("google.com")) {
                    LrSecondaryButton(
                        text = "Link Google Account",
                        icon = Icons.Outlined.AccountCircle,
                        onClick = {
                            scope.launch {
                                handleOutcome(authRepository.linkGoogleAccount(context), "Google Account linked.")
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (!providers.contains("phone")) {
                    LrSecondaryButton(
                        text = "Link Mobile Number (SMS OTP)",
                        icon = Icons.Outlined.PhoneAndroid,
                        onClick = { showPhoneLinkDialog = true },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (!providers.contains("password")) {
                    LrSecondaryButton(
                        text = "Link Email & Password",
                        icon = Icons.Outlined.Email,
                        onClick = { showEmailLinkDialog = true },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (providers.contains("password")) {
                    HorizontalDivider(thickness = 1.dp, color = colors.border)
                    Text("Credentials", style = MaterialTheme.typography.titleMedium, color = colors.primaryText)
                    LrSecondaryButton(
                        text = "Change email address",
                        icon = Icons.Outlined.Email,
                        onClick = { showChangeEmailDialog = true },
                        modifier = Modifier.fillMaxWidth()
                    )
                    LrSecondaryButton(
                        text = "Change password",
                        icon = Icons.Outlined.Lock,
                        onClick = { showChangePasswordDialog = true },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                HorizontalDivider(thickness = 1.dp, color = colors.border)
                LrSecondaryButton(
                    text = "Reauthenticate session now",
                    icon = Icons.Outlined.Link,
                    onClick = { showReauthDialog = true },
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "security_reauth_button"
                )
            }
        }
    }
}

@Composable
fun ReauthenticationDialog(
    user: AuthUserSummary,
    authRepository: AuthRepository,
    onSuccess: () -> Unit,
    onError: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalLrColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var pwInput by rememberSaveable { mutableStateOf("") }
    var emailInput by rememberSaveable { mutableStateOf(user.email.orEmpty()) }
    var phoneVerificationId by rememberSaveable { mutableStateOf<String?>(null) }
    var otpInput by rememberSaveable { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.elevatedSurface,
        titleContentColor = colors.primaryText,
        title = { Text("Confirm your identity") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "For sensitive account changes or permanent deletion, Firebase requires a fresh sign-in.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText
                )
                if (user.linkedProviderIds.contains("google.com")) {
                    LrPrimaryButton(
                        text = "Reauthenticate with Google",
                        onClick = {
                            scope.launch {
                                when (val res = authRepository.reauthenticateWithGoogle(context)) {
                                    is AuthOperationOutcome.Success -> onSuccess()
                                    is AuthOperationOutcome.Failure -> onError(res.userMessage)
                                    else -> {}
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (user.linkedProviderIds.contains("password")) {
                    LrTextInput(value = emailInput, onValueChange = { emailInput = it }, label = "Email")
                    OutlinedTextField(
                        value = pwInput,
                        onValueChange = { pwInput = it },
                        label = { Text("Password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = colors.primaryText,
                            unfocusedBorderColor = colors.border,
                            focusedTextColor = colors.primaryText,
                            unfocusedTextColor = colors.primaryText
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    LrSecondaryButton(
                        text = "Verify Email & Password",
                        onClick = {
                            scope.launch {
                                when (val res = authRepository.reauthenticateWithEmail(emailInput, pwInput)) {
                                    is AuthOperationOutcome.Success -> onSuccess()
                                    is AuthOperationOutcome.Failure -> onError(res.userMessage)
                                    else -> {}
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (user.linkedProviderIds.contains("phone") && !user.phoneNumber.isNullOrBlank()) {
                    if (phoneVerificationId == null) {
                        LrSecondaryButton(
                            text = "Send OTP to ${user.phoneNumber}",
                            onClick = {
                                scope.launch {
                                    when (val res = authRepository.startPhoneNumberVerification(context, user.phoneNumber)) {
                                        is PhoneCodeStartResult.CodeSent -> phoneVerificationId = res.verificationId
                                        is PhoneCodeStartResult.AutoVerified -> {
                                            when (val out = authRepository.signInWithPhoneCredential(res.credential)) {
                                                is AuthOperationOutcome.Success -> onSuccess()
                                                is AuthOperationOutcome.Failure -> onError(out.userMessage)
                                                else -> {}
                                            }
                                        }
                                        is PhoneCodeStartResult.Failed -> onError(res.message)
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        LrTextInput(value = otpInput, onValueChange = { otpInput = it }, label = "6-digit SMS OTP")
                        LrSecondaryButton(
                            text = "Verify OTP",
                            onClick = {
                                val vid = phoneVerificationId!!
                                scope.launch {
                                    when (val res = authRepository.reauthenticateWithPhoneOtp(vid, otpInput)) {
                                        is AuthOperationOutcome.Success -> onSuccess()
                                        is AuthOperationOutcome.Failure -> onError(res.userMessage)
                                        else -> {}
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = colors.primaryText) }
        }
    )
}
