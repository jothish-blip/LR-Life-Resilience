package com.example.features.applications

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.design.LrErrorState
import com.example.core.design.LrFileSelectorRow
import com.example.core.design.LrPrimaryButton
import com.example.core.design.LrSearchField
import com.example.core.design.LrTextInput
import com.example.core.design.LrTopBar
import com.example.domain.model.AnalysisResult
import com.example.domain.model.ApkInspectionMetadata
import com.example.ui.theme.LocalLrColors

@Composable
fun ApkInspectorScreen(
    installedApps: List<ApkInspectionMetadata>,
    apkError: String?,
    onLoadInstalledApps: () -> Unit,
    onInspectApkUri: (Uri, (AnalysisResult) -> Unit) -> Unit,
    onInspectMetadata: (ApkInspectionMetadata, (AnalysisResult) -> Unit) -> Unit,
    onInspectManualPackage: (String, (AnalysisResult) -> Unit) -> Unit,
    onClearApkError: () -> Unit,
    onNavigateToResult: (AnalysisResult) -> Unit,
    onBack: () -> Unit
) {
    val colors = LocalLrColors.current
    var manualPackage by remember { mutableStateOf("") }
    var filterQuery by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        onLoadInstalledApps()
    }

    val apkPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onInspectApkUri(uri) { result -> onNavigateToResult(result) }
        }
    }

    val filteredApps = installedApps.filter {
        filterQuery.isBlank() ||
            it.appName.contains(filterQuery, ignoreCase = true) ||
            it.packageName.contains(filterQuery, ignoreCase = true)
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
            LrTopBar(title = "Application and APK analysis", onBack = onBack)

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Column(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = colors.secondaryBackground,
                            border = BorderStroke(1.dp, colors.border),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "LR inspects APK metadata and permissions locally without installing, running, or uploading APK files.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.secondaryText,
                                modifier = Modifier.padding(12.dp)
                            )
                        }

                        LrFileSelectorRow(
                            title = "Select an APK file",
                            subtitle = "Inspect package name, SHA-256, and requested permissions",
                            icon = Icons.Outlined.UploadFile,
                            onClick = {
                                onClearApkError()
                                apkPickerLauncher.launch(arrayOf("application/vnd.android.package-archive", "*/*"))
                            },
                            testTag = "apk_select_file_button"
                        )

                        if (!apkError.isNullOrBlank()) {
                            LrErrorState(
                                title = "APK inspection failed",
                                message = apkError,
                                retryLabel = "Dismiss",
                                onRetry = onClearApkError
                            )
                        }

                        LrTextInput(
                            value = manualPackage,
                            onValueChange = { manualPackage = it },
                            label = "Or enter package name manually",
                            placeholder = "com.example.app",
                            singleLine = true,
                            testTag = "apk_manual_package_input"
                        )
                        LrPrimaryButton(
                            text = "Inspect package",
                            enabled = manualPackage.isNotBlank(),
                            onClick = {
                                onInspectManualPackage(manualPackage.trim()) { result ->
                                    onNavigateToResult(result)
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            testTag = "apk_manual_inspect_button"
                        )

                        HorizontalDivider(thickness = 1.dp, color = colors.border)
                        Text(
                            text = "Visible installed apps (${filteredApps.size})",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.primaryText
                        )
                        LrSearchField(
                            value = filterQuery,
                            onValueChange = { filterQuery = it },
                            placeholder = "Filter installed apps",
                            onClear = { filterQuery = "" }
                        )
                    }
                }

                items(filteredApps, key = { it.packageName }) { app ->
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 56.dp)
                                .clickable {
                                    onInspectMetadata(app) { result -> onNavigateToResult(result) }
                                }
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Android,
                                contentDescription = null,
                                tint = colors.primaryText
                            )
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = app.appName,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.primaryText
                                )
                                Text(
                                    text = "${app.packageName} • ${app.highRiskPermissions.size} sensitive permissions",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.secondaryText
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                contentDescription = null,
                                tint = colors.mutedText
                            )
                        }
                        HorizontalDivider(
                            thickness = 1.dp,
                            color = colors.border,
                            modifier = Modifier.padding(horizontal = 20.dp)
                        )
                    }
                }
            }
        }
    }
}
