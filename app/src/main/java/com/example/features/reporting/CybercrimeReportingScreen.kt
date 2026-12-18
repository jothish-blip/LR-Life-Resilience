package com.example.features.reporting

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.imePadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.example.core.common.ShareHelper
import com.example.core.design.LrPrimaryButton
import com.example.core.design.LrSecondaryButton
import com.example.core.design.LrTextInput
import com.example.core.design.LrTopBar
import com.example.core.security.SensitiveDataRedactor
import com.example.data.model.CloudIncidentReport
import com.example.ui.theme.LocalLrColors

@Composable
fun CybercrimeReportingScreen(
    initialSummary: String?,
    onBack: () -> Unit,
    canSaveDraft: Boolean = false,
    savedDrafts: List<CloudIncidentReport> = emptyList(),
    onSaveReportDraft: ((title: String, category: String, notes: String, existingReportId: String?, onDone: (Result<String>) -> Unit) -> Unit)? = null,
    onDeleteReportDraft: ((reportId: String, onDone: (Result<Unit>) -> Unit) -> Unit)? = null
) {
    val colors = LocalLrColors.current
    val context = LocalContext.current

    var editingReportId by remember { mutableStateOf<String?>(null) }
    var incidentType by remember { mutableStateOf("Financial / UPI Fraud") }
    var incidentDate by remember { mutableStateOf("") }
    var incidentNotes by remember(initialSummary) { mutableStateOf(initialSummary.orEmpty()) }
    var draftSavedBanner by remember { mutableStateOf<String?>(null) }
    var isSavingDraft by remember { mutableStateOf(false) }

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
            LrTopBar(title = "Cybercrime reporting & recovery", onBack = onBack)

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = colors.secondaryBackground,
                    border = BorderStroke(1.5.dp, colors.primaryText),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "Time matters in financial fraud",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.primaryText
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Call 1930 immediately for financial cyber fraud in India, and inform your bank to freeze unauthorized transfers.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        LrPrimaryButton(
                            text = "Dial 1930 Helpline",
                            icon = Icons.Outlined.Call,
                            onClick = { ShareHelper.dialHelpline(context, "1930") },
                            modifier = Modifier.fillMaxWidth(),
                            testTag = "reporting_dial_1930_button"
                        )
                    }
                }

                Text(
                    text = "Official India reporting portals",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.primaryText
                )

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = colors.primaryBackground,
                    border = BorderStroke(1.dp, colors.border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "National Cyber Crime Reporting Portal (cybercrime.gov.in)",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.primaryText
                        )
                        Text(
                            text = "Official Government of India portal to report cyber fraud, social media impersonation, and online crime.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText
                        )
                        LrSecondaryButton(
                            text = "Open cybercrime.gov.in",
                            icon = Icons.Outlined.OpenInBrowser,
                            onClick = { ShareHelper.openOfficialUrl(context, "https://cybercrime.gov.in") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = colors.primaryBackground,
                    border = BorderStroke(1.dp, colors.border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Sanchar Saathi & Chakshu (sancharsaathi.gov.in)",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.primaryText
                        )
                        Text(
                            text = "Report suspected fraud calls, SMS, and check mobile connections issued in your name.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText
                        )
                        LrSecondaryButton(
                            text = "Open sancharsaathi.gov.in",
                            icon = Icons.Outlined.OpenInBrowser,
                            onClick = { ShareHelper.openOfficialUrl(context, "https://sancharsaathi.gov.in") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                HorizontalDivider(thickness = 1.dp, color = colors.border)

                Text(
                    text = "What evidence to preserve",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.primaryText
                )
                listOf(
                    "• Transaction reference / UTR number, bank statement entry, and exact timestamp.",
                    "• Screenshots of suspicious messages, UPI IDs, and caller numbers.",
                    "• Full website link or APK filename (do not forward live malware)."
                ).forEach { tip ->
                    Text(tip, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                }

                HorizontalDivider(thickness = 1.dp, color = colors.border)

                Text(
                    text = "Prepare sanitized incident summary",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.primaryText
                )
                Text(
                    text = "LR does not file reports on your behalf or upload evidence automatically. Prepare a summary with sensitive PINs/OTPs masked.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.mutedText
                )

                LrTextInput(
                    value = incidentType,
                    onValueChange = { incidentType = it },
                    label = "Incident category",
                    singleLine = true
                )
                LrTextInput(
                    value = incidentDate,
                    onValueChange = { incidentDate = it },
                    label = "Date & approximate time",
                    placeholder = "e.g., 17 Dec, 2:15 PM",
                    singleLine = true
                )
                LrTextInput(
                    value = incidentNotes,
                    onValueChange = { incidentNotes = it },
                    label = "Incident notes / transaction reference",
                    singleLine = false,
                    minLines = 3
                )

                LrPrimaryButton(
                    text = "Share sanitized incident summary",
                    icon = Icons.Outlined.Share,
                    onClick = {
                        val safeNotes = SensitiveDataRedactor.redact(incidentNotes, maskContactIdentifiers = false).sanitizedText
                        val summary = buildString {
                            appendLine("Cyber Incident Summary (Prepared via LR)")
                            appendLine("Category: $incidentType")
                            if (incidentDate.isNotBlank()) appendLine("Date/Time: $incidentDate")
                            appendLine("Details:")
                            appendLine(safeNotes)
                        }
                        ShareHelper.shareSanitizedText(context, "Cyber Incident Summary", summary)
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                if (canSaveDraft && onSaveReportDraft != null) {
                    LrSecondaryButton(
                        text = if (editingReportId != null) {
                            "Update sanitized draft in cloud account"
                        } else {
                            "Save sanitized draft to my cloud account"
                        },
                        onClick = {
                            isSavingDraft = true
                            draftSavedBanner = null
                            onSaveReportDraft(
                                "$incidentType${if (incidentDate.isNotBlank()) " ($incidentDate)" else ""}",
                                incidentType,
                                incidentNotes,
                                editingReportId
                            ) { result ->
                                isSavingDraft = false
                                result.onSuccess { docId ->
                                    editingReportId = docId
                                    draftSavedBanner = "Sanitized draft saved privately to your cloud account."
                                }.onFailure { err ->
                                    draftSavedBanner = err.localizedMessage ?: "Failed to save draft to cloud."
                                }
                            }
                        },
                        enabled = incidentNotes.isNotBlank() && !isSavingDraft,
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "reporting_save_draft_button"
                    )
                }

                if (!draftSavedBanner.isNullOrBlank()) {
                    Text(
                        text = draftSavedBanner!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.primaryText,
                        modifier = Modifier.testTag("reporting_draft_status_banner")
                    )
                }

                if (canSaveDraft && savedDrafts.isNotEmpty()) {
                    HorizontalDivider(thickness = 1.dp, color = colors.border)
                    Text(
                        text = "Saved private cloud drafts (${savedDrafts.size})",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.primaryText
                    )
                    savedDrafts.forEach { draft ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = colors.secondaryBackground,
                            border = BorderStroke(1.dp, colors.border),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("reporting_saved_draft_${draft.id}")
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = draft.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = colors.primaryText
                                    )
                                    Text(
                                        text = draft.sanitizedSummary,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.secondaryText,
                                        maxLines = 2
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        editingReportId = draft.id
                                        incidentType = draft.category.ifBlank { "Financial / UPI Fraud" }
                                        incidentNotes = draft.sanitizedSummary
                                        draftSavedBanner = "Loaded saved draft into editor."
                                    },
                                    modifier = Modifier.testTag("reporting_edit_draft_${draft.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Edit,
                                        contentDescription = "Edit saved draft",
                                        tint = colors.primaryText
                                    )
                                }
                                if (onDeleteReportDraft != null) {
                                    IconButton(
                                        onClick = {
                                            onDeleteReportDraft(draft.id) { res ->
                                                if (editingReportId == draft.id && res.isSuccess) {
                                                    editingReportId = null
                                                }
                                                draftSavedBanner = if (res.isSuccess) {
                                                    "Draft deleted from cloud account."
                                                } else {
                                                    res.exceptionOrNull()?.localizedMessage ?: "Could not delete draft."
                                                }
                                            }
                                        },
                                        modifier = Modifier.testTag("reporting_delete_draft_${draft.id}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.DeleteOutline,
                                            contentDescription = "Delete saved draft",
                                            tint = colors.mutedText
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}
