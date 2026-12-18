package com.example.features.settings

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Logout
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PeopleOutline
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import com.example.core.common.LrNotificationHelper
import com.example.core.common.ShareHelper
import com.example.core.design.LrConfirmDialog
import com.example.core.design.LrSettingsRow
import com.example.core.design.LrSettingsSwitchRow
import com.example.core.design.LrTopBar
import com.example.core.localization.AppLanguage
import com.example.core.localization.LrStrings
import com.example.data.local.UserPreferences
import com.example.data.model.CloudSyncStatusBanner
import com.example.data.model.CloudUserProfile
import com.example.features.profile.CloudSyncStatusChip
import com.example.features.profile.ProfileAvatarCircle
import com.example.ui.theme.LocalLrColors
import com.example.ui.theme.ThemeMode

@Composable
fun SettingsScreen(
    strings: LrStrings,
    preferences: UserPreferences,
    trustedContactsCount: Int,
    profile: CloudUserProfile? = null,
    memoryAvatar: ImageBitmap? = null,
    syncBanner: CloudSyncStatusBanner = CloudSyncStatusBanner.SYNCED,
    onOpenProfile: () -> Unit = {},
    onOpenAccountSecurity: () -> Unit = {},
    onSignOut: () -> Unit = {},
    onOpenDeleteAccount: () -> Unit = {},
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetLanguage: (AppLanguage) -> Unit,
    onSetLocalOnly: (Boolean) -> Unit,
    onSetAiAssisted: (Boolean) -> Unit,
    onSetSaveHistory: (Boolean) -> Unit,
    onSetRedactSensitive: (Boolean) -> Unit,
    onSetRetentionDays: (Int) -> Unit,
    onClearHistory: () -> Unit,
    onSetNotificationsEnabled: (Boolean) -> Unit,
    onSetSafetyReminders: (Boolean) -> Unit,
    onSetAnalysisNotifications: (Boolean) -> Unit,
    onOpenTrustedContacts: () -> Unit,
    onOpenAttackLab: () -> Unit
) {
    val colors = LocalLrColors.current
    val context = LocalContext.current

    var showThemeDialog by rememberSaveable { mutableStateOf(false) }
    var showLanguageDialog by rememberSaveable { mutableStateOf(false) }
    var showRetentionDialog by rememberSaveable { mutableStateOf(false) }
    var showAiConsentDialog by rememberSaveable { mutableStateOf(false) }
    var showClearHistoryDialog by rememberSaveable { mutableStateOf(false) }
    var showSignOutDialog by rememberSaveable { mutableStateOf(false) }
    var showNotificationDeniedBanner by rememberSaveable { mutableStateOf(false) }
    var aboutTopic by rememberSaveable { mutableStateOf<Pair<String, String>?>(null) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        showNotificationDeniedBanner = !granted
        onSetNotificationsEnabled(granted)
    }

    if (showThemeDialog) {
        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            containerColor = colors.elevatedSurface,
            titleContentColor = colors.primaryText,
            title = { Text(strings.appearanceSection, style = MaterialTheme.typography.titleLarge) },
            text = {
                Column {
                    listOf(
                        ThemeMode.SYSTEM to "System default",
                        ThemeMode.LIGHT to "Light",
                        ThemeMode.DARK to "Dark"
                    ).forEach { (mode, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .clickable {
                                    onSetThemeMode(mode)
                                    showThemeDialog = false
                                },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = preferences.themeMode == mode,
                                onClick = {
                                    onSetThemeMode(mode)
                                    showThemeDialog = false
                                },
                                colors = RadioButtonDefaults.colors(selectedColor = colors.primaryText)
                            )
                            Text(label, style = MaterialTheme.typography.bodyLarge, color = colors.primaryText)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showThemeDialog = false }) {
                    Text("Close", color = colors.primaryText)
                }
            }
        )
    }

    if (showLanguageDialog) {
        AlertDialog(
            onDismissRequest = { showLanguageDialog = false },
            containerColor = colors.elevatedSurface,
            titleContentColor = colors.primaryText,
            title = { Text(strings.languageSection, style = MaterialTheme.typography.titleLarge) },
            text = {
                Column {
                    AppLanguage.entries.forEach { lang ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .clickable {
                                    onSetLanguage(lang)
                                    showLanguageDialog = false
                                },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = preferences.language == lang,
                                onClick = {
                                    onSetLanguage(lang)
                                    showLanguageDialog = false
                                },
                                colors = RadioButtonDefaults.colors(selectedColor = colors.primaryText)
                            )
                            Text("${lang.nativeName} (${lang.displayName})", style = MaterialTheme.typography.bodyLarge, color = colors.primaryText)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLanguageDialog = false }) {
                    Text("Close", color = colors.primaryText)
                }
            }
        )
    }

    if (showRetentionDialog) {
        AlertDialog(
            onDismissRequest = { showRetentionDialog = false },
            containerColor = colors.elevatedSurface,
            titleContentColor = colors.primaryText,
            title = { Text("Data retention", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column {
                    listOf(7 to "7 days", 30 to "30 days", 90 to "90 days", 365 to "1 year (365 days)").forEach { (days, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .clickable {
                                    onSetRetentionDays(days)
                                    showRetentionDialog = false
                                },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = preferences.dataRetentionDays == days,
                                onClick = {
                                    onSetRetentionDays(days)
                                    showRetentionDialog = false
                                },
                                colors = RadioButtonDefaults.colors(selectedColor = colors.primaryText)
                            )
                            Text(label, style = MaterialTheme.typography.bodyLarge, color = colors.primaryText)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showRetentionDialog = false }) {
                    Text("Close", color = colors.primaryText)
                }
            }
        )
    }

    if (showAiConsentDialog) {
        LrConfirmDialog(
            title = "External AI-assisted analysis",
            message = "When enabled, sanitized content (after masking OTPs, PINs, passwords, tokens, API keys, Aadhaar, card numbers, emails, UPI IDs, and phone numbers) is sent securely to an external AI safety service. You can revoke this consent anytime.",
            confirmText = "Grant consent & enable",
            dismissText = "Cancel",
            onConfirm = {
                showAiConsentDialog = false
                onSetAiAssisted(true)
            },
            onDismiss = {
                showAiConsentDialog = false
                onSetAiAssisted(false)
            }
        )
    }

    if (showClearHistoryDialog) {
        LrConfirmDialog(
            title = "Clear cloud analysis history?",
            message = "All saved analysis summaries will be permanently removed from your cloud account.",
            confirmText = "Clear history",
            dismissText = "Cancel",
            onConfirm = {
                showClearHistoryDialog = false
                onClearHistory()
            },
            onDismiss = { showClearHistoryDialog = false }
        )
    }

    if (showSignOutDialog) {
        LrConfirmDialog(
            title = "Sign out of LR?",
            message = "Signing out clears in-memory session data and avatar previews on this device. Your cloud data stays safely protected under your account.",
            confirmText = strings.logoutLabel,
            dismissText = "Cancel",
            onConfirm = {
                showSignOutDialog = false
                onSignOut()
            },
            onDismiss = { showSignOutDialog = false }
        )
    }

    aboutTopic?.let { (title, body) ->
        AlertDialog(
            onDismissRequest = { aboutTopic = null },
            containerColor = colors.elevatedSurface,
            titleContentColor = colors.primaryText,
            textContentColor = colors.secondaryText,
            title = { Text(title, style = MaterialTheme.typography.titleLarge) },
            text = { Text(body, style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                TextButton(onClick = { aboutTopic = null }) {
                    Text("Close", color = colors.primaryText)
                }
            }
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
            LrTopBar(title = strings.settingsTitle)

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
            ) {
                SectionLabel("Account & Sync")
                if (profile != null) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = colors.secondaryBackground,
                        border = BorderStroke(1.dp, colors.border),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 6.dp)
                            .clickable(onClick = onOpenProfile)
                            .testTag("settings_profile_card")
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ProfileAvatarCircle(
                                memoryAvatar = memoryAvatar,
                                initials = profile.initials,
                                sizeDp = 48
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = profile.fullName.ifBlank { "LR Account" },
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.primaryText
                                )
                                Text(
                                    text = "${profile.profession} • ${profile.stateOrRegion}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.secondaryText
                                )
                            }
                            CloudSyncStatusChip(syncBanner = syncBanner)
                        }
                    }
                }
                LrSettingsRow(
                    icon = Icons.Outlined.PersonOutline,
                    title = strings.profileTitle,
                    subtitle = "Edit name, location, language, or profile photo",
                    onClick = onOpenProfile
                )
                LrSettingsRow(
                    icon = Icons.Outlined.Security,
                    title = strings.accountSecurityTitle,
                    subtitle = "Manage Google, Mobile OTP, Email & Password sign-in methods",
                    onClick = onOpenAccountSecurity
                )
                LrSettingsRow(
                    icon = Icons.Outlined.Logout,
                    title = strings.logoutLabel,
                    onClick = { showSignOutDialog = true },
                    showDivider = false
                )

                HorizontalDivider(thickness = 1.dp, color = colors.border)
                SectionLabel(strings.appearanceSection)
                LrSettingsRow(
                    icon = Icons.Outlined.Palette,
                    title = "Theme",
                    valueText = when (preferences.themeMode) {
                        ThemeMode.SYSTEM -> "System"
                        ThemeMode.LIGHT -> "Light"
                        ThemeMode.DARK -> "Dark"
                    },
                    onClick = { showThemeDialog = true }
                )
                LrSettingsRow(
                    icon = Icons.Outlined.Language,
                    title = strings.languageSection,
                    valueText = preferences.language.nativeName,
                    onClick = { showLanguageDialog = true },
                    showDivider = false
                )

                HorizontalDivider(thickness = 1.dp, color = colors.border)
                SectionLabel(strings.analysisPrefsSection)
                LrSettingsSwitchRow(
                    title = "Local-only processing",
                    subtitle = "Keep all checks strictly on-device; disables external AI and network lookups.",
                    checked = preferences.localOnlyProcessing,
                    onCheckedChange = onSetLocalOnly,
                    modifier = Modifier.testTag("settings_local_only_switch")
                )
                LrSettingsSwitchRow(
                    title = "Optional AI-assisted analysis",
                    subtitle = if (preferences.externalAiConsentGranted) {
                        "External AI safety explanation enabled with your consent."
                    } else {
                        "Requires your explicit consent before sending masked text."
                    },
                    checked = preferences.aiAssistedAnalysis && !preferences.localOnlyProcessing,
                    enabled = !preferences.localOnlyProcessing,
                    onCheckedChange = { enable ->
                        if (enable && !preferences.externalAiConsentGranted) {
                            showAiConsentDialog = true
                        } else {
                            onSetAiAssisted(enable)
                        }
                    },
                    modifier = Modifier.testTag("settings_ai_assisted_switch")
                )
                LrSettingsSwitchRow(
                    title = "Save analysis history",
                    subtitle = "Stores sanitized summaries only under your account; disables saving when turned off.",
                    checked = preferences.saveAnalysisHistory,
                    onCheckedChange = onSetSaveHistory,
                    modifier = Modifier.testTag("settings_save_history_switch")
                )
                LrSettingsSwitchRow(
                    title = "Mask contact info in exports",
                    subtitle = "Masks phone numbers, emails, and UPI IDs in exports. OTPs, PINs, passwords, tokens, Aadhaar, PAN, and card numbers are always redacted.",
                    checked = preferences.redactSensitiveInfo,
                    onCheckedChange = onSetRedactSensitive,
                    showDivider = false,
                    modifier = Modifier.testTag("settings_redact_sensitive_switch")
                )

                HorizontalDivider(thickness = 1.dp, color = colors.border)
                SectionLabel(strings.privacySection)
                LrSettingsRow(
                    icon = Icons.Outlined.PrivacyTip,
                    title = "Manage Android permissions",
                    subtitle = "Review camera or notification permissions in system settings",
                    onClick = { ShareHelper.openAppSettings(context) }
                )
                LrSettingsRow(
                    title = "Data retention",
                    valueText = "${preferences.dataRetentionDays.coerceIn(1, 365)} days",
                    onClick = { showRetentionDialog = true }
                )
                LrSettingsRow(
                    title = "Manage external AI consent",
                    valueText = if (preferences.externalAiConsentGranted) "Granted" else "Not granted",
                    onClick = { showAiConsentDialog = true }
                )
                LrSettingsRow(
                    title = "Clear cloud analysis history",
                    onClick = { showClearHistoryDialog = true }
                )
                LrSettingsRow(
                    icon = Icons.Outlined.DeleteForever,
                    title = strings.deleteAccountLabel,
                    subtitle = "Permanently wipe Firestore data, avatar, and authentication",
                    onClick = onOpenDeleteAccount,
                    showDivider = false
                )

                HorizontalDivider(thickness = 1.dp, color = colors.border)
                SectionLabel(strings.notificationsSection)
                if (showNotificationDeniedBanner ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        preferences.notificationsEnabled &&
                        !LrNotificationHelper.hasNotificationPermission(context))
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = colors.secondaryBackground,
                        border = BorderStroke(1.dp, colors.potentialRiskBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 6.dp)
                            .testTag("settings_notification_permission_banner")
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "System notification permission is turned off. Enable notifications in Android App Settings to receive analysis updates and weekly safety reminders.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.primaryText
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(
                                    onClick = { ShareHelper.openAppSettings(context) },
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("settings_open_notification_settings_button")
                                ) {
                                    Text("Open App Settings", color = colors.primaryText)
                                }
                                if (showNotificationDeniedBanner) {
                                    TextButton(
                                        onClick = { showNotificationDeniedBanner = false },
                                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                    ) {
                                        Text("Dismiss", color = colors.secondaryText)
                                    }
                                }
                            }
                        }
                    }
                }
                LrSettingsSwitchRow(
                    title = "Enable notifications",
                    subtitle = "Only user-requested reminders and analysis completion updates.",
                    checked = preferences.notificationsEnabled,
                    onCheckedChange = { enable ->
                        if (enable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            !LrNotificationHelper.hasNotificationPermission(context)
                        ) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            showNotificationDeniedBanner = false
                            onSetNotificationsEnabled(enable)
                        }
                    },
                    modifier = Modifier.testTag("settings_notifications_switch")
                )
                LrSettingsSwitchRow(
                    title = "Weekly safety reminders",
                    checked = preferences.safetyRemindersEnabled,
                    enabled = preferences.notificationsEnabled,
                    onCheckedChange = onSetSafetyReminders,
                    modifier = Modifier.testTag("settings_safety_reminders_switch")
                )
                LrSettingsSwitchRow(
                    title = "Analysis notifications",
                    checked = preferences.analysisNotificationsEnabled,
                    enabled = preferences.notificationsEnabled,
                    onCheckedChange = onSetAnalysisNotifications,
                    showDivider = false,
                    modifier = Modifier.testTag("settings_analysis_notifications_switch")
                )

                HorizontalDivider(thickness = 1.dp, color = colors.border)
                SectionLabel(strings.trustedContactsSection)
                LrSettingsRow(
                    icon = Icons.Outlined.PeopleOutline,
                    title = "Manage trusted contacts",
                    valueText = "$trustedContactsCount saved",
                    onClick = onOpenTrustedContacts,
                    showDivider = false
                )

                HorizontalDivider(thickness = 1.dp, color = colors.border)
                SectionLabel(strings.aboutSection)
                LrSettingsRow(
                    icon = Icons.Outlined.BugReport,
                    title = "LR Attack Laboratory",
                    subtitle = "Run synthetic non-live scam test fixtures locally",
                    onClick = onOpenAttackLab
                )
                LrSettingsRow(
                    icon = Icons.Outlined.Info,
                    title = "Product mission",
                    onClick = {
                        aboutTopic = "LR — Life & Resilience" to
                            "Check before you trust.\n\nLR helps families, students, and everyday Android users detect, understand, verify, and recover from digital fraud before deception causes harm."
                    }
                )
                LrSettingsRow(
                    title = "Security limitations",
                    onClick = {
                        aboutTopic = "Security limitations" to
                            "LR does not monitor SMS inboxes, call logs, WhatsApp chats, or banking apps in the background. Static APK inspection does not replace full binary malware scanning. Always verify urgent financial requests through official channels."
                    }
                )
                LrSettingsRow(
                    title = "Privacy policy & terms of use",
                    onClick = {
                        aboutTopic = "Privacy & Terms" to
                            "LR follows data minimization and UID-isolated cloud storage. Every user account has its own private Firestore namespace enforced by server-side Security Rules. External AI processing occurs only after your explicit consent, with sensitive data masked first."
                    }
                )
                LrSettingsRow(
                    title = "Open-source licenses",
                    onClick = {
                        aboutTopic = "Open-source libraries" to
                            "Built with Jetpack Compose, Material 3, Firebase Auth, Cloud Firestore, Firebase AI Logic, Firebase App Check, Remote Config, Credential Manager, DataStore, Navigation Compose, WorkManager, CameraX, and ML Kit."
                    }
                )
                LrSettingsRow(
                    title = "Application version",
                    valueText = com.example.BuildConfig.VERSION_NAME,
                    onClick = {},
                    showDivider = false
                )

                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    val colors = LocalLrColors.current
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = colors.mutedText,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 6.dp)
    )
}
