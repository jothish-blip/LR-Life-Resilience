package com.example.features.analyze

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Feedback
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.PeopleOutline
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.ReportProblem
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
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
import com.example.core.security.SanitizationPolicy
import com.example.core.security.SensitiveDataRedactor
import com.example.domain.model.AnalysisResult
import com.example.domain.model.AnalysisType
import com.example.domain.model.AssessmentLevel
import com.example.domain.model.SyncStatus
import com.example.domain.model.TrustedContact
import com.example.ui.theme.LocalLrColors
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class SeverityVisualStyle(
    val bg: Color,
    val fg: Color,
    val border: Color,
    val headline: String,
    val subheadline: String
)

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
    cloudSaveError: String? = null,
    maskContactIdentifiers: Boolean = true,
    isAiEnhancementInProgress: Boolean = false,
    onRetryCloudSave: (String) -> Unit = {},
    onReanalyze: (AnalysisResult) -> Unit = {},
    onViewHistory: () -> Unit = {},
    onReturnHome: () -> Unit = {},
    onReportIncorrectAssessment: (AnalysisResult, String, (Result<String>) -> Unit) -> Unit = { _, _, _ -> }
) {
    val colors = LocalLrColors.current
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val ttsHelper = remember { LrTtsHelper(context) }

    var showFeedbackDialog by rememberSaveable { mutableStateOf(false) }
    var feedbackReason by remember(result.analysisId) { mutableStateOf("") }
    var isSubmittingFeedback by remember { mutableStateOf(false) }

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

    val severityStyle = when (result.assessment) {
        AssessmentLevel.HIGH_RISK -> SeverityVisualStyle(
            bg = colors.highRiskBg,
            fg = colors.highRiskFg,
            border = colors.highRiskBorder,
            headline = "High risk detected",
            subheadline = "Strong fraud or credential-theft indicators were found. Stop before tapping links or sending money."
        )
        AssessmentLevel.POTENTIAL_RISK -> SeverityVisualStyle(
            bg = colors.potentialRiskBg,
            fg = colors.potentialRiskFg,
            border = colors.potentialRiskBorder,
            headline = "Caution / suspicious cues",
            subheadline = "Suspicious patterns appeared. Independently confirm with the official sender before acting."
        )
        AssessmentLevel.NO_OBVIOUS_RISK -> SeverityVisualStyle(
            bg = colors.lowRiskBg,
            fg = colors.lowRiskFg,
            border = colors.lowRiskBorder,
            headline = "No significant risk indicators detected",
            subheadline = "No obvious scam markers stood out, though absence of warnings does not guarantee absolute safety."
        )
        AssessmentLevel.INSUFFICIENT_INFORMATION -> SeverityVisualStyle(
            bg = colors.unknownRiskBg,
            fg = colors.unknownRiskFg,
            border = colors.unknownRiskBorder,
            headline = "Insufficient information",
            subheadline = "Add more context or official sender details for a stronger safety check."
        )
        AssessmentLevel.ANALYSIS_UNAVAILABLE -> SeverityVisualStyle(
            bg = colors.unknownRiskBg,
            fg = colors.unknownRiskFg,
            border = colors.unknownRiskBorder,
            headline = "Incomplete analysis",
            subheadline = "Automated review could not finish cleanly. Treat unverified requests cautiously."
        )
    }

    val sanitizedShareText = remember(result, maskContactIdentifiers) {
        ShareHelper.formatSanitizedResultForShare(
            result = result,
            maskContactIdentifiers = maskContactIdentifiers
        )
    }

    val avoidItems = remember(result.contentType, result.assessment) {
        buildAvoidanceGuidance(result)
    }

    val syncLabel = when (result.syncStatus) {
        SyncStatus.SYNCED -> "Cloud synced"
        SyncStatus.PENDING_SYNC -> "Sync pending"
        SyncStatus.RETRY_REQUIRED -> "Retry required"
        SyncStatus.LOCAL_ONLY -> "Local only"
    }

    val needsCloudRetry = result.syncStatus == SyncStatus.RETRY_REQUIRED || !cloudSaveError.isNullOrBlank()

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
                        .imePadding()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // Live progressive AI refinement banner (non-blocking)
                    if (isAiEnhancementInProgress) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = colors.secondaryBackground,
                            border = BorderStroke(1.dp, colors.border),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("result_ai_refining_banner")
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Deterministic check complete — running deeper contextual review…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.primaryText
                                )
                                LinearProgressIndicator(
                                    color = colors.primaryText,
                                    trackColor = colors.border,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }

                    // External AI unavailability/fallback notice
                    if (!aiBanner.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = colors.secondaryBackground,
                            border = BorderStroke(1.dp, colors.border),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("result_ai_fallback_banner")
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.CloudOff,
                                    contentDescription = null,
                                    tint = colors.primaryText,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "External AI review unavailable ($aiBanner). Deterministic local safety findings are shown below.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.secondaryText
                                    )
                                }
                            }
                        }
                    }

                    // Cloud Save Error / Manual Retry Banner
                    if (needsCloudRetry) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = colors.potentialRiskBg,
                            border = BorderStroke(1.dp, colors.potentialRiskBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("result_cloud_save_error_banner")
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = cloudSaveError
                                        ?: "Cloud backup did not finish yet. Your result stays visible here while you reconnect.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.potentialRiskFg
                                )
                                LrSecondaryButton(
                                    text = "Retry cloud save",
                                    icon = Icons.Outlined.CloudUpload,
                                    onClick = { onRetryCloudSave(result.analysisId) },
                                    testTag = "result_retry_cloud_save_button"
                                )
                            }
                        }
                    }

                    // SECTION 1: Assessment Status & Risk Summary (Semantic Severity Hero Card)
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = severityStyle.bg,
                        border = BorderStroke(1.5.dp, severityStyle.border),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("result_severity_hero_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                LrRiskBadge(
                                    assessment = result.assessment,
                                    label = assessmentLabel,
                                    modifier = Modifier.testTag("result_assessment_badge")
                                )
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = colors.primaryBackground.copy(alpha = 0.85f),
                                    border = BorderStroke(1.dp, severityStyle.border.copy(alpha = 0.5f)),
                                    modifier = Modifier.testTag("result_sync_status_badge")
                                ) {
                                    Text(
                                        text = syncLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colors.primaryText,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }

                            Text(
                                text = severityStyle.headline,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = severityStyle.fg,
                                modifier = Modifier.semantics { heading() }
                            )

                            if (result.threatCategories.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    result.threatCategories.forEach { cat ->
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = colors.primaryBackground.copy(alpha = 0.85f),
                                            border = BorderStroke(1.dp, severityStyle.border.copy(alpha = 0.45f))
                                        ) {
                                            Text(
                                                text = cat,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = colors.primaryText,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            Text(
                                text = result.summary.ifBlank { severityStyle.subheadline },
                                style = MaterialTheme.typography.bodyLarge,
                                color = colors.primaryText,
                                modifier = Modifier.testTag("result_summary_text")
                            )
                        }
                    }

                    // SECTION 2: Immediate Priority Action (What you should do right now)
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.testTag("result_section_priority_action")
                    ) {
                        Text(
                            text = strings.sectionRecommendedActions,
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.primaryText,
                            modifier = Modifier.semantics { heading() }
                        )
                        if (result.recommendedActions.isNotEmpty()) {
                            LrRecommendedActionItem(
                                index = 1,
                                text = result.recommendedActions.first(),
                                highlighted = true,
                                modifier = Modifier.testTag("result_top_action")
                            )
                            result.recommendedActions.drop(1).forEachIndexed { idx, action ->
                                LrRecommendedActionItem(
                                    index = idx + 2,
                                    text = action,
                                    highlighted = false
                                )
                            }
                        } else {
                            LrRecommendedActionItem(
                                index = 1,
                                text = "Verify independently through the organization's official website or helpline before acting.",
                                highlighted = true,
                                modifier = Modifier.testTag("result_top_action")
                            )
                        }
                    }

                    // SECTION 3: What Should You Avoid?
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = colors.secondaryBackground,
                        border = BorderStroke(1.dp, colors.border),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("result_section_what_to_avoid")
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
                                    imageVector = Icons.Outlined.Block,
                                    contentDescription = null,
                                    tint = colors.primaryText,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "What you should avoid",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.primaryText,
                                    modifier = Modifier.semantics { heading() }
                                )
                            }
                            avoidItems.forEach { item ->
                                Text(
                                    text = "• $item",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.secondaryText
                                )
                            }
                        }
                    }

                    // SECTION 4: Evidence & Indicators (Grouped clearly)
                    HorizontalDivider(thickness = 1.dp, color = colors.border)
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.testTag("result_section_evidence")
                    ) {
                        Text(
                            text = strings.sectionWhatLrFound,
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.primaryText,
                            modifier = Modifier.semantics { heading() }
                        )

                        if (result.observedIndicators.isNotEmpty()) {
                            EvidenceGroupLabel(title = "Directly observed in submission")
                            result.observedIndicators.forEach { item ->
                                LrThreatIndicatorRow(text = item, isObserved = true)
                            }
                        }

                        if (result.inferredIndicators.isNotEmpty()) {
                            EvidenceGroupLabel(title = "Deterministic safety rule findings")
                            result.inferredIndicators.forEach { item ->
                                LrThreatIndicatorRow(text = item, isObserved = false)
                            }
                        }

                        if (result.aiAssistedInsights.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = colors.secondaryBackground,
                                border = BorderStroke(1.dp, colors.border),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("result_ai_insights_card")
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.AutoAwesome,
                                            contentDescription = null,
                                            tint = colors.primaryText,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = "AI-assisted interpretation (verify independently)",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = colors.primaryText
                                        )
                                    }
                                    result.aiAssistedInsights.forEach { insight ->
                                        Text(
                                            text = "• $insight",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.secondaryText
                                        )
                                    }
                                }
                            }
                        }

                        val allUncertainty = (result.unverifiedAssumptions + result.limitations).distinct()
                        if (allUncertainty.isNotEmpty()) {
                            EvidenceGroupLabel(title = "Unverified assumptions & uncertainty")
                            allUncertainty.forEach { limit ->
                                Text(
                                    text = "• $limit",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.mutedText
                                )
                            }
                        }
                    }

                    // SECTION 5: Why It Matters
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = colors.secondaryBackground,
                        border = BorderStroke(1.dp, colors.border),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("result_section_why_it_matters")
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = strings.sectionWhyItMatters,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.primaryText,
                                modifier = Modifier.semantics { heading() }
                            )
                            Text(
                                text = result.whyItMatters,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.secondaryText
                            )
                        }
                    }

                    // SECTION 6: Verification Steps
                    if (result.verificationSteps.isNotEmpty()) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.testTag("result_section_verification")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.VerifiedUser,
                                    contentDescription = null,
                                    tint = colors.primaryText,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = strings.sectionVerificationSteps,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.primaryText,
                                    modifier = Modifier.semantics { heading() }
                                )
                            }
                            result.verificationSteps.forEach { step ->
                                LrThreatIndicatorRow(text = step, isObserved = false)
                            }
                        }
                    }

                    // SECTION 7: Evidence Provenance & Technical Details (Expandable)
                    val formattedTime = remember(result.analysisTimestamp) {
                        SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.ENGLISH)
                            .format(Date(result.analysisTimestamp))
                    }
                    LrExpandableSection(
                        title = "Evidence provenance & technical details",
                        subtitle = "${result.processingMode.name.replace('_', ' ')} • $formattedTime",
                        initiallyExpanded = false,
                        modifier = Modifier.testTag("result_section_provenance")
                    ) {
                        if (result.evidenceSources.isNotEmpty()) {
                            Text(
                                text = "Sources: ${result.evidenceSources.joinToString(", ")}",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.primaryText
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                        result.stageTimings?.let { timings ->
                            Text(
                                text = "Stage timings: local rules ${timings.deterministicMs} ms • web cues ${timings.urlInspectionMs} ms • AI ${timings.aiMs} ms • total ${timings.totalMs} ms",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.secondaryText
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                        if (result.extractedArtifacts.isNotEmpty()) {
                            Text(
                                text = "Extracted sanitized artifacts:",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.primaryText
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            result.extractedArtifacts.forEach { art ->
                                Text(
                                    text = "• $art",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.primaryText
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                        if (result.technicalDetails.isNotBlank()) {
                            Text(
                                text = result.technicalDetails,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.secondaryText
                            )
                        }
                    }

                    // SECTION 8: Additional Actions
                    HorizontalDivider(thickness = 1.dp, color = colors.border)
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.testTag("result_section_actions")
                    ) {
                        Text(
                            text = "Actions & follow-up",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.primaryText,
                            modifier = Modifier.semantics { heading() }
                        )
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
                                text = "View full history",
                                icon = Icons.Outlined.History,
                                onClick = onViewHistory,
                                testTag = "result_view_history_button"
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
                                    val safeGuidance = SensitiveDataRedactor.redactForPolicy(
                                        input = result.recommendedActions.joinToString("\n"),
                                        policy = SanitizationPolicy.SHARING_AND_EXPORT,
                                        maskContactIdentifiers = maskContactIdentifiers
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
                                icon = Icons.AutoMirrored.Outlined.VolumeUp,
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
                                text = "Reanalyze",
                                icon = Icons.Outlined.Refresh,
                                onClick = { onReanalyze(result) },
                                testTag = "result_reanalyze_button"
                            )
                            LrSecondaryButton(
                                text = strings.actionReportActivity,
                                icon = Icons.Outlined.ReportProblem,
                                onClick = { onReportActivity(sanitizedShareText) },
                                testTag = "result_report_button"
                            )
                            LrSecondaryButton(
                                text = "Report incorrect assessment",
                                icon = Icons.Outlined.Feedback,
                                onClick = { showFeedbackDialog = !showFeedbackDialog },
                                testTag = "result_feedback_button"
                            )
                            LrSecondaryButton(
                                text = "Return home",
                                icon = Icons.Outlined.Home,
                                onClick = onReturnHome,
                                testTag = "result_return_home_button"
                            )
                        }

                        AnimatedVisibility(visible = showFeedbackDialog) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = colors.secondaryBackground,
                                border = BorderStroke(1.dp, colors.border),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("result_feedback_card")
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "Report incorrect assessment",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = colors.primaryText
                                    )
                                    Text(
                                        text = "Explain briefly what looks wrong. Sensitive tokens are automatically redacted before saving.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.secondaryText
                                    )
                                    OutlinedTextField(
                                        value = feedbackReason,
                                        onValueChange = { feedbackReason = it },
                                        label = { Text("What should be improved?") },
                                        placeholder = { Text("Optional context or reason") },
                                        minLines = 2,
                                        maxLines = 4,
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedBorderColor = colors.primaryText,
                                            unfocusedBorderColor = colors.border,
                                            focusedTextColor = colors.primaryText,
                                            unfocusedTextColor = colors.primaryText
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("result_feedback_reason_input")
                                    )
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        TextButton(
                                            enabled = !isSubmittingFeedback,
                                            onClick = { showFeedbackDialog = false },
                                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                        ) {
                                            Text("Cancel", color = colors.primaryText)
                                        }
                                        Spacer(modifier = Modifier.weight(1f))
                                        Button(
                                            enabled = !isSubmittingFeedback,
                                            onClick = {
                                                isSubmittingFeedback = true
                                                onReportIncorrectAssessment(result, feedbackReason) { feedbackRes ->
                                                    isSubmittingFeedback = false
                                                    showFeedbackDialog = false
                                                    feedbackReason = ""
                                                    scope.launch {
                                                        val msg = feedbackRes.fold(
                                                            onSuccess = { it },
                                                            onFailure = { err -> err.localizedMessage ?: "Could not submit feedback." }
                                                        )
                                                        snackbarHostState.showSnackbar(msg)
                                                    }
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = colors.primaryButton,
                                                contentColor = colors.primaryButtonText
                                            ),
                                            modifier = Modifier
                                                .defaultMinSize(minHeight = 48.dp)
                                                .testTag("result_feedback_submit_button")
                                        ) {
                                            Text("Submit feedback")
                                        }
                                    }
                                }
                            }
                        }

                        LrPrimaryButton(
                            text = strings.actionAnalyzeAnother,
                            onClick = onAnalyzeAnother,
                            modifier = Modifier.fillMaxWidth(),
                            testTag = "result_analyze_another_button"
                        )
                    }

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

@Composable
private fun EvidenceGroupLabel(title: String) {
    val colors = LocalLrColors.current
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = colors.secondaryText
    )
}

private fun buildAvoidanceGuidance(result: AnalysisResult): List<String> {
    val base = when (result.contentType) {
        AnalysisType.PAYMENT_UPI, AnalysisType.QR_CODE -> listOf(
            "Do not scan a QR code or enter your UPI PIN to receive money or a refund.",
            "Do not share OTPs, ATM PINs, or remote-support screen codes."
        )
        AnalysisType.APPLICATION_APK -> listOf(
            "Do not install APK files sent over WhatsApp, Telegram, or SMS links.",
            "Do not grant Accessibility, Device Admin, or SMS permissions to unverified apps."
        )
        AnalysisType.CALL_NUMBER -> listOf(
            "Do not stay on video calls claiming 'digital arrest' or pay to settle threats.",
            "Do not install screen-sharing apps requested by an unknown caller."
        )
        AnalysisType.SCREENSHOT -> listOf(
            "Do not reuse or share any passwords, API keys, or secrets visible in the screenshot.",
            "Do not trust QR codes or short links embedded inside screenshots without checking the real domain."
        )
        AnalysisType.IDENTITY_LOGIN -> listOf(
            "Do not share 6-digit account registration OTPs or two-step recovery codes.",
            "Do not approve unexpected login or linked-device prompts."
        )
        AnalysisType.URL, AnalysisType.EMAIL, AnalysisType.MESSAGE -> listOf(
            "Do not sign in, enter card details, or pay through links inside unverified messages.",
            "Do not reply or click 'unsubscribe' links on obvious phishing messages."
        )
    }
    val highRiskExtra = if (result.assessment == AssessmentLevel.HIGH_RISK) {
        listOf("If money, passwords, or OTPs were already shared, contact your bank and 1930 immediately.")
    } else {
        emptyList()
    }
    return (base + highRiskExtra).distinct()
}
