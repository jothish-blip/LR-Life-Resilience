package com.example.features.profile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MarkEmailRead
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.core.authentication.AuthOperationOutcome
import com.example.core.authentication.AuthRepository
import com.example.core.authentication.AuthUserSummary
import com.example.core.authentication.AuthValidators
import com.example.core.authentication.PhoneCodeStartResult
import com.example.core.design.LrErrorState
import com.example.core.design.LrPrimaryButton
import com.example.core.design.LrSecondaryButton
import com.example.core.design.LrTextInput
import com.example.core.design.LrTopBar
import com.example.core.firebase.FirebaseProvider
import com.example.core.localization.LrStrings
import com.example.ui.theme.LocalLrColors
import kotlinx.coroutines.launch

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
    val allowEmulatorPhone = BuildConfig.DEBUG && FirebaseProvider.isAuthEmulatorConfigured()

    var statusBanner by remember { mutableStateOf<String?>(null) }
    var errorBanner by remember { mutableStateOf<String?>(null) }
    var showLinkEmailPasswordDialog by rememberSaveable { mutableStateOf(false) }
    var showPhoneLinkDialog by rememberSaveable { mutableStateOf(false) }
    var showChangePasswordDialog by rememberSaveable { mutableStateOf(false) }
    var showChangeEmailDialog by rememberSaveable { mutableStateOf(false) }
    var showReauthDialog by rememberSaveable { mutableStateOf(false) }

    // Credential inputs stored in volatile memory only (LR-SEC-010)
    var emailInput by remember(user.uid) { mutableStateOf("") }
    var passwordInput by remember(user.uid) { mutableStateOf("") }
    var phoneInput by remember(user.uid) { mutableStateOf("+91") }
    var phoneVerificationId by remember(user.uid) { mutableStateOf<String?>(null) }
    var otpInput by remember(user.uid) { mutableStateOf("") }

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
            is AuthOperationOutcome.AccountDisabled -> {
                errorBanner = outcome.message
                onRefreshUserSession()
            }
            is AuthOperationOutcome.Failure -> {
                errorBanner = outcome.userMessage
            }
            AuthOperationOutcome.Cancelled -> {}
            AuthOperationOutcome.VerificationCodeSent -> {}
        }
    }

    if (showLinkEmailPasswordDialog) {
        AlertDialog(
            onDismissRequest = { showLinkEmailPasswordDialog = false },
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
                    showLinkEmailPasswordDialog = false
                    scope.launch {
                        handleOutcome(authRepository.linkEmailAndPassword(e, p), "Email & Password linked.")
                    }
                }) { Text("Link", color = colors.primaryText) }
            },
            dismissButton = {
                TextButton(onClick = { showLinkEmailPasswordDialog = false }) { Text("Cancel", color = colors.secondaryText) }
            }
        )
    }

    if (showPhoneLinkDialog && allowEmulatorPhone) {
        AlertDialog(
            onDismissRequest = { showPhoneLinkDialog = false },
            containerColor = colors.elevatedSurface,
            titleContentColor = colors.primaryText,
            title = { Text("Dev Only: Link Mobile Number") },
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
        var newPass by remember { mutableStateOf("") }
        var confirmNewPass by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showChangePasswordDialog = false },
            containerColor = colors.elevatedSurface,
            titleContentColor = colors.primaryText,
            title = { Text("Update Password") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                    OutlinedTextField(
                        value = confirmNewPass,
                        onValueChange = { confirmNewPass = it },
                        label = { Text("Confirm new password") },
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
                    val pwErr = AuthValidators.validatePasswordConfirmation(newPass, confirmNewPass)
                    if (pwErr != null) {
                        errorBanner = pwErr
                    } else {
                        val validPw = newPass
                        showChangePasswordDialog = false
                        scope.launch {
                            handleOutcome(authRepository.updatePassword(validPw), "Password updated.")
                        }
                    }
                }) { Text("Update", color = colors.primaryText) }
            },
            dismissButton = {
                TextButton(onClick = { showChangePasswordDialog = false }) { Text("Cancel", color = colors.secondaryText) }
            }
        )
    }

    if (showChangeEmailDialog) {
        var newEmail by remember(user.uid) { mutableStateOf(user.email.orEmpty()) }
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
                    .imePadding()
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

                if (!user.email.isNullOrBlank() && !user.emailVerified) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = colors.secondaryBackground,
                        border = BorderStroke(1.dp, colors.border),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("security_verification_pending_card")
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
                                    onClick = {
                                        scope.launch {
                                            handleOutcome(
                                                authRepository.resendEmailVerification(),
                                                "Verification link sent. Open your inbox to confirm."
                                            )
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                    testTag = "security_resend_verification_button"
                                )
                                LrSecondaryButton(
                                    text = strings.checkVerificationLabel,
                                    onClick = {
                                        scope.launch {
                                            val res = authRepository.refreshUserVerificationStatus()
                                            if (res is AuthOperationOutcome.Success) {
                                                errorBanner = null
                                                statusBanner = if (res.user.emailVerified) {
                                                    "Email address verified."
                                                } else {
                                                    "Email is still pending verification. Open the link in your inbox, then check again."
                                                }
                                                onRefreshUserSession()
                                            } else {
                                                handleOutcome(res, "Verification status updated.")
                                            }
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                    testTag = "security_check_verified_button"
                                )
                            }
                        }
                    }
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
                if (!providers.contains("password")) {
                    LrSecondaryButton(
                        text = "Link Email & Password",
                        icon = Icons.Outlined.Email,
                        onClick = { showLinkEmailPasswordDialog = true },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (allowEmulatorPhone && !providers.contains("phone")) {
                    LrSecondaryButton(
                        text = "Dev Only: Link Mobile Number (Emulator)",
                        icon = Icons.Outlined.PhoneAndroid,
                        onClick = { showPhoneLinkDialog = true },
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
    val allowEmulatorPhone = BuildConfig.DEBUG && FirebaseProvider.isAuthEmulatorConfigured()

    var pwInput by remember(user.uid) { mutableStateOf("") }
    var emailInput by remember(user.uid) { mutableStateOf(user.email.orEmpty()) }
    var phoneVerificationId by remember(user.uid) { mutableStateOf<String?>(null) }
    var otpInput by remember(user.uid) { mutableStateOf("") }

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
                                    is AuthOperationOutcome.AccountDisabled -> onError(res.message)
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
                                    is AuthOperationOutcome.AccountDisabled -> onError(res.message)
                                    is AuthOperationOutcome.Failure -> onError(res.userMessage)
                                    else -> {}
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (allowEmulatorPhone && user.linkedProviderIds.contains("phone") && !user.phoneNumber.isNullOrBlank()) {
                    if (phoneVerificationId == null) {
                        LrSecondaryButton(
                            text = "Dev Only: Send OTP to ${user.phoneNumber}",
                            onClick = {
                                scope.launch {
                                    when (val res = authRepository.startPhoneNumberVerification(context, user.phoneNumber)) {
                                        is PhoneCodeStartResult.CodeSent -> phoneVerificationId = res.verificationId
                                        is PhoneCodeStartResult.AutoVerified -> {
                                            when (val out = authRepository.signInWithPhoneCredential(res.credential)) {
                                                is AuthOperationOutcome.Success -> onSuccess()
                                                is AuthOperationOutcome.AccountDisabled -> onError(out.message)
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
                                        is AuthOperationOutcome.AccountDisabled -> onError(res.message)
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
