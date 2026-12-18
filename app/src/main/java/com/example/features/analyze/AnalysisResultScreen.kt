package com.example.features.analyze

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.PeopleOutline
import androidx.compose.material.icons.outlined.ReportProblem
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.common.LrTtsHelper
import com.example.core.common.ShareHelper
import com.example.core.design.LrExpandableSection
import com.example.core.design.LrPrimaryButton
import com.example.core.design.LrRecommendedActionItem
import com.example.core.design.LrRiskBadge
import com.example.core.design.LrSecondaryButton
import com.example.core.design.LrThreatIndicatorRow
import com.example.core.design.LrTopBar
import com.example.core.localization.AppLanguage
import com.example.core.localization.LrStrings
import com.example.domain.model.AnalysisResult
import com.example.domain.model.AssessmentLevel
import com.example.domain.model.TrustedContact
import com.example.ui.theme.LocalLrColors
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AnalysisResultScreen(
    result: AnalysisResult,
    strings: LrStrings,
    language: AppLanguage,
    aiBanner: String?,
    trustedContacts: List<TrustedContact>,
    onBack: () -> Unit,
    onToggleSave: (AnalysisResult) -> Unit,
    onAnalyzeAnother: () -> Unit,
    onReportActivity: (String) -> Unit,
    cloudSaveError: String? = null
) {
    val colors = LocalLrColors.current
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val ttsHelper = remember { LrTtsHelper(context) }

    DisposableEffect(Unit) {
        onDispose { ttsHelper.shutdown() }
    }

    val assessmentLabel = when (result.assessment) {
        AssessmentLevel.HIGH_RISK -> strings.assessmentHighRisk
        AssessmentLevel.POTENTIAL_RISK -> strings.assessmentPotentialRisk
        AssessmentLevel.NO_OBVIOUS_RISK -> strings.assessmentNoObviousRisk
        AssessmentLevel.INSUFFICIENT_INFORMATION -> strings.assessmentInsufficientInfo
        AssessmentLevel.ANALYSIS_UNAVAILABLE -> strings.assessmentUnavailable
    }

    val sanitizedShareText = remember(result) {
        ShareHelper.formatSanitizedResultForShare(result)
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
                title = strings.sectionAssessment,
                onBack = onBack
            )

            Box(modifier = Modifier.weight(1f)) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    if (!aiBanner.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = colors.secondaryBackground,
                            border = BorderStroke(1.dp, colors.border),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Cloud AI unavailable ($aiBanner). Local safety results are shown below.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.secondaryText,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }

                    if (!cloudSaveError.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = colors.secondaryBackground,
                            border = BorderStroke(1.dp, colors.primaryText),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("result_cloud_save_error_banner")
                        ) {
                            Text(
                                text = cloudSaveError,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.primaryText,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }

                    // 1. Assessment & 2. Potential threat category & 3. Short summary
                    Column {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            LrRiskBadge(
                                assessment = result.assessment,
                                label = assessmentLabel,
                                modifier = Modifier.testTag("result_assessment_badge")
                            )
                            val syncLabel = when (result.syncStatus) {
                                com.example.domain.model.SyncStatus.SYNCED -> "Cloud synced"
                                com.example.domain.model.SyncStatus.PENDING_SYNC -> "Sync pending"
                                com.example.domain.model.SyncStatus.RETRY_REQUIRED -> "Retry cloud save"
                                com.example.domain.model.SyncStatus.LOCAL_ONLY -> "Local only"
                            }
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = colors.secondaryBackground,
                                border = BorderStroke(1.dp, colors.border),
                                modifier = Modifier.testTag("result_sync_status_badge")
                            ) {
                                Text(
                                    text = syncLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.secondaryText,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        if (result.threatCategories.isNotEmpty()) {
                            Text(
                                text = result.threatCategories.joinToString(" • "),
                                style = MaterialTheme.typography.titleLarge,
                                color = colors.primaryText
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                        Text(
                            text = result.summary,
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.primaryText
                        )
                    }

                    // Top priority recommended action visible immediately without scrolling
                    if (result.recommendedActions.isNotEmpty()) {
                        LrRecommendedActionItem(
                            index = 1,
                            text = result.recommendedActions.first(),
                            highlighted = true,
                            modifier = Modifier.testTag("result_top_action")
                        )
                    }

                    // 4. What LR found (Observed vs Inferred)
                    HorizontalDivider(thickness = 1.dp, color = colors.border)
                    Column {
                        Text(
                            text = strings.sectionWhatLrFound,
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.primaryText
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        result.observedIndicators.forEach { item ->
                            LrThreatIndicatorRow(text = item, isObserved = true)
                        }
                        result.inferredIndicators.forEach { item ->
                            LrThreatIndicatorRow(text = item, isObserved = false)
                        }
                    }

                    // 5. Why it matters
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = colors.secondaryBackground,
                        border = BorderStroke(1.dp, colors.border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text = strings.sectionWhyItMatters,
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.primaryText
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = result.whyItMatters,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.secondaryText
                            )
                        }
                    }

                    // 6. Recommended actions
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = strings.sectionRecommendedActions,
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.primaryText
                        )
                        result.recommendedActions.forEachIndexed { idx, action ->
                            LrRecommendedActionItem(
                                index = idx + 1,
                                text = action,
                                highlighted = false
                            )
                        }
                    }

                    // 7. Verification steps
                    if (result.verificationSteps.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = strings.sectionVerificationSteps,
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.primaryText
                            )
                            result.verificationSteps.forEach { step ->
                                LrThreatIndicatorRow(text = step, isObserved = false)
                            }
                        }
                    }

                    // 8. Analysis limitations & 9. Sources/evidence (inside clean expandable section for non-technical simplicity)
                    LrExpandableSection(
                        title = "${strings.sectionLimitations} & ${strings.sectionEvidenceSources}",
                        subtitle = "Processing: ${result.processingMode.name.replace('_', ' ')}",
                        initiallyExpanded = false
                    ) {
                        result.limitations.forEach { limit ->
                            Text(
                                text = "• $limit",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.secondaryText
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                        }
                        if (result.evidenceSources.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Sources: ${result.evidenceSources.joinToString(", ")}",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.primaryText
                            )
                        }
                    }

                    if (result.technicalDetails.isNotBlank() || result.extractedArtifacts.isNotEmpty()) {
                        LrExpandableSection(
                            title = strings.technicalDetailsTitle,
                            subtitle = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.ENGLISH)
                                .format(Date(result.analysisTimestamp)),
                            initiallyExpanded = false
                        ) {
                            result.extractedArtifacts.forEach { art ->
                                Text(
                                    text = art,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.primaryText
                                )
                            }
                            if (result.technicalDetails.isNotBlank()) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = result.technicalDetails,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.secondaryText
                                )
                            }
                        }
                    }

                    // Action buttons
                    HorizontalDivider(thickness = 1.dp, color = colors.border)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        LrSecondaryButton(
                            text = if (result.isSaved) strings.actionSaved else strings.actionSaveResult,
                            icon = if (result.isSaved) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder,
                            onClick = { onToggleSave(result) },
                            testTag = "result_save_button"
                        )
                        LrSecondaryButton(
                            text = strings.actionShareSanitized,
                            icon = Icons.Outlined.Share,
                            onClick = {
                                ShareHelper.shareSanitizedText(
                                    context,
                                    "LR Safety Summary",
                                    sanitizedShareText
                                )
                            },
                            testTag = "result_share_button"
                        )
                        LrSecondaryButton(
                            text = strings.actionCopyGuidance,
                            icon = Icons.Outlined.ContentCopy,
                            onClick = {
                                val safeGuidance = com.example.core.security.SensitiveDataRedactor.redactForPolicy(
                                    input = result.recommendedActions.joinToString("\n"),
                                    policy = com.example.core.security.SanitizationPolicy.SHARING_AND_EXPORT,
                                    maskContactIdentifiers = true
                                ).sanitizedText
                                ShareHelper.copyToClipboard(
                                    context,
                                    "LR Guidance",
                                    safeGuidance
                                )
                                scope.launch {
                                    snackbarHostState.showSnackbar("Safety guidance copied")
                                }
                            },
                            testTag = "result_copy_button"
                        )
                        LrSecondaryButton(
                            text = strings.actionListenGuidance,
                            icon = Icons.Outlined.VolumeUp,
                            onClick = {
                                val spoken = buildString {
                                    append(assessmentLabel).append(". ")
                                    append(result.summary).append(" ")
                                    append(result.recommendedActions.joinToString(". "))
                                }
                                ttsHelper.speak(spoken, language)
                            },
                            testTag = "result_tts_button"
                        )
                        LrSecondaryButton(
                            text = strings.actionAskTrusted,
                            icon = Icons.Outlined.PeopleOutline,
                            onClick = {
                                val contactHint = trustedContacts.firstOrNull()?.let {
                                    "For ${it.name}: "
                                } ?: ""
                                ShareHelper.shareSanitizedText(
                                    context,
                                    "Can you check this with me?",
                                    "${contactHint}I checked this in LR and want a second opinion:\n\n$sanitizedShareText"
                                )
                            },
                            testTag = "result_trusted_contact_button"
                        )
                        LrSecondaryButton(
                            text = strings.actionReportActivity,
                            icon = Icons.Outlined.ReportProblem,
                            onClick = { onReportActivity(sanitizedShareText) },
                            testTag = "result_report_button"
                        )
                    }

                    LrPrimaryButton(
                        text = strings.actionAnalyzeAnother,
                        onClick = onAnalyzeAnother,
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "result_analyze_another_button"
                    )

                    Spacer(modifier = Modifier.height(16.dp))
                }

                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }
        }
    }
}
