package com.example.features.activity

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.common.ShareHelper
import com.example.core.design.LrConfirmDialog
import com.example.core.design.LrEmptyState
import com.example.core.design.LrRiskBadge
import com.example.core.design.LrSearchField
import com.example.core.design.LrSecondaryButton
import com.example.core.design.LrTopBar
import com.example.core.localization.LrStrings
import com.example.domain.model.AnalysisResult
import com.example.domain.model.AnalysisType
import com.example.domain.model.AssessmentLevel
import com.example.domain.model.SyncStatus
import com.example.ui.theme.LocalLrColors
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun ActivityScreen(
    strings: LrStrings,
    records: List<AnalysisResult>,
    historyEnabled: Boolean,
    onOpenResult: (AnalysisResult) -> Unit,
    onDeleteRecord: (String) -> Unit,
    onDeleteRecords: (List<String>) -> Unit,
    onClearAll: () -> Unit,
    onAnalyzeNow: () -> Unit,
    savedOnlyFilter: Boolean = false,
    hasMoreRecords: Boolean = false,
    isLoadingMore: Boolean = false,
    loadMoreError: String? = null,
    onToggleSavedOnly: (Boolean) -> Unit = {},
    onLoadMore: () -> Unit = {},
    onRetryLoadMore: () -> Unit = {},
    operationBanner: String? = null,
    onDismissOperationBanner: () -> Unit = {},
    maskContactIdentifiers: Boolean = true
) {
    val colors = LocalLrColors.current
    val context = LocalContext.current

    var searchQuery by rememberSaveable { mutableStateOf("") }
    var selectedTypeFilter by rememberSaveable { mutableStateOf("ALL") }
    var selectedAssessmentFilter by rememberSaveable { mutableStateOf("ALL") }
    var selectedDateFilter by rememberSaveable { mutableStateOf("ALL") } // ALL, 7D, 30D
    var selectionMode by rememberSaveable { mutableStateOf(false) }
    var selectedIds by rememberSaveable { mutableStateOf(listOf<String>()) }
    var showClearDialog by rememberSaveable { mutableStateOf(false) }

    val now = System.currentTimeMillis()
    val filtered = remember(records, searchQuery, selectedTypeFilter, selectedAssessmentFilter, selectedDateFilter) {
        records.filter { r ->
            val matchesQuery = searchQuery.isBlank() ||
                r.sanitizedTitle.contains(searchQuery, ignoreCase = true) ||
                r.summary.contains(searchQuery, ignoreCase = true) ||
                r.threatCategories.any { it.contains(searchQuery, ignoreCase = true) }
            val matchesType = selectedTypeFilter == "ALL" || r.contentType.name == selectedTypeFilter
            val matchesAssessment = selectedAssessmentFilter == "ALL" || r.assessment.name == selectedAssessmentFilter
            val matchesDate = when (selectedDateFilter) {
                "7D" -> r.analysisTimestamp >= now - 7L * 86_400_000L
                "30D" -> r.analysisTimestamp >= now - 30L * 86_400_000L
                else -> true
            }
            matchesQuery && matchesType && matchesAssessment && matchesDate
        }
    }

    val grouped = remember(filtered, strings) {
        val todayStart = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val yesterdayStart = todayStart - 86_400_000L

        val todayList = mutableListOf<AnalysisResult>()
        val yesterdayList = mutableListOf<AnalysisResult>()
        val earlierList = mutableListOf<AnalysisResult>()
        filtered.forEach { r ->
            when {
                r.analysisTimestamp >= todayStart -> todayList.add(r)
                r.analysisTimestamp >= yesterdayStart -> yesterdayList.add(r)
                else -> earlierList.add(r)
            }
        }
        buildList {
            if (todayList.isNotEmpty()) add(strings.todayLabel to todayList)
            if (yesterdayList.isNotEmpty()) add(strings.yesterdayLabel to yesterdayList)
            if (earlierList.isNotEmpty()) add(strings.earlierLabel to earlierList)
        }
    }

    if (showClearDialog) {
        LrConfirmDialog(
            title = "Clear all cloud analysis history?",
            message = "This permanently deletes all saved analysis records from your cloud account.",
            confirmText = "Clear all",
            dismissText = "Cancel",
            onConfirm = {
                showClearDialog = false
                selectionMode = false
                selectedIds = emptyList()
                onClearAll()
            },
            onDismiss = { showClearDialog = false }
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
                title = strings.activityTitle,
                actions = {
                    if (records.isNotEmpty()) {
                        IconButton(onClick = {
                            val exportText = filtered.joinToString("\n\n---\n\n") {
                                ShareHelper.formatSanitizedResultForShare(it, maskContactIdentifiers)
                            }
                            ShareHelper.shareSanitizedText(
                                context,
                                "LR Sanitized Activity Export",
                                exportText
                            )
                        }) {
                            Icon(
                                imageVector = Icons.Outlined.IosShare,
                                contentDescription = "Export sanitized history",
                                tint = colors.primaryText
                            )
                        }
                        if (selectionMode && selectedIds.isNotEmpty()) {
                            IconButton(onClick = {
                                onDeleteRecords(selectedIds)
                                selectedIds = emptyList()
                                selectionMode = false
                            }) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = "Delete selected",
                                    tint = colors.primaryText
                                )
                            }
                        }
                        IconButton(onClick = { showClearDialog = true }) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteSweep,
                                contentDescription = "Clear all history",
                                tint = colors.primaryText
                            )
                        }
                    }
                }
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    Column(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (!operationBanner.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = colors.secondaryBackground,
                                border = BorderStroke(1.dp, colors.primaryText),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onDismissOperationBanner() }
                                    .testTag("activity_operation_banner")
                            ) {
                                Text(
                                    text = "$operationBanner (Tap to dismiss)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.primaryText,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }

                        if (!historyEnabled) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = colors.secondaryBackground,
                                border = BorderStroke(1.dp, colors.border),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Analysis history saving is currently turned off in Settings.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.secondaryText,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }

                        LrSearchField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = strings.searchPlaceholder,
                            onClear = { searchQuery = "" }
                        )

                        // Filter chips
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            (listOf("ALL" to "All types") + AnalysisType.entries.map {
                                it.name to it.name.lowercase().replace('_', ' ').replaceFirstChar { c -> c.uppercase() }
                            }).forEach { (key, label) ->
                                val selected = selectedTypeFilter == key
                                FilterChip(
                                    selected = selected,
                                    onClick = { selectedTypeFilter = key },
                                    label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = colors.primaryButton,
                                        selectedLabelColor = colors.primaryButtonText,
                                        containerColor = colors.secondaryBackground,
                                        labelColor = colors.primaryText
                                    ),
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = savedOnlyFilter,
                                onClick = { onToggleSavedOnly(!savedOnlyFilter) },
                                label = { Text("Saved only", style = MaterialTheme.typography.labelSmall) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = colors.primaryButton,
                                    selectedLabelColor = colors.primaryButtonText,
                                    containerColor = colors.secondaryBackground,
                                    labelColor = colors.primaryText
                                ),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("activity_saved_only_chip")
                            )
                            listOf(
                                "ALL" to "All risk levels",
                                AssessmentLevel.HIGH_RISK.name to strings.assessmentHighRisk,
                                AssessmentLevel.POTENTIAL_RISK.name to strings.assessmentPotentialRisk,
                                AssessmentLevel.NO_OBVIOUS_RISK.name to strings.assessmentNoObviousRisk
                            ).forEach { (key, label) ->
                                val selected = selectedAssessmentFilter == key
                                FilterChip(
                                    selected = selected,
                                    onClick = { selectedAssessmentFilter = key },
                                    label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = colors.primaryButton,
                                        selectedLabelColor = colors.primaryButtonText,
                                        containerColor = colors.secondaryBackground,
                                        labelColor = colors.primaryText
                                    ),
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                )
                            }

                            listOf("ALL" to "Any date", "7D" to "7 days", "30D" to "30 days").forEach { (key, label) ->
                                val selected = selectedDateFilter == key
                                FilterChip(
                                    selected = selected,
                                    onClick = { selectedDateFilter = key },
                                    label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = colors.primaryButton,
                                        selectedLabelColor = colors.primaryButtonText,
                                        containerColor = colors.secondaryBackground,
                                        labelColor = colors.primaryText
                                    ),
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                )
                            }
                        }

                        if (records.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${filtered.size} record(s) (original sensitive data masked)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.mutedText
                                )
                                Text(
                                    text = if (selectionMode) "Done" else "Select",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.primaryText,
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .clickable {
                                            selectionMode = !selectionMode
                                            if (!selectionMode) selectedIds = emptyList()
                                        }
                                        .padding(horizontal = 8.dp, vertical = 12.dp)
                                )
                            }
                        }
                    }
                }

                if (grouped.isEmpty()) {
                    item {
                        Box(modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                            LrEmptyState(
                                icon = Icons.Outlined.History,
                                title = strings.noRecentActivityTitle,
                                description = strings.noRecentActivityDesc,
                                actionLabel = strings.checkSomething,
                                onAction = onAnalyzeNow
                            )
                        }
                    }
                } else {
                    grouped.forEach { (groupLabel, itemsList) ->
                        item(key = "header_$groupLabel") {
                            Text(
                                text = groupLabel,
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.primaryText,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                            )
                        }
                        items(itemsList, key = { it.analysisId }) { record ->
                            val isSelected = selectedIds.contains(record.analysisId)
                            ActivityItemCard(
                                record = record,
                                strings = strings,
                                selectionMode = selectionMode,
                                isSelected = isSelected,
                                onClick = {
                                    if (selectionMode) {
                                        selectedIds = if (isSelected) {
                                            selectedIds - record.analysisId
                                        } else {
                                            selectedIds + record.analysisId
                                        }
                                    } else {
                                        onOpenResult(record)
                                    }
                                },
                                onDelete = { onDeleteRecord(record.analysisId) }
                            )
                        }
                    }
                }

                if (hasMoreRecords || isLoadingMore || !loadMoreError.isNullOrBlank()) {
                    item(key = "activity_pagination_footer") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (!loadMoreError.isNullOrBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = colors.secondaryBackground,
                                    border = BorderStroke(1.dp, colors.border),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = loadMoreError,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.secondaryText,
                                        modifier = Modifier.padding(12.dp)
                                    )
                                }
                                LrSecondaryButton(
                                    text = "Retry loading older records",
                                    onClick = onRetryLoadMore,
                                    modifier = Modifier.fillMaxWidth(),
                                    testTag = "activity_retry_load_more_button"
                                )
                            } else if (isLoadingMore) {
                                Text(
                                    text = "Loading older records...",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.mutedText
                                )
                            } else if (hasMoreRecords) {
                                LrSecondaryButton(
                                    text = "Load older records",
                                    onClick = onLoadMore,
                                    modifier = Modifier.fillMaxWidth(),
                                    testTag = "activity_load_more_button"
                                )
                            }
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
private fun ActivityItemCard(
    record: AnalysisResult,
    strings: LrStrings,
    selectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = LocalLrColors.current
    val dateStr = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.ENGLISH)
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
        border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, if (isSelected) colors.primaryText else colors.border),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .clickable(onClick = onClick)
            .testTag("activity_item_${record.analysisId}")
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selectionMode) {
                Icon(
                    imageVector = if (isSelected) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                    contentDescription = if (isSelected) "Selected" else "Not selected",
                    tint = colors.primaryText
                )
                Spacer(modifier = Modifier.width(12.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = record.sanitizedTitle,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.primaryText,
                    maxLines = 1
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "${record.contentType.name.replace('_', ' ')} • ${record.processingMode.name.replace('_', ' ')}",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = dateStr,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.mutedText
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LrRiskBadge(assessment = record.assessment, label = badgeLabel)
                    if (record.syncStatus != SyncStatus.SYNCED) {
                        val syncText = when (record.syncStatus) {
                            SyncStatus.PENDING_SYNC -> "Pending sync"
                            SyncStatus.RETRY_REQUIRED -> "Retry required"
                            SyncStatus.LOCAL_ONLY -> "Local only"
                            SyncStatus.SYNCED -> "Synced"
                        }
                        Text(
                            text = syncText,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.mutedText
                        )
                    }
                }
            }
            if (!selectionMode) {
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = "Delete record",
                        tint = colors.mutedText
                    )
                }
            }
        }
    }
}
