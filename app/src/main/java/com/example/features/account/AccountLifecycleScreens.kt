package com.example.features.account

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.authentication.AuthRepository
import com.example.core.authentication.AuthUserSummary
import com.example.core.design.LrErrorState
import com.example.core.design.LrLoadingState
import com.example.core.design.LrPrimaryButton
import com.example.core.design.LrSecondaryButton
import com.example.core.design.LrTextInput
import com.example.core.design.LrTopBar
import com.example.core.localization.LrStrings
import com.example.data.repository.LegacyMigrationExecutionResult
import com.example.data.repository.LegacyRecordSummary
import com.example.features.common.AccountDeletionStatus
import com.example.features.profile.ReauthenticationDialog
import com.example.ui.theme.LocalLrColors

@Composable
fun LegacyMigrationDialog(
    summary: LegacyRecordSummary,
    onDeleteWithoutUploading: () -> Unit,
    onDismissQuarantined: () -> Unit
) {
    val colors = LocalLrColors.current
    AlertDialog(
        onDismissRequest = onDismissQuarantined,
        containerColor = colors.elevatedSurface,
        titleContentColor = colors.primaryText,
        textContentColor = colors.secondaryText,
        title = { Text("Unowned local records isolated", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "An earlier unowned local database was found on this device (${summary.analysisCount} analyses, ${summary.contactCount} trusted contacts, ${summary.checklistCount} checklist items).",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    text = "Because pre-cloud records lack a verified Firebase account owner, LR keeps them quarantined on this device and will never upload them into your signed-in account.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.primaryText
                )
            }
        },
        confirmButton = {
            LrPrimaryButton(
                text = "Delete legacy data without uploading",
                onClick = onDeleteWithoutUploading,
                testTag = "legacy_migration_delete_button"
            )
        },
        dismissButton = {
            TextButton(
                onClick = onDismissQuarantined,
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("legacy_migration_keep_button")
            ) {
                Text("Keep quarantined on device", color = colors.primaryText)
            }
        }
    )
}

@Composable
fun LegacyMigrationBanner(
    result: LegacyMigrationExecutionResult,
    onDismiss: () -> Unit
) {
    val colors = LocalLrColors.current
    val msg = when (result) {
        is LegacyMigrationExecutionResult.QuarantinedUnowned -> result.message
        is LegacyMigrationExecutionResult.DeletedWithoutUpload ->
            "Deleted ${result.deletedItems} legacy local records without uploading."
        is LegacyMigrationExecutionResult.MigrationFailedPreservingLocal ->
            result.reason
        LegacyMigrationExecutionResult.NothingToMigrate -> return
    }
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = colors.secondaryBackground,
        border = BorderStroke(1.dp, colors.primaryText),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(msg, style = MaterialTheme.typography.bodySmall, color = colors.primaryText)
            TextButton(onClick = onDismiss, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                Text("Dismiss", color = colors.primaryText)
            }
        }
    }
}

@Composable
fun AccountDeletionScreen(
    strings: LrStrings,
    user: AuthUserSummary,
    authRepository: AuthRepository,
    deletionStatus: AccountDeletionStatus,
    onExecuteDelete: () -> Unit,
    onResetStatus: () -> Unit,
    onBack: () -> Unit
) {
    val isRunning = deletionStatus is AccountDeletionStatus.Running
    val isCompleted = deletionStatus is AccountDeletionStatus.Completed

    BackHandler(enabled = !isRunning && !isCompleted) {
        onResetStatus()
        onBack()
    }

    val colors = LocalLrColors.current
    var confirmationText by remember { mutableStateOf("") }
    var reauthError by remember { mutableStateOf<String?>(null) }
    var showReauthModal by rememberSaveable { mutableStateOf(false) }

    val confirmedMatch = confirmationText.trim().equals("DELETE", ignoreCase = false)

    if (showReauthModal || deletionStatus is AccountDeletionStatus.RequiresReauthentication) {
        ReauthenticationDialog(
            user = user,
            authRepository = authRepository,
            onSuccess = {
                showReauthModal = false
                reauthError = null
                onExecuteDelete()
            },
            onError = { reauthError = it },
            onDismiss = {
                showReauthModal = false
                if (deletionStatus is AccountDeletionStatus.RequiresReauthentication) {
                    onResetStatus()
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
            LrTopBar(
                title = strings.deleteAccountLabel,
                onBack = if (!isRunning && !isCompleted) {
                    {
                        onResetStatus()
                        onBack()
                    }
                } else null
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = colors.secondaryBackground,
                    border = BorderStroke(1.5.dp, colors.primaryText),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = colors.primaryText)
                        Text(
                            text = "This action is permanent and cannot be undone.",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.primaryText
                        )
                        Text(
                            text = "Deleting your LR account permanently erases:\n" +
                                "• Your user profile and preferences\n" +
                                "• All cloud-synced analysis history\n" +
                                "• All trusted contacts and safety checklists\n" +
                                "• Consent records, report drafts, and security alerts\n" +
                                "• Your Firebase Authentication account and local caches",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText
                        )
                        Text(
                            text = "Security disclosure: Fresh authentication (within 5 minutes) is required before any cloud records are touched. On the free Spark plan, other previously signed-in devices remain blocked from new cloud writes once your profile is removed, though short-lived cached tokens on remote devices expire naturally within about 1 hour.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.mutedText
                        )
                    }
                }

                if (!reauthError.isNullOrBlank()) {
                    LrErrorState(title = "Reauthentication error", message = reauthError!!)
                }

                when (deletionStatus) {
                    is AccountDeletionStatus.Running -> {
                        LrLoadingState(message = deletionStatus.stepDescription)
                    }
                    is AccountDeletionStatus.Failed -> {
                        LrErrorState(
                            title = "Account deletion did not complete",
                            message = listOfNotNull(deletionStatus.reason, deletionStatus.partialDetails).joinToString("\n"),
                            retryLabel = "Retry permanent deletion",
                            onRetry = onExecuteDelete
                        )
                    }
                    AccountDeletionStatus.Completed -> {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = colors.secondaryBackground,
                            border = BorderStroke(1.dp, colors.primaryText),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Your account and all cloud records have been permanently deleted.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.primaryText,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                    AccountDeletionStatus.Idle,
                    AccountDeletionStatus.RequiresReauthentication -> {
                        LrTextInput(
                            value = confirmationText,
                            onValueChange = { confirmationText = it.take(12) },
                            label = "Type DELETE in uppercase to confirm",
                            placeholder = "DELETE",
                            testTag = "account_delete_confirm_input"
                        )

                        Spacer(modifier = Modifier.height(4.dp))

                        LrPrimaryButton(
                            text = strings.deleteAccountLabel,
                            icon = Icons.Outlined.DeleteForever,
                            enabled = confirmedMatch,
                            onClick = onExecuteDelete,
                            modifier = Modifier.fillMaxWidth(),
                            testTag = "account_delete_execute_button"
                        )
                        LrSecondaryButton(
                            text = "Cancel and keep my account",
                            onClick = {
                                onResetStatus()
                                onBack()
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}
