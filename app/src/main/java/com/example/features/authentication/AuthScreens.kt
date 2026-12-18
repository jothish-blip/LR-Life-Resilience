package com.example.features.authentication

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MarkEmailRead
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.core.authentication.AuthSessionState
import com.example.core.authentication.AuthValidators
import com.example.core.design.LrErrorState
import com.example.core.design.LrLanguageDropdown
import com.example.core.design.LrLoadingState
import com.example.core.design.LrPrimaryButton
import com.example.core.design.LrSecondaryButton
import com.example.core.design.LrTextInput
import com.example.core.design.LrTopBar
import com.example.core.design.LrWordmark
import com.example.core.firebase.FirebaseProvider
import com.example.core.localization.AppLanguage
import com.example.core.localization.LrStrings
import com.example.ui.theme.LocalLrColors
import kotlinx.coroutines.delay

private enum class AuthSubScreen {
    WELCOME,
    PHONE_ENTRY,
    EMAIL_AUTH,
    ACCOUNT_RECOVERY
}

@Composable
fun AuthFlowRoot(
    strings: LrStrings,
    currentLanguage: AppLanguage,
    sessionState: AuthSessionState,
    authError: String?,
    authInfoMessage: String?,
    requiresConsoleSetup: Boolean,
    onSelectLanguage: (AppLanguage) -> Unit,
    onClearMessages: () -> Unit,
    onGoogleSignIn: () -> Unit,
    onSendPhoneOtp: (String, Boolean) -> Unit,
    onVerifyPhoneOtp: (String) -> Unit,
    onCancelPhoneVerification: () -> Unit,
    onEmailSignIn: (String, String) -> Unit,
    onEmailRegister: (String, String) -> Unit,
    onSendPasswordReset: (String) -> Unit,
    onResendEmailVerification: () -> Unit,
    onCheckEmailVerified: () -> Unit,
    onSignOut: () -> Unit,
    onOpenEmergencyHelpline: () -> Unit
) {
    val colors = LocalLrColors.current
    var subScreen by rememberSaveable { mutableStateOf(AuthSubScreen.WELCOME) }
    val showDevEmulatorPhone = BuildConfig.DEBUG && FirebaseProvider.isAuthEmulatorConfigured()

    when (sessionState) {
        is AuthSessionState.Authenticating -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.primaryBackground)
                    .safeDrawingPadding()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                LrLoadingState(
                    message = "Signing in securely with ${sessionState.providerLabel}...",
                    modifier = Modifier.widthIn(max = 420.dp)
                )
            }
            return
        }

        is AuthSessionState.AwaitingPhoneVerification -> {
            if (showDevEmulatorPhone) {
                BackHandler { onCancelPhoneVerification() }
                PhoneOtpVerificationScreen(
                    phoneE164 = sessionState.phoneE164,
                    resendAvailableAtEpochMs = sessionState.resendAvailableAtEpochMs,
                    errorMessage = authError,
                    onVerifyCode = onVerifyPhoneOtp,
                    onResendCode = { onSendPhoneOtp(sessionState.phoneE164, true) },
                    onEditNumber = {
                        onCancelPhoneVerification()
                        subScreen = AuthSubScreen.PHONE_ENTRY
                    }
                )
                return
            }
        }

        is AuthSessionState.AwaitingEmailVerification -> {
            EmailVerificationScreen(
                email = sessionState.user.email.orEmpty(),
                errorMessage = authError,
                infoMessage = authInfoMessage,
                onResendEmail = onResendEmailVerification,
                onCheckVerified = onCheckEmailVerified,
                onSignOut = onSignOut
            )
            return
        }

        else -> {}
    }

    if (subScreen == AuthSubScreen.PHONE_ENTRY && showDevEmulatorPhone) {
        BackHandler {
            onClearMessages()
            subScreen = AuthSubScreen.WELCOME
        }
        PhoneEntryScreen(
            errorMessage = authError,
            requiresConsoleSetup = requiresConsoleSetup,
            onSendOtp = { phone -> onSendPhoneOtp(phone, false) },
            onUseGoogleInstead = {
                onClearMessages()
                subScreen = AuthSubScreen.WELCOME
                onGoogleSignIn()
            },
            onBack = {
                onClearMessages()
                subScreen = AuthSubScreen.WELCOME
            }
        )
        return
    }

    if (subScreen == AuthSubScreen.EMAIL_AUTH) {
        BackHandler {
            onClearMessages()
            subScreen = AuthSubScreen.WELCOME
        }
        EmailAuthScreen(
            errorMessage = authError,
            infoMessage = authInfoMessage,
            requiresConsoleSetup = requiresConsoleSetup,
            onSignIn = onEmailSignIn,
            onRegister = onEmailRegister,
            onForgotPassword = onSendPasswordReset,
            onUseGoogleInstead = {
                onClearMessages()
                subScreen = AuthSubScreen.WELCOME
                onGoogleSignIn()
            },
            onOpenRecoveryHelp = {
                onClearMessages()
                subScreen = AuthSubScreen.ACCOUNT_RECOVERY
            },
            onBack = {
                onClearMessages()
                subScreen = AuthSubScreen.WELCOME
            }
        )
        return
    }

    if (subScreen == AuthSubScreen.ACCOUNT_RECOVERY) {
        BackHandler {
            onClearMessages()
            subScreen = AuthSubScreen.WELCOME
        }
        AccountRecoveryScreen(
            strings = strings,
            errorMessage = authError,
            infoMessage = authInfoMessage,
            onSendPasswordReset = onSendPasswordReset,
            onOpenEmailSignIn = {
                onClearMessages()
                subScreen = AuthSubScreen.EMAIL_AUTH
            },
            onTryGoogleSignIn = {
                onClearMessages()
                subScreen = AuthSubScreen.WELCOME
                onGoogleSignIn()
            },
            onBack = {
                onClearMessages()
                subScreen = AuthSubScreen.WELCOME
            }
        )
        return
    }

    // Welcome & Auth Provider Selection
    val unauthNotice = (sessionState as? AuthSessionState.Unauthenticated)?.noticeMessage
        ?: (sessionState as? AuthSessionState.SessionExpiredOrRevoked)?.reason
        ?: (sessionState as? AuthSessionState.AccountDisabled)?.reason
        ?: (sessionState as? AuthSessionState.AuthUnavailable)?.reason

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.primaryBackground)
            .safeDrawingPadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                LrWordmark(large = true)
                LrLanguageDropdown(
                    selectedLanguage = currentLanguage,
                    onSelectLanguage = onSelectLanguage,
                    compact = true,
                    label = null,
                    testTag = "auth_language_dropdown",
                    optionTestTagPrefix = "auth_language_option"
                )
            }

            Text(
                text = strings.authWelcomeTitle,
                style = MaterialTheme.typography.headlineLarge,
                color = colors.primaryText
            )
            Text(
                text = strings.authWelcomeSubtitle,
                style = MaterialTheme.typography.bodyLarge,
                color = colors.secondaryText
            )

            if (!unauthNotice.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = colors.secondaryBackground,
                    border = BorderStroke(1.dp, colors.border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = unauthNotice,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.primaryText,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            if (!authError.isNullOrBlank()) {
                LrErrorState(
                    title = if (requiresConsoleSetup) "Firebase Console activation required" else "Sign-in paused",
                    message = authError,
                    retryLabel = "Dismiss",
                    onRetry = onClearMessages
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            LrPrimaryButton(
                text = strings.authContinueGoogle,
                icon = Icons.Outlined.AccountCircle,
                onClick = onGoogleSignIn,
                modifier = Modifier.fillMaxWidth(),
                testTag = "auth_google_signin_button"
            )

            LrSecondaryButton(
                text = strings.authContinueEmail,
                icon = Icons.Outlined.Email,
                onClick = {
                    onClearMessages()
                    subScreen = AuthSubScreen.EMAIL_AUTH
                },
                modifier = Modifier.fillMaxWidth(),
                testTag = "auth_email_signin_button"
            )

            if (showDevEmulatorPhone) {
                LrSecondaryButton(
                    text = "Dev Only: ${strings.authContinuePhone} (Emulator)",
                    icon = Icons.Outlined.PhoneAndroid,
                    onClick = {
                        onClearMessages()
                        subScreen = AuthSubScreen.PHONE_ENTRY
                    },
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "auth_phone_signin_button"
                )
            }

            TextButton(
                onClick = {
                    onClearMessages()
                    subScreen = AuthSubScreen.ACCOUNT_RECOVERY
                },
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("auth_recovery_help_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.HelpOutline,
                    contentDescription = null,
                    tint = colors.primaryText
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(strings.authAccountRecovery, color = colors.primaryText)
            }

            HorizontalDivider(thickness = 1.dp, color = colors.border)

            Surface(
                shape = RoundedCornerShape(8.dp),
                color = colors.secondaryBackground,
                border = BorderStroke(1.dp, colors.border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Need immediate cyber-fraud help right now?",
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.primaryText
                    )
                    Text(
                        text = "Emergency guidance and official 1930 / cybercrime.gov.in links remain accessible without signing in.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText
                    )
                    LrSecondaryButton(
                        text = strings.authEmergencyAccess,
                        icon = Icons.Outlined.HealthAndSafety,
                        onClick = onOpenEmergencyHelpline,
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "auth_emergency_button"
                    )
                }
            }

            Text(
                text = "By continuing, your sanitized security checks, trusted contacts, and settings sync privately to your UID in Cloud Firestore.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.mutedText
            )
        }
    }
}

@Composable
private fun PhoneEntryScreen(
    errorMessage: String?,
    requiresConsoleSetup: Boolean,
    onSendOtp: (String) -> Unit,
    onUseGoogleInstead: () -> Unit,
    onBack: () -> Unit
) {
    val colors = LocalLrColors.current
    var countryCode by remember { mutableStateOf("+91") }
    var phoneDigits by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.primaryBackground)
            .safeDrawingPadding()
    ) {
        LrTopBar(title = "Mobile Number Sign-In (Dev Emulator)", onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Enter emulator mobile number",
                style = MaterialTheme.typography.headlineMedium,
                color = colors.primaryText
            )
            Text(
                text = "Available only against a configured local Firebase Auth Emulator in debug builds.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.secondaryText
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                LrTextInput(
                    value = countryCode,
                    onValueChange = { if (it.length <= 5) countryCode = it },
                    label = "Code",
                    placeholder = "+91",
                    modifier = Modifier.width(96.dp),
                    testTag = "phone_country_code_input"
                )
                OutlinedTextField(
                    value = phoneDigits,
                    onValueChange = { input -> phoneDigits = input.filter { it.isDigit() || it == ' ' }.take(15) },
                    label = { Text("Mobile number") },
                    placeholder = { Text("9876543210") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    shape = RoundedCornerShape(8.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.primaryText,
                        unfocusedBorderColor = colors.border,
                        focusedTextColor = colors.primaryText,
                        unfocusedTextColor = colors.primaryText
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("phone_number_input")
                )
            }

            if (!errorMessage.isNullOrBlank()) {
                LrErrorState(
                    title = if (requiresConsoleSetup) "Phone Auth not enabled" else "Cannot send verification code",
                    message = errorMessage
                )
                LrSecondaryButton(
                    text = "Continue with Google Sign-In instead",
                    icon = Icons.Outlined.AccountCircle,
                    onClick = onUseGoogleInstead,
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "phone_fallback_google_button"
                )
            }

            LrPrimaryButton(
                text = "Send Verification Code",
                icon = Icons.Outlined.Sms,
                onClick = { onSendOtp("${countryCode.trim()}${phoneDigits.trim()}") },
                modifier = Modifier.fillMaxWidth(),
                testTag = "phone_send_otp_button"
            )
        }
    }
}

@Composable
private fun PhoneOtpVerificationScreen(
    phoneE164: String,
    resendAvailableAtEpochMs: Long,
    errorMessage: String?,
    onVerifyCode: (String) -> Unit,
    onResendCode: () -> Unit,
    onEditNumber: () -> Unit
) {
    val colors = LocalLrColors.current
    var otpCode by remember { mutableStateOf("") }
    var remainingSeconds by remember(resendAvailableAtEpochMs) {
        mutableIntStateOf(AuthValidators.remainingCooldownSeconds(resendAvailableAtEpochMs))
    }

    LaunchedEffect(resendAvailableAtEpochMs) {
        while (remainingSeconds > 0) {
            delay(1000L)
            remainingSeconds = AuthValidators.remainingCooldownSeconds(resendAvailableAtEpochMs)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.primaryBackground)
            .safeDrawingPadding()
    ) {
        LrTopBar(title = "Verify SMS Code", onBack = onEditNumber)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Enter 6-digit code",
                style = MaterialTheme.typography.headlineMedium,
                color = colors.primaryText
            )
            Text(
                text = "Sent to $phoneE164. Never forward SMS verification codes to anyone.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.secondaryText
            )

            OutlinedTextField(
                value = otpCode,
                onValueChange = { otpCode = it.filter { ch -> ch.isDigit() }.take(6) },
                label = { Text("6-digit verification code") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                shape = RoundedCornerShape(8.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colors.primaryText,
                    unfocusedBorderColor = colors.border,
                    focusedTextColor = colors.primaryText,
                    unfocusedTextColor = colors.primaryText
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("otp_code_input")
            )

            if (!errorMessage.isNullOrBlank()) {
                LrErrorState(title = "Verification issue", message = errorMessage)
            }

            LrPrimaryButton(
                text = "Verify & Continue",
                onClick = { onVerifyCode(otpCode) },
                enabled = otpCode.length == 6,
                modifier = Modifier.fillMaxWidth(),
                testTag = "otp_verify_button"
            )

            LrSecondaryButton(
                text = if (remainingSeconds > 0) "Resend code in ${remainingSeconds}s" else "Resend SMS code",
                onClick = onResendCode,
                enabled = remainingSeconds <= 0,
                modifier = Modifier.fillMaxWidth(),
                testTag = "otp_resend_button"
            )

            TextButton(
                onClick = onEditNumber,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Text("Edit mobile number", color = colors.primaryText)
            }
        }
    }
}

@Composable
private fun EmailAuthScreen(
    errorMessage: String?,
    infoMessage: String?,
    requiresConsoleSetup: Boolean,
    onSignIn: (String, String) -> Unit,
    onRegister: (String, String) -> Unit,
    onForgotPassword: (String) -> Unit,
    onUseGoogleInstead: () -> Unit,
    onOpenRecoveryHelp: () -> Unit,
    onBack: () -> Unit
) {
    val colors = LocalLrColors.current
    var isRegisterMode by rememberSaveable { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var localValidationError by remember { mutableStateOf<String?>(null) }
    var showPassword by remember { mutableStateOf(false) }
    var showResetDialog by rememberSaveable { mutableStateOf(false) }
    var resetEmail by remember { mutableStateOf("") }

    val passwordHint = if (isRegisterMode) AuthValidators.validatePassword(password) else null
    val confirmHint = if (
        isRegisterMode &&
        localValidationError == null &&
        confirmPassword.isNotEmpty() &&
        confirmPassword != password
    ) {
        "Passwords do not match yet."
    } else null

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            containerColor = colors.elevatedSurface,
            titleContentColor = colors.primaryText,
            title = { Text("Reset password") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Enter your registered email address to receive a Firebase password reset link.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText
                    )
                    LrTextInput(
                        value = resetEmail,
                        onValueChange = { resetEmail = it },
                        label = "Email address",
                        testTag = "forgot_password_email_input"
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onForgotPassword(resetEmail)
                        showResetDialog = false
                    },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text("Send reset link", color = colors.primaryText)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showResetDialog = false },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text("Cancel", color = colors.secondaryText)
                }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.primaryBackground)
            .safeDrawingPadding()
    ) {
        LrTopBar(
            title = if (isRegisterMode) "Create LR Account" else "Email Sign-In",
            onBack = onBack
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                val tabModifier = Modifier.weight(1f)
                if (!isRegisterMode) {
                    LrPrimaryButton("Sign In", onClick = {
                        localValidationError = null
                        isRegisterMode = false
                    }, modifier = tabModifier, testTag = "email_tab_signin")
                    LrSecondaryButton("Create Account", onClick = {
                        localValidationError = null
                        isRegisterMode = true
                    }, modifier = tabModifier, testTag = "email_tab_register")
                } else {
                    LrSecondaryButton("Sign In", onClick = {
                        localValidationError = null
                        isRegisterMode = false
                    }, modifier = tabModifier, testTag = "email_tab_signin")
                    LrPrimaryButton("Create Account", onClick = {
                        localValidationError = null
                        isRegisterMode = true
                    }, modifier = tabModifier, testTag = "email_tab_register")
                }
            }

            LrTextInput(
                value = email,
                onValueChange = {
                    localValidationError = null
                    email = it
                },
                label = "Email address",
                placeholder = "name@example.com",
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Email,
                    imeAction = ImeAction.Next
                ),
                testTag = "email_auth_email_input"
            )

            OutlinedTextField(
                value = password,
                onValueChange = {
                    localValidationError = null
                    password = it
                },
                label = { Text("Password") },
                singleLine = true,
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = if (isRegisterMode) ImeAction.Next else ImeAction.Done
                ),
                keyboardActions = KeyboardActions(
                    onDone = {
                        if (!isRegisterMode) onSignIn(email, password)
                    }
                ),
                trailingIcon = {
                    IconButton(onClick = { showPassword = !showPassword }) {
                        Icon(
                            imageVector = if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                            contentDescription = if (showPassword) "Hide password" else "Show password",
                            tint = colors.primaryText
                        )
                    }
                },
                supportingText = if (passwordHint != null && password.isNotEmpty()) {
                    { Text(passwordHint, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText) }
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
                    .testTag("email_auth_password_input")
            )

            if (isRegisterMode) {
                OutlinedTextField(
                    value = confirmPassword,
                    onValueChange = {
                        localValidationError = null
                        confirmPassword = it
                    },
                    label = { Text("Confirm password") },
                    singleLine = true,
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            val validationErr = AuthValidators.validatePasswordConfirmation(password, confirmPassword)
                            if (validationErr != null) {
                                localValidationError = validationErr
                            } else {
                                localValidationError = null
                                onRegister(email, password)
                            }
                        }
                    ),
                    supportingText = if (confirmHint != null) {
                        { Text(confirmHint, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText) }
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
                        .testTag("email_auth_confirm_password_input")
                )
            }

            if (!infoMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = colors.secondaryBackground,
                    border = BorderStroke(1.dp, colors.border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(infoMessage, style = MaterialTheme.typography.bodySmall, color = colors.primaryText, modifier = Modifier.padding(12.dp))
                }
            }

            val displayError = localValidationError ?: errorMessage
            if (!displayError.isNullOrBlank()) {
                LrErrorState(
                    title = if (requiresConsoleSetup) "Email/Password provider disabled in Console" else "Sign-in error",
                    message = displayError
                )
                if (requiresConsoleSetup) {
                    LrSecondaryButton(
                        text = "Continue with Google Sign-In instead",
                        icon = Icons.Outlined.AccountCircle,
                        onClick = onUseGoogleInstead,
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "email_fallback_google_button"
                    )
                }
            }

            LrPrimaryButton(
                text = if (isRegisterMode) "Create Account" else "Sign In",
                icon = Icons.Outlined.Lock,
                onClick = {
                    if (isRegisterMode) {
                        val validationErr = AuthValidators.validatePasswordConfirmation(password, confirmPassword)
                        if (validationErr != null) {
                            localValidationError = validationErr
                        } else {
                            localValidationError = null
                            onRegister(email, password)
                        }
                    } else {
                        onSignIn(email, password)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                testTag = "email_auth_submit_button"
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                if (!isRegisterMode) {
                    TextButton(
                        onClick = {
                            resetEmail = email
                            showResetDialog = true
                        },
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("email_forgot_password_button")
                    ) {
                        Text("Forgot password?", color = colors.primaryText)
                    }
                }
                TextButton(
                    onClick = onOpenRecoveryHelp,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text("Account recovery help", color = colors.secondaryText)
                }
            }
        }
    }
}

@Composable
private fun AccountRecoveryScreen(
    strings: LrStrings,
    errorMessage: String?,
    infoMessage: String?,
    onSendPasswordReset: (String) -> Unit,
    onOpenEmailSignIn: () -> Unit,
    onTryGoogleSignIn: () -> Unit,
    onBack: () -> Unit
) {
    val colors = LocalLrColors.current
    var resetEmail by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.primaryBackground)
            .safeDrawingPadding()
    ) {
        LrTopBar(title = strings.authAccountRecovery, onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Recover access to your LR account",
                style = MaterialTheme.typography.headlineMedium,
                color = colors.primaryText
            )
            Text(
                text = "Choose the scenario that matches your issue. Account ownership is verified strictly through Google Sign-In or your verified email inbox.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.secondaryText
            )

            if (!infoMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = colors.secondaryBackground,
                    border = BorderStroke(1.dp, colors.primaryText),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(infoMessage, style = MaterialTheme.typography.bodySmall, color = colors.primaryText, modifier = Modifier.padding(12.dp))
                }
            }

            if (!errorMessage.isNullOrBlank()) {
                LrErrorState(title = "Recovery notice", message = errorMessage)
            }

            Surface(
                shape = RoundedCornerShape(8.dp),
                color = colors.secondaryBackground,
                border = BorderStroke(1.dp, colors.border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("1. Forgot Email & Password", style = MaterialTheme.typography.titleSmall, color = colors.primaryText)
                    Text(
                        "Request a Firebase password reset link sent to your registered email address.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText
                    )
                    LrTextInput(
                        value = resetEmail,
                        onValueChange = { resetEmail = it },
                        label = "Registered email address",
                        testTag = "recovery_reset_email_input"
                    )
                    LrPrimaryButton(
                        text = "Send password reset email",
                        onClick = { onSendPasswordReset(resetEmail) },
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "recovery_send_reset_button"
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(8.dp),
                color = colors.secondaryBackground,
                border = BorderStroke(1.dp, colors.border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("2. Verification email not received", style = MaterialTheme.typography.titleSmall, color = colors.primaryText)
                    Text(
                        "Check your Spam/Promotions folders, confirm the address spelling, then sign in with Email & Password to resend your verification link.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText
                    )
                    LrSecondaryButton(
                        text = "Go to Email Sign-In",
                        onClick = onOpenEmailSignIn,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(8.dp),
                color = colors.secondaryBackground,
                border = BorderStroke(1.dp, colors.border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("3. Lost access to Google Account", style = MaterialTheme.typography.titleSmall, color = colors.primaryText)
                    Text(
                        "Recover your Google Account through Google Account Recovery first, or sign in with your linked Email & Password if you added one earlier in Account Security.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText
                    )
                    LrSecondaryButton(
                        text = "Retry Google Sign-In",
                        onClick = onTryGoogleSignIn,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(8.dp),
                color = colors.secondaryBackground,
                border = BorderStroke(1.dp, colors.border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("4. Permanently lost access to registered email", style = MaterialTheme.typography.titleSmall, color = colors.primaryText)
                    Text(
                        "For security, LR cannot bypass email/Google ownership checks or merge unverified accounts. Recover access with your email provider first, or sign in with your linked Google Account if one was linked.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText
                    )
                }
            }
        }
    }
}

@Composable
private fun EmailVerificationScreen(
    email: String,
    errorMessage: String?,
    infoMessage: String?,
    onResendEmail: () -> Unit,
    onCheckVerified: () -> Unit,
    onSignOut: () -> Unit
) {
    val colors = LocalLrColors.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.primaryBackground)
            .safeDrawingPadding()
            .padding(24.dp)
            .widthIn(max = 600.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Icon(
            imageVector = Icons.Outlined.MarkEmailRead,
            contentDescription = null,
            tint = colors.primaryText
        )
        Text(
            text = "Verify your email address",
            style = MaterialTheme.typography.headlineMedium,
            color = colors.primaryText
        )
        Text(
            text = "A verification link was sent to $email. Confirm your email before accessing or syncing cloud data.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.secondaryText
        )

        if (!infoMessage.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = colors.secondaryBackground,
                border = BorderStroke(1.dp, colors.border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(infoMessage, style = MaterialTheme.typography.bodySmall, color = colors.primaryText, modifier = Modifier.padding(12.dp))
            }
        }

        if (!errorMessage.isNullOrBlank()) {
            LrErrorState(title = "Verification pending", message = errorMessage)
        }

        LrPrimaryButton(
            text = "I've Verified — Continue",
            onClick = onCheckVerified,
            modifier = Modifier.fillMaxWidth(),
            testTag = "email_check_verified_button"
        )
        LrSecondaryButton(
            text = "Resend Verification Link",
            onClick = onResendEmail,
            modifier = Modifier.fillMaxWidth()
        )
        TextButton(
            onClick = onSignOut,
            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
        ) {
            Text("Use a different account", color = colors.secondaryText)
        }
    }
}
