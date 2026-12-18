package com.example.features.profile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Logout
import androidx.compose.material.icons.outlined.MarkEmailRead
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.core.authentication.AuthUserSummary
import com.example.core.authentication.AuthValidators
import com.example.core.design.LrConfirmDialog
import com.example.core.design.LrLanguageDropdown
import com.example.core.design.LrPrimaryButton
import com.example.core.design.LrSecondaryButton
import com.example.core.design.LrSettingsRow
import com.example.core.design.LrTextInput
import com.example.core.design.LrTopBar
import com.example.core.localization.AppLanguage
import com.example.core.localization.LrStrings
import com.example.data.model.CloudSyncStatusBanner
import com.example.data.model.CloudUserProfile
import com.example.ui.theme.LocalLrColors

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
    val label = syncBanner.toUserFacingLabel()
    val icon = when (syncBanner) {
        CloudSyncStatusBanner.SYNCED,
        CloudSyncStatusBanner.CONFLICT_RECOVERED -> Icons.Outlined.CloudDone
        CloudSyncStatusBanner.SYNCING -> Icons.Outlined.CloudSync
        CloudSyncStatusBanner.OFFLINE_MEMORY_ONLY,
        CloudSyncStatusBanner.RETRY_REQUIRED,
        CloudSyncStatusBanner.ERROR -> Icons.Outlined.CloudOff
        CloudSyncStatusBanner.PERMISSION_DENIED,
        CloudSyncStatusBanner.SESSION_EXPIRED -> Icons.Outlined.Security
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

@Composable
fun ProfileScreen(
    strings: LrStrings,
    user: AuthUserSummary,
    profile: CloudUserProfile?,
    memoryAvatar: ImageBitmap?,
    syncBanner: CloudSyncStatusBanner,
    saveNotice: String?,
    onClearSaveNotice: () -> Unit,
    onSaveProfile: (
        firstName: String,
        lastName: String,
        age: Int,
        country: String,
        stateOrRegion: String,
        cityOrTown: String,
        profession: String,
        discoverySource: String,
        preferredLanguage: AppLanguage
    ) -> Unit,
    onRemoveAvatar: () -> Unit,
    onOpenAccountSecurity: () -> Unit,
    onSignOut: () -> Unit,
    onOpenDeleteAccount: () -> Unit,
    onBack: () -> Unit,
    onResendVerificationEmail: () -> Unit = {},
    onCheckEmailVerified: () -> Unit = {}
) {
    BackHandler { onBack() }

    val colors = LocalLrColors.current

    // PII fields reside strictly in volatile memory scoped to active UID (LR-SEC-010)
    var firstName by remember(profile?.uid, profile?.firstName) {
        mutableStateOf(profile?.firstName.orEmpty())
    }
    var lastName by remember(profile?.uid, profile?.lastName) {
        mutableStateOf(profile?.lastName.orEmpty())
    }
    var ageText by remember(profile?.uid, profile?.age) {
        mutableStateOf((profile?.age ?: 18).toString())
    }
    var country by remember(profile?.uid, profile?.country) {
        mutableStateOf(profile?.country?.ifBlank { "India" } ?: "India")
    }
    var stateOrRegion by remember(profile?.uid, profile?.stateOrRegion) {
        mutableStateOf(profile?.stateOrRegion.orEmpty())
    }
    var cityOrTown by remember(profile?.uid, profile?.cityOrTown) {
        mutableStateOf(profile?.cityOrTown.orEmpty())
    }
    var profession by remember(profile?.uid, profile?.profession) {
        mutableStateOf(profile?.profession.orEmpty())
    }
    var discoverySource by remember(profile?.uid, profile?.discoverySource) {
        mutableStateOf(profile?.discoverySource.orEmpty())
    }
    var preferredLanguage by remember(profile?.uid, profile?.preferredLanguage) {
        mutableStateOf(AppLanguage.fromCode(profile?.preferredLanguage ?: AppLanguage.ENGLISH.code))
    }
    var showSignOutDialog by rememberSaveable { mutableStateOf(false) }

    val (parsedAge, ageValidationError) = AuthValidators.validateAdultAgeYears(ageText)
    val computedInitials = listOfNotNull(
        firstName.trim().firstOrNull()?.uppercaseChar(),
        lastName.trim().firstOrNull()?.uppercaseChar()
    ).joinToString("").ifBlank { profile?.initials ?: "LR" }

    if (showSignOutDialog) {
        LrConfirmDialog(
            title = "Sign out of LR?",
            message = "Signing out clears all in-memory profile data and local session caches. Your data stays safely stored in your cloud account.",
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
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Header & Account Overview Card (No internal UID exposed)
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
                                initials = computedInitials,
                                sizeDp = 72
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = profile?.fullName?.ifBlank { user.displayName ?: "LR User" } ?: "LR User",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = colors.primaryText
                                )
                                Text(
                                    text = user.email ?: "Signed-in account",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.secondaryText
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                CloudSyncStatusChip(syncBanner = syncBanner)
                            }
                        }

                        HorizontalDivider(thickness = 1.dp, color = colors.border)

                        Text(
                            text = strings.profileOverviewTitle,
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.primaryText
                        )
                        val regionText = listOfNotNull(
                            profile?.cityOrTown?.takeIf { it.isNotBlank() },
                            profile?.stateOrRegion?.takeIf { it.isNotBlank() },
                            profile?.country?.takeIf { it.isNotBlank() }
                        ).joinToString(", ").ifBlank { "Region not set" }

                        Text(
                            text = "Age: ${profile?.age ?: 18} years • Role: ${profile?.profession?.ifBlank { "Not set" } ?: "Not set"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText
                        )
                        Text(
                            text = "Region: $regionText • Email status: ${if (user.emailVerified) "Verified" else "Pending verification"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText
                        )

                        if (memoryAvatar != null || !profile?.photoStoragePath.isNullOrBlank()) {
                            LrSecondaryButton(
                                text = "Reset to initials avatar",
                                onClick = onRemoveAvatar,
                                testTag = "profile_remove_photo_button"
                            )
                        }
                    }
                }

                if (!user.email.isNullOrBlank() && !user.emailVerified) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = colors.secondaryBackground,
                        border = BorderStroke(1.dp, colors.border),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("profile_verification_pending_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.MarkEmailRead,
                                    contentDescription = null,
                                    tint = colors.primaryText
                                )
                                Text(
                                    text = strings.emailVerificationPendingTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.primaryText
                                )
                            }
                            Text(
                                text = strings.emailVerificationPendingBody,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.secondaryText
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                LrSecondaryButton(
                                    text = strings.resendVerificationLabel,
                                    onClick = onResendVerificationEmail,
                                    modifier = Modifier.weight(1f),
                                    testTag = "profile_resend_verification_button"
                                )
                                LrSecondaryButton(
                                    text = strings.checkVerificationLabel,
                                    onClick = onCheckEmailVerified,
                                    modifier = Modifier.weight(1f),
                                    testTag = "profile_check_verified_button"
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
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    testTag = "profile_first_name_input"
                )
                LrTextInput(
                    value = lastName,
                    onValueChange = { lastName = it.take(80) },
                    label = "Last name",
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    testTag = "profile_last_name_input"
                )
                OutlinedTextField(
                    value = ageText,
                    onValueChange = { input -> ageText = input.filter { it.isDigit() }.take(3) },
                    label = { Text("Age in years (18–120)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Next
                    ),
                    isError = ageValidationError != null,
                    supportingText = if (ageValidationError != null) {
                        { Text(ageValidationError, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText) }
                    } else null,
                    shape = RoundedCornerShape(8.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.primaryText,
                        unfocusedBorderColor = colors.border,
                        focusedTextColor = colors.primaryText,
                        unfocusedTextColor = colors.primaryText
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("profile_age_input")
                )
                LrTextInput(
                    value = country,
                    onValueChange = { country = it.take(80) },
                    label = "Country",
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    testTag = "profile_country_input"
                )
                LrTextInput(
                    value = stateOrRegion,
                    onValueChange = { stateOrRegion = it.take(80) },
                    label = "State / Region",
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    testTag = "profile_state_input"
                )
                LrTextInput(
                    value = cityOrTown,
                    onValueChange = { cityOrTown = it.take(80) },
                    label = "City / Town (optional)",
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    testTag = "profile_city_input"
                )
                LrTextInput(
                    value = profession,
                    onValueChange = { profession = it.take(80) },
                    label = "Profession / Role",
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    testTag = "profile_profession_input"
                )
                LrTextInput(
                    value = discoverySource,
                    onValueChange = { discoverySource = it.take(80) },
                    label = "How you heard about LR (optional)",
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done)
                )

                LrLanguageDropdown(
                    selectedLanguage = preferredLanguage,
                    onSelectLanguage = { preferredLanguage = it },
                    compact = false,
                    label = strings.languageSelectorLabel,
                    testTag = "profile_language_dropdown",
                    optionTestTagPrefix = "profile_language_option"
                )

                LrPrimaryButton(
                    text = "Save profile changes",
                    enabled = firstName.isNotBlank() &&
                        lastName.isNotBlank() &&
                        parsedAge != null &&
                        stateOrRegion.isNotBlank() &&
                        profession.isNotBlank(),
                    onClick = {
                        if (parsedAge != null) {
                            onSaveProfile(
                                firstName,
                                lastName,
                                parsedAge,
                                country,
                                stateOrRegion,
                                cityOrTown,
                                profession,
                                discoverySource,
                                preferredLanguage
                            )
                        }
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
