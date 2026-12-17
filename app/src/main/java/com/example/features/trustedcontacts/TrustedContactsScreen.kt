package com.example.features.trustedcontacts

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PeopleOutline
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.common.ShareHelper
import com.example.core.design.LrEmptyState
import com.example.core.design.LrErrorState
import com.example.core.design.LrPrimaryButton
import com.example.core.design.LrSecondaryButton
import com.example.core.design.LrTextInput
import com.example.core.design.LrTopBar
import com.example.domain.model.TrustedContact
import com.example.ui.theme.LocalLrColors

@Composable
fun TrustedContactsScreen(
    contacts: List<TrustedContact>,
    onSaveContact: (TrustedContact) -> Unit,
    onDeleteContact: (Long) -> Unit,
    onBack: () -> Unit,
    contactSaveError: String? = null,
    legacyMigrationNotice: String? = null,
    onDismissSaveError: () -> Unit = {},
    onDismissMigrationNotice: () -> Unit = {},
    onMigrateLegacyContacts: () -> Unit = {}
) {
    val colors = LocalLrColors.current
    val context = LocalContext.current

    var showDialog by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableStateOf(0L) }
    var nameInput by rememberSaveable { mutableStateOf("") }
    var phoneInput by rememberSaveable { mutableStateOf("") }
    var relationInput by rememberSaveable { mutableStateOf("Family") }

    val hasLegacyContacts = contacts.any { it.isLegacyUnencrypted }

    fun openAdd() {
        editingId = 0L
        nameInput = ""
        phoneInput = ""
        relationInput = "Family"
        showDialog = true
    }

    fun openEdit(contact: TrustedContact) {
        editingId = contact.id
        nameInput = if (contact.decryptionError != null) "" else contact.name
        phoneInput = contact.phoneOrHandle
        relationInput = contact.relationship
        showDialog = true
    }

    if (showDialog) {
        AlertDialog(
            onDismissRequest = { showDialog = false },
            containerColor = colors.elevatedSurface,
            titleContentColor = colors.primaryText,
            title = {
                Text(
                    if (editingId == 0L) "Add trusted person" else "Edit trusted person",
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LrTextInput(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        label = "Name",
                        placeholder = "e.g., Sister / Son / Mentor",
                        testTag = "trusted_contact_name_input"
                    )
                    LrTextInput(
                        value = phoneInput,
                        onValueChange = { phoneInput = it },
                        label = "Phone or handle (hardware-encrypted locally)",
                        placeholder = "+91 ...",
                        testTag = "trusted_contact_phone_input"
                    )
                    LrTextInput(
                        value = relationInput,
                        onValueChange = { relationInput = it },
                        label = "Relationship",
                        placeholder = "Family / Friend"
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (nameInput.isNotBlank()) {
                            onSaveContact(
                                TrustedContact(
                                    id = editingId,
                                    name = nameInput,
                                    phoneOrHandle = phoneInput,
                                    relationship = relationInput,
                                    addedAt = System.currentTimeMillis()
                                )
                            )
                            showDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primaryButton,
                        contentColor = colors.primaryButtonText
                    ),
                    modifier = Modifier.testTag("trusted_contact_save_button")
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDialog = false }) {
                    Text("Cancel", color = colors.primaryText)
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
                title = "Trusted contacts",
                onBack = onBack,
                actions = {
                    IconButton(
                        onClick = { openAdd() },
                        modifier = Modifier.testTag("trusted_contact_add_icon")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = "Add trusted contact",
                            tint = colors.primaryText
                        )
                    }
                }
            )

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = colors.secondaryBackground,
                        border = BorderStroke(1.dp, colors.border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "LR never reads or uploads your phone address book. Trusted contacts are entered manually and protected using Android Keystore AES-256-GCM encryption.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                if (!contactSaveError.isNullOrBlank()) {
                    item {
                        LrErrorState(
                            title = "Could not encrypt contact securely",
                            message = contactSaveError,
                            retryLabel = "Dismiss",
                            onRetry = onDismissSaveError
                        )
                    }
                }

                if (!legacyMigrationNotice.isNullOrBlank()) {
                    item {
                        LrErrorState(
                            title = "Encryption upgrade status",
                            message = legacyMigrationNotice,
                            retryLabel = "Dismiss",
                            onRetry = onDismissMigrationNotice
                        )
                    }
                }

                if (hasLegacyContacts) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = colors.secondaryBackground,
                            border = BorderStroke(1.5.dp, colors.primaryText),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Legacy encoded contacts found",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.primaryText
                                )
                                Text(
                                    text = "One or more contacts were saved with a legacy format from an earlier build. Upgrade them to hardware-backed AES-256-GCM encryption or remove them.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.secondaryText
                                )
                                LrSecondaryButton(
                                    text = "Upgrade encryption now",
                                    onClick = onMigrateLegacyContacts,
                                    modifier = Modifier.fillMaxWidth(),
                                    testTag = "trusted_contact_upgrade_legacy_button"
                                )
                            }
                        }
                    }
                }

                if (contacts.isEmpty()) {
                    item {
                        LrEmptyState(
                            icon = Icons.Outlined.PeopleOutline,
                            title = "No trusted contacts yet",
                            description = "Add someone you trust so you can quickly share a sanitized check or emergency advice.",
                            actionLabel = "Add trusted person",
                            onAction = { openAdd() }
                        )
                    }
                } else {
                    items(contacts, key = { it.id }) { contact ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = colors.primaryBackground,
                            border = BorderStroke(1.dp, colors.border),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = contact.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = colors.primaryText
                                        )
                                        Text(
                                            text = "${contact.relationship}${if (contact.phoneOrHandle.isNotBlank()) " • ${contact.phoneOrHandle}" else ""}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.secondaryText
                                        )
                                        if (contact.isLegacyUnencrypted) {
                                            Text(
                                                text = "Legacy format — tap Upgrade encryption above.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colors.mutedText
                                            )
                                        }
                                        if (!contact.decryptionError.isNullOrBlank()) {
                                            Text(
                                                text = contact.decryptionError,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colors.mutedText
                                            )
                                        }
                                    }
                                    IconButton(onClick = { openEdit(contact) }) {
                                        Icon(
                                            imageVector = Icons.Outlined.Edit,
                                            contentDescription = "Edit contact",
                                            tint = colors.primaryText
                                        )
                                    }
                                    IconButton(onClick = { onDeleteContact(contact.id) }) {
                                        Icon(
                                            imageVector = Icons.Outlined.DeleteOutline,
                                            contentDescription = "Remove contact",
                                            tint = colors.mutedText
                                        )
                                    }
                                }
                                if (contact.decryptionError == null) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    LrSecondaryButton(
                                        text = "Share emergency guidance",
                                        icon = Icons.Outlined.Share,
                                        onClick = {
                                            ShareHelper.shareSanitizedText(
                                                context,
                                                "Safety check with ${contact.name}",
                                                "Hi ${contact.name}, I received a suspicious call/message and am checking it via LR before taking action. Can we review it together?"
                                            )
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }

                    item {
                        LrPrimaryButton(
                            text = "Add trusted person",
                            icon = Icons.Outlined.Add,
                            onClick = { openAdd() },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}
