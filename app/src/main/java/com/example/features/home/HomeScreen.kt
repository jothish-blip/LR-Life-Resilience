package com.example.features.home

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.CurrencyRupee
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.ImageSearch
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Message
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.ReportProblem
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.design.LrEmptyState
import com.example.core.design.LrPrimaryButton
import com.example.core.design.LrRiskBadge
import com.example.core.design.LrSectionHeader
import com.example.core.design.LrToolListItem
import com.example.core.design.LrWordmark
import com.example.core.localization.LrStrings
import com.example.data.model.CloudSyncStatusBanner
import com.example.data.model.CloudUserProfile
import com.example.domain.model.AnalysisResult
import com.example.domain.model.AnalysisType
import com.example.domain.model.AssessmentLevel
import com.example.features.profile.CloudSyncStatusChip
import com.example.features.profile.ProfileAvatarCircle
import com.example.ui.theme.LocalLrColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HomeScreen(
    strings: LrStrings,
    recentActivity: List<AnalysisResult>,
    profile: CloudUserProfile? = null,
    memoryAvatar: ImageBitmap? = null,
    syncBanner: CloudSyncStatusBanner = CloudSyncStatusBanner.SYNCED,
    onOpenProfile: () -> Unit = {},
    onCheckSomething: () -> Unit,
    onOpenTool: (AnalysisType) -> Unit,
    onOpenActivity: () -> Unit,
    onOpenResult: (AnalysisResult) -> Unit,
    onOpenSafetyGuidance: () -> Unit,
    onOpenReportCybercrime: () -> Unit,
    onOpenEmergency: () -> Unit,
    onOpenSettings: () -> Unit,
    unreadNotificationsCount: Int = 0,
    onOpenNotifications: () -> Unit = {}
) {
    val colors = LocalLrColors.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.primaryBackground),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
        ) {
            // Header
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        LrWordmark(
                            subtitle = profile?.firstName?.takeIf { it.isNotBlank() }?.let { "Welcome, $it" }
                                ?: strings.appFullName
                        )
                        if (profile != null) {
                            CloudSyncStatusChip(syncBanner = syncBanner)
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        IconButton(
                            onClick = onOpenNotifications,
                            modifier = Modifier.testTag("home_notifications_button")
                        ) {
                            BadgedBox(
                                badge = {
                                    if (unreadNotificationsCount > 0) {
                                        Badge(
                                            containerColor = colors.primaryButton,
                                            contentColor = colors.primaryButtonText
                                        ) {
                                            Text(
                                                text = if (unreadNotificationsCount > 9) "9+" else unreadNotificationsCount.toString(),
                                                style = MaterialTheme.typography.labelSmall
                                            )
                                        }
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Notifications,
                                    contentDescription = strings.notificationsSection,
                                    tint = colors.primaryText
                                )
                            }
                        }
                        if (profile != null) {
                            Box(
                                modifier = Modifier
                                    .clickable(role = Role.Button, onClick = onOpenProfile)
                                    .semantics { contentDescription = strings.profileTitle }
                                    .testTag("home_profile_shortcut")
                            ) {
                                ProfileAvatarCircle(
                                    memoryAvatar = memoryAvatar,
                                    initials = profile.initials,
                                    sizeDp = 48
                                )
                            }
                        }
                        IconButton(
                            onClick = onOpenSettings,
                            modifier = Modifier.testTag("home_settings_shortcut")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Settings,
                                contentDescription = strings.settingsTitle,
                                tint = colors.primaryText
                            )
                        }
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = colors.border)
            }

            // Primary introduction
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 20.dp)
                ) {
                    Text(
                        text = strings.homeIntroTitle,
                        style = MaterialTheme.typography.headlineLarge,
                        color = colors.primaryText
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = strings.homeIntroDesc,
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.secondaryText
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    LrPrimaryButton(
                        text = strings.checkSomething,
                        onClick = onCheckSomething,
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "home_check_something_button"
                    )
                }
                HorizontalDivider(thickness = 1.dp, color = colors.border)
            }

            // Security tools vertical list
            item {
                Spacer(modifier = Modifier.height(12.dp))
                LrSectionHeader(title = strings.securityToolsTitle)
            }

            item {
                val toolGroups = listOf(
                    strings.toolsGroupMessagesAndCalls to listOf(
                        Triple(AnalysisType.MESSAGE, Icons.Outlined.Message, strings.toolMessageTitle to strings.toolMessageDesc),
                        Triple(AnalysisType.URL, Icons.Outlined.Link, strings.toolLinkTitle to strings.toolLinkDesc),
                        Triple(AnalysisType.CALL_NUMBER, Icons.Outlined.Call, strings.toolCallTitle to strings.toolCallDesc),
                        Triple(AnalysisType.EMAIL, Icons.Outlined.Email, strings.toolEmailTitle to strings.toolEmailDesc)
                    ),
                    strings.toolsGroupPaymentsAndMedia to listOf(
                        Triple(AnalysisType.PAYMENT_UPI, Icons.Outlined.CurrencyRupee, strings.toolPaymentTitle to strings.toolPaymentDesc),
                        Triple(AnalysisType.QR_CODE, Icons.Outlined.QrCodeScanner, strings.toolQrTitle to strings.toolQrDesc),
                        Triple(AnalysisType.SCREENSHOT, Icons.Outlined.ImageSearch, strings.toolScreenshotTitle to strings.toolScreenshotDesc)
                    ),
                    strings.toolsGroupAppsAndIdentity to listOf(
                        Triple(AnalysisType.APPLICATION_APK, Icons.Outlined.Android, strings.toolApkTitle to strings.toolApkDesc),
                        Triple(AnalysisType.IDENTITY_LOGIN, Icons.Outlined.Shield, strings.toolIdentityTitle to strings.toolIdentityDesc)
                    )
                )
                Column {
                    toolGroups.forEachIndexed { groupIdx, (groupTitle, tools) ->
                        Text(
                            text = groupTitle,
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.mutedText,
                            modifier = Modifier.padding(
                                start = 20.dp,
                                end = 20.dp,
                                top = if (groupIdx == 0) 4.dp else 12.dp,
                                bottom = 4.dp
                            )
                        )
                        tools.forEachIndexed { idx, (type, icon, labelPair) ->
                            LrToolListItem(
                                icon = icon,
                                title = labelPair.first,
                                description = labelPair.second,
                                onClick = { onOpenTool(type) },
                                showDivider = idx < tools.lastIndex || groupIdx < toolGroups.lastIndex,
                                testTag = "home_tool_${type.name.lowercase()}"
                            )
                        }
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = colors.border)
            }

            // Recent activity section
            item {
                Spacer(modifier = Modifier.height(12.dp))
                LrSectionHeader(
                    title = strings.recentActivityTitle,
                    actionLabel = if (recentActivity.isNotEmpty()) strings.viewAll else null,
                    onAction = onOpenActivity
                )
            }

            if (recentActivity.isEmpty()) {
                item {
                    Box(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                        LrEmptyState(
                            icon = Icons.Outlined.History,
                            title = strings.noRecentActivityTitle,
                            description = strings.noRecentActivityDesc,
                            actionLabel = strings.checkSomething,
                            onAction = onCheckSomething
                        )
                    }
                }
            } else {
                items(recentActivity.take(3), key = { it.analysisId }) { record ->
                    RecentActivityRow(
                        record = record,
                        strings = strings,
                        onClick = { onOpenResult(record) }
                    )
                }
            }

            // Additional sections
            item {
                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(thickness = 1.dp, color = colors.border)
                Spacer(modifier = Modifier.height(12.dp))
                LrToolListItem(
                    icon = Icons.Outlined.Security,
                    title = strings.safetyGuidanceTitle,
                    description = "Personal safety checklists and Indian scam awareness guides.",
                    onClick = onOpenSafetyGuidance,
                    testTag = "home_safety_guidance"
                )
                LrToolListItem(
                    icon = Icons.Outlined.ReportProblem,
                    title = strings.reportCybercrimeTitle,
                    description = "Helpline 1930, cybercrime.gov.in, Sanchar Saathi & Chakshu.",
                    onClick = onOpenReportCybercrime,
                    testTag = "home_report_cybercrime"
                )
                LrToolListItem(
                    icon = Icons.Outlined.HealthAndSafety,
                    title = strings.emergencyAssistanceTitle,
                    description = "Immediate steps if you shared an OTP or sent money to a scammer.",
                    onClick = onOpenEmergency,
                    showDivider = false,
                    testTag = "home_emergency_assistance"
                )
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun RecentActivityRow(
    record: AnalysisResult,
    strings: LrStrings,
    onClick: () -> Unit
) {
    val colors = LocalLrColors.current
    val dateStr = SimpleDateFormat("dd MMM, hh:mm a", Locale.ENGLISH)
        .format(Date(record.analysisTimestamp))
    val badgeLabel = when (record.assessment) {
        AssessmentLevel.HIGH_RISK -> strings.assessmentHighRisk
        AssessmentLevel.POTENTIAL_RISK -> strings.assessmentPotentialRisk
        AssessmentLevel.NO_OBVIOUS_RISK -> strings.assessmentNoObviousRisk
        AssessmentLevel.INSUFFICIENT_INFORMATION -> strings.assessmentInsufficientInfo
        AssessmentLevel.ANALYSIS_UNAVAILABLE -> strings.assessmentUnavailable
    }

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = colors.primaryBackground,
        border = BorderStroke(1.dp, colors.border),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 4.dp)
            .defaultMinSize(minHeight = 56.dp)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = record.sanitizedTitle,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.primaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${record.contentType.name.replace('_', ' ')} • $dateStr",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.mutedText
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            LrRiskBadge(assessment = record.assessment, label = badgeLabel)
        }
    }
}
