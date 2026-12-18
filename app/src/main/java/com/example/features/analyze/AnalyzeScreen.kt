package com.example.features.analyze

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.ImageSearch
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.core.common.ConnectivityHelper
import com.example.core.common.ShareHelper
import com.example.core.design.LrConfirmDialog
import com.example.core.design.LrErrorState
import com.example.core.design.LrFileSelectorRow
import com.example.core.design.LrLoadingState
import com.example.core.design.LrOfflineBanner
import com.example.core.design.LrPrimaryButton
import com.example.core.design.LrSecondaryButton
import com.example.core.design.LrTextInput
import com.example.core.design.LrTopBar
import com.example.core.drafts.AnalysisDraft
import com.example.core.localization.LrStrings
import com.example.core.security.SanitizationPolicy
import com.example.core.security.SensitiveDataRedactor
import com.example.data.local.UserPreferences
import com.example.domain.analysis.ContentTypeDetector
import com.example.domain.analysis.ImageExtractionResult
import com.example.domain.model.AnalysisResult
import com.example.domain.model.AnalysisType
import com.example.features.common.AnalysisUiState
import com.example.ui.theme.LocalLrColors
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AnalyzeScreen(
    strings: LrStrings,
    preferences: UserPreferences,
    analysisState: AnalysisUiState,
    ocrResult: ImageExtractionResult?,
    isOcrLoading: Boolean,
    initialType: AnalysisType?,
    initialText: String?,
    draftsByType: Map<AnalysisType, AnalysisDraft> = emptyMap(),
    draftStorageNotice: String? = null,
    onSaveDraft: (AnalysisType, String, String, String, String) -> Unit = { _, _, _, _, _ -> },
    onDiscardDraft: (AnalysisType) -> Unit = {},
    onDismissDraftNotice: () -> Unit = {},
    onSelectImageForOcr: (Uri) -> Unit,
    onClearOcr: () -> Unit,
    onOpenQrScanner: () -> Unit,
    onOpenApkInspector: () -> Unit,
    onRunAnalysis: (AnalysisType?, String, String, String, String, Boolean, (AnalysisResult) -> Unit) -> Unit,
    onCancelAnalysis: () -> Unit,
    onGrantAiConsent: (Boolean) -> Unit,
    onNavigateToResult: (AnalysisResult) -> Unit
) {
    val colors = LocalLrColors.current
    val context = LocalContext.current
    val isOffline = !ConnectivityHelper.isOnline(context)

    var selectedTypeName by rememberSaveable(initialType) {
        mutableStateOf(initialType?.name ?: "AUTO")
    }
    var primaryInput by remember(initialText) {
        mutableStateOf(initialText.orEmpty())
    }
    var secondaryInput by remember { mutableStateOf("") }
    var headersInput by remember { mutableStateOf("") }
    var reviewedOcrText by remember { mutableStateOf("") }
    var handledDraftSignature by rememberSaveable { mutableStateOf<String?>(null) }
    var validationError by remember { mutableStateOf<String?>(null) }
    var showAiConsentDialog by rememberSaveable { mutableStateOf(false) }
    var showSensitiveWarningDialog by rememberSaveable { mutableStateOf(false) }
    var detectedSensitiveLabels by remember { mutableStateOf<List<String>>(emptyList()) }
    var reviewableSanitizedPreview by remember { mutableStateOf("") }

    LaunchedEffect(ocrResult) {
        if (ocrResult != null && ocrResult.errorMessage == null) {
            reviewedOcrText = ocrResult.extractedText
            if (primaryInput.isBlank() && ocrResult.extractedText.isNotBlank()) {
                primaryInput = ocrResult.extractedText
            }
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            selectedTypeName = AnalysisType.SCREENSHOT.name
            onSelectImageForOcr(uri)
        }
    }

    val selectedType: AnalysisType? = if (selectedTypeName == "AUTO") null else {
        AnalysisType.entries.firstOrNull { it.name == selectedTypeName }
    }

    val effectiveDetectedType = selectedType ?: ContentTypeDetector.detect(primaryInput)
    val activeDraftType: AnalysisType = selectedType ?: effectiveDetectedType

    val candidateDraft = draftsByType[activeDraftType]?.takeIf { it.hasContent() }
    val draftSignature = candidateDraft?.let { "${activeDraftType.name}:${it.updatedAt}" }
    val draftDiffersFromCurrent = candidateDraft != null && (
        candidateDraft.primaryInput != primaryInput ||
            candidateDraft.secondaryInput != secondaryInput ||
            candidateDraft.headersInput != headersInput ||
            candidateDraft.reviewedOcrText != reviewedOcrText
        )
    val showDraftBanner = candidateDraft != null &&
        draftDiffersFromCurrent &&
        handledDraftSignature != draftSignature &&
        initialText.isNullOrBlank()

    // Debounced auto-save for unfinished inputs (never overwrites an un-dismissed existing draft while fields are blank)
    LaunchedEffect(activeDraftType, primaryInput, secondaryInput, headersInput, reviewedOcrText, showDraftBanner) {
        val hasTyped = primaryInput.isNotBlank() ||
            secondaryInput.isNotBlank() ||
            headersInput.isNotBlank() ||
            reviewedOcrText.isNotBlank()
        if (!hasTyped) return@LaunchedEffect
        if (showDraftBanner && primaryInput.isBlank() && reviewedOcrText.isBlank()) return@LaunchedEffect
        delay(350L)
        onSaveDraft(activeDraftType, primaryInput, secondaryInput, headersInput, reviewedOcrText)
    }

    // Immediate lifecycle flush on ON_STOP (backgrounding, process pause, screen disposal)
    val latestTypeState by rememberUpdatedState(activeDraftType)
    val latestPrimaryState by rememberUpdatedState(primaryInput)
    val latestSecondaryState by rememberUpdatedState(secondaryInput)
    val latestHeadersState by rememberUpdatedState(headersInput)
    val latestOcrState by rememberUpdatedState(reviewedOcrText)
    val latestShowBannerState by rememberUpdatedState(showDraftBanner)
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP || event == Lifecycle.Event.ON_PAUSE) {
                val hasTyped = latestPrimaryState.isNotBlank() ||
                    latestSecondaryState.isNotBlank() ||
                    latestHeadersState.isNotBlank() ||
                    latestOcrState.isNotBlank()
                if (hasTyped && !latestShowBannerState) {
                    onSaveDraft(
                        latestTypeState,
                        latestPrimaryState,
                        latestSecondaryState,
                        latestHeadersState,
                        latestOcrState
                    )
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            val hasTyped = latestPrimaryState.isNotBlank() ||
                latestSecondaryState.isNotBlank() ||
                latestHeadersState.isNotBlank() ||
                latestOcrState.isNotBlank()
            if (hasTyped && !latestShowBannerState) {
                onSaveDraft(
                    latestTypeState,
                    latestPrimaryState,
                    latestSecondaryState,
                    latestHeadersState,
                    latestOcrState
                )
            }
        }
    }

    fun executeAnalysisNow(forceLocalOnly: Boolean = false) {
        onRunAnalysis(
            selectedType,
            primaryInput,
            secondaryInput,
            headersInput,
            reviewedOcrText,
            forceLocalOnly
        ) { result ->
            onNavigateToResult(result)
        }
    }

    fun handleSubmitClick() {
        validationError = null
        if (primaryInput.isBlank() && reviewedOcrText.isBlank()) {
            validationError = "Please paste, type, or extract content before running an analysis."
            return
        }
        val combinedRaw = listOf(primaryInput, secondaryInput, reviewedOcrText, headersInput)
            .filter { it.isNotBlank() }
            .joinToString("\n")
        val aiPreview = SensitiveDataRedactor.redactForPolicy(
            input = combinedRaw,
            policy = SanitizationPolicy.EXTERNAL_AI,
            maskContactIdentifiers = true
        )
        val willUseExternalAi = !preferences.localOnlyProcessing &&
            preferences.aiAssistedAnalysis &&
            preferences.externalAiConsentGranted &&
            !isOffline

        if (aiPreview.hadSensitiveData && willUseExternalAi) {
            detectedSensitiveLabels = aiPreview.detectedTypes
            reviewableSanitizedPreview = aiPreview.sanitizedText.take(600)
            showSensitiveWarningDialog = true
            return
        }
        executeAnalysisNow(forceLocalOnly = false)
    }

    if (showSensitiveWarningDialog) {
        AlertDialog(
            onDismissRequest = { showSensitiveWarningDialog = false },
            containerColor = colors.elevatedSurface,
            titleContentColor = colors.primaryText,
            textContentColor = colors.secondaryText,
            shape = RoundedCornerShape(10.dp),
            title = { Text("Review sanitized AI submission", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Detected: ${detectedSensitiveLabels.joinToString(", ")}. Choose to send the masked preview below for AI-assisted safety review, or keep this check strictly on device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText
                    )
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = colors.secondaryBackground,
                        border = BorderStroke(1.dp, colors.border),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 180.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .verticalScroll(rememberScrollState())
                                .padding(10.dp)
                        ) {
                            Text(
                                text = reviewableSanitizedPreview.ifBlank { "[Empty after masking]" },
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.primaryText
                            )
                        }
                    }
                    LrSecondaryButton(
                        text = "Analyze locally only",
                        onClick = {
                            showSensitiveWarningDialog = false
                            executeAnalysisNow(forceLocalOnly = true)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "sensitive_dialog_local_only_button"
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSensitiveWarningDialog = false
                        executeAnalysisNow(forceLocalOnly = false)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primaryButton,
                        contentColor = colors.primaryButtonText
                    ),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("sensitive_dialog_send_masked_button")
                ) {
                    Text("Send masked text", style = MaterialTheme.typography.labelLarge)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showSensitiveWarningDialog = false },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text("Cancel", style = MaterialTheme.typography.labelLarge, color = colors.primaryText)
                }
            }
        )
    }

    if (showAiConsentDialog) {
        LrConfirmDialog(
            title = "External AI analysis consent",
            message = "If you enable AI-assisted review, sanitized text (with OTPs, PINs, passwords, tokens, API keys, Aadhaar, card numbers, emails, UPI IDs, and phone numbers masked) is sent securely to our external AI safety service. You can switch back to Local-only anytime in Settings.",
            confirmText = "Enable AI assistance",
            dismissText = "Keep local only",
            onConfirm = {
                showAiConsentDialog = false
                onGrantAiConsent(true)
            },
            onDismiss = {
                showAiConsentDialog = false
                onGrantAiConsent(false)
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
            LrTopBar(title = strings.analyzeScreenTitle)

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (isOffline) {
                    LrOfflineBanner(text = strings.offlineNotice)
                }

                if (!draftStorageNotice.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = colors.secondaryBackground,
                        border = BorderStroke(1.dp, colors.potentialRiskBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("draft_storage_notice_banner")
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = draftStorageNotice,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.primaryText,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = onDismissDraftNotice,
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Text("OK", color = colors.primaryText)
                            }
                        }
                    }
                }

                if (showDraftBanner && candidateDraft != null) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = colors.secondaryBackground,
                        border = BorderStroke(1.dp, colors.primaryText),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("draft_recovery_banner")
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Saved encrypted draft (${activeDraftType.name.replace('_', ' ')})",
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.primaryText
                            )
                            Text(
                                text = candidateDraft.redactedPreview(),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.secondaryText
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Button(
                                    onClick = {
                                        primaryInput = candidateDraft.primaryInput
                                        secondaryInput = candidateDraft.secondaryInput
                                        headersInput = candidateDraft.headersInput
                                        reviewedOcrText = candidateDraft.reviewedOcrText
                                        handledDraftSignature = draftSignature
                                        validationError = null
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = colors.primaryButton,
                                        contentColor = colors.primaryButtonText
                                    ),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("draft_resume_button")
                                ) {
                                    Text("Resume", style = MaterialTheme.typography.labelLarge)
                                }
                                LrSecondaryButton(
                                    text = "Replace",
                                    onClick = {
                                        if (primaryInput.isNotBlank() || secondaryInput.isNotBlank() ||
                                            headersInput.isNotBlank() || reviewedOcrText.isNotBlank()
                                        ) {
                                            onSaveDraft(
                                                activeDraftType,
                                                primaryInput,
                                                secondaryInput,
                                                headersInput,
                                                reviewedOcrText
                                            )
                                        } else {
                                            onDiscardDraft(activeDraftType)
                                        }
                                        handledDraftSignature = draftSignature
                                    },
                                    testTag = "draft_replace_button"
                                )
                                LrSecondaryButton(
                                    text = "Discard",
                                    onClick = {
                                        onDiscardDraft(activeDraftType)
                                        handledDraftSignature = draftSignature
                                    },
                                    testTag = "draft_discard_button"
                                )
                            }
                        }
                    }
                }

                // Content type filter row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val options = listOf(
                        "AUTO" to "Auto-detect",
                        AnalysisType.MESSAGE.name to "Message",
                        AnalysisType.URL.name to "Link",
                        AnalysisType.CALL_NUMBER.name to "Call",
                        AnalysisType.PAYMENT_UPI.name to "UPI / Pay",
                        AnalysisType.EMAIL.name to "Email",
                        AnalysisType.SCREENSHOT.name to "Screenshot",
                        AnalysisType.IDENTITY_LOGIN.name to "Login alert"
                    )
                    options.forEach { (key, label) ->
                        val selected = selectedTypeName == key
                        FilterChip(
                            selected = selected,
                            onClick = {
                                val currentHasContent = primaryInput.isNotBlank() ||
                                    secondaryInput.isNotBlank() ||
                                    headersInput.isNotBlank() ||
                                    reviewedOcrText.isNotBlank()
                                if (currentHasContent && !showDraftBanner) {
                                    onSaveDraft(
                                        activeDraftType,
                                        primaryInput,
                                        secondaryInput,
                                        headersInput,
                                        reviewedOcrText
                                    )
                                }
                                selectedTypeName = key
                                val targetType = AnalysisType.entries.firstOrNull { it.name == key }
                                if (targetType != null && targetType != activeDraftType) {
                                    val targetDraft = draftsByType[targetType]?.takeIf { it.hasContent() }
                                    if (targetDraft != null) {
                                        primaryInput = targetDraft.primaryInput
                                        secondaryInput = targetDraft.secondaryInput
                                        headersInput = targetDraft.headersInput
                                        reviewedOcrText = targetDraft.reviewedOcrText
                                        handledDraftSignature = "${targetType.name}:${targetDraft.updatedAt}"
                                    } else {
                                        primaryInput = ""
                                        secondaryInput = ""
                                        headersInput = ""
                                        reviewedOcrText = ""
                                        handledDraftSignature = null
                                    }
                                }
                            },
                            label = {
                                Text(label, style = MaterialTheme.typography.labelMedium)
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = colors.primaryButton,
                                selectedLabelColor = colors.primaryButtonText,
                                containerColor = colors.secondaryBackground,
                                labelColor = colors.primaryText
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selected,
                                borderColor = colors.border,
                                selectedBorderColor = colors.primaryButton
                            ),
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LrSecondaryButton(
                        text = "Scan QR",
                        icon = Icons.Outlined.QrCodeScanner,
                        onClick = onOpenQrScanner,
                        modifier = Modifier.weight(1f),
                        testTag = "analyze_open_qr_button"
                    )
                    LrSecondaryButton(
                        text = "Inspect APK",
                        icon = Icons.Outlined.Android,
                        onClick = onOpenApkInspector,
                        modifier = Modifier.weight(1f),
                        testTag = "analyze_open_apk_button"
                    )
                }

                LrFileSelectorRow(
                    title = "Select screenshot or QR image",
                    subtitle = "Uses Android Photo Picker (no storage permission needed)",
                    icon = Icons.Outlined.ImageSearch,
                    onClick = {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    testTag = "analyze_pick_image_button"
                )

                if (effectiveDetectedType == AnalysisType.PAYMENT_UPI) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = colors.secondaryBackground,
                        border = BorderStroke(1.5.dp, colors.primaryText),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text = "Sending vs Receiving Money",
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.primaryText
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "You NEVER enter your UPI PIN or scan a QR code to receive money or a refund. Entering a PIN always sends money out.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.secondaryText
                            )
                        }
                    }
                }

                when (selectedType) {
                    AnalysisType.CALL_NUMBER -> {
                        LrTextInput(
                            value = primaryInput,
                            onValueChange = { primaryInput = it },
                            label = "Phone number",
                            placeholder = "+91 98XXXXXXXX or 1800...",
                            singleLine = true,
                            testTag = "analyze_phone_input"
                        )
                        LrTextInput(
                            value = secondaryInput,
                            onValueChange = { secondaryInput = it },
                            label = "What did the caller say? (or call transcript)",
                            placeholder = "Example: Claimed to be from bank KYC or police...",
                            singleLine = false,
                            minLines = 3,
                            testTag = "analyze_call_context_input"
                        )
                    }

                    AnalysisType.EMAIL -> {
                        LrTextInput(
                            value = primaryInput,
                            onValueChange = { primaryInput = it },
                            label = "Sender address",
                            placeholder = "Example: Support <alert@example.com>",
                            singleLine = true,
                            testTag = "analyze_email_sender_input"
                        )
                        LrTextInput(
                            value = secondaryInput,
                            onValueChange = { secondaryInput = it },
                            label = "Email subject",
                            placeholder = "Urgent account notice",
                            singleLine = true,
                            testTag = "analyze_email_subject_input"
                        )
                        LrTextInput(
                            value = reviewedOcrText,
                            onValueChange = { reviewedOcrText = it },
                            label = "Email body",
                            placeholder = "Paste email message text...",
                            singleLine = false,
                            minLines = 4,
                            testTag = "analyze_email_body_input"
                        )
                        LrTextInput(
                            value = headersInput,
                            onValueChange = { headersInput = it },
                            label = "Email headers (optional — SPF / DKIM / DMARC / Reply-To)",
                            placeholder = "Paste Authentication-Results or Reply-To headers if available",
                            singleLine = false,
                            minLines = 2,
                            testTag = "analyze_email_headers_input"
                        )
                    }

                    AnalysisType.PAYMENT_UPI -> {
                        LrTextInput(
                            value = primaryInput,
                            onValueChange = { primaryInput = it },
                            label = "UPI ID or upi://pay link",
                            placeholder = "example@okbank or upi://pay?pa=...",
                            singleLine = false,
                            minLines = 2,
                            testTag = "analyze_upi_input"
                        )
                        LrTextInput(
                            value = secondaryInput,
                            onValueChange = { secondaryInput = it },
                            label = "Payment context / collect description",
                            placeholder = "Example: Buyer asked me to scan QR to receive refund",
                            singleLine = false,
                            minLines = 2,
                            testTag = "analyze_upi_context_input"
                        )
                    }

                    else -> {
                        LrTextInput(
                            value = primaryInput,
                            onValueChange = { primaryInput = it },
                            label = when (selectedType) {
                                AnalysisType.URL -> "Website link (URL)"
                                AnalysisType.IDENTITY_LOGIN -> "Login or account alert text"
                                AnalysisType.SCREENSHOT -> "Extracted or pasted screenshot text"
                                else -> "Suspicious message, link, number, or UPI request"
                            },
                            placeholder = "Paste or type here to check before you trust...",
                            singleLine = false,
                            minLines = 4,
                            supportingText = if (selectedType == null && primaryInput.isNotBlank()) {
                                "Detected type: ${effectiveDetectedType.name.replace('_', ' ')}"
                            } else null,
                            testTag = "analyze_primary_input"
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LrSecondaryButton(
                        text = strings.pasteButton,
                        icon = Icons.Outlined.ContentPaste,
                        onClick = {
                            val clip = ShareHelper.readClipboardOnUserAction(context)
                            if (!clip.isNullOrBlank()) {
                                primaryInput = clip
                                validationError = null
                            } else {
                                validationError = "Clipboard is empty."
                            }
                        },
                        modifier = Modifier.weight(1f),
                        testTag = "analyze_paste_button"
                    )
                    LrSecondaryButton(
                        text = strings.clearButton,
                        onClick = {
                            primaryInput = ""
                            secondaryInput = ""
                            headersInput = ""
                            reviewedOcrText = ""
                            validationError = null
                            onClearOcr()
                            onDiscardDraft(activeDraftType)
                        },
                        modifier = Modifier.weight(1f),
                        testTag = "analyze_clear_button"
                    )
                }

                if (isOcrLoading) {
                    LrLoadingState(message = "Reading text and QR codes on-device…")
                } else if (ocrResult != null) {
                    if (ocrResult.errorMessage != null) {
                        LrErrorState(
                            title = "Could not inspect image",
                            message = ocrResult.errorMessage
                        )
                    } else {
                        if (ocrResult.containsExposedSecret) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = colors.potentialRiskBg,
                                border = BorderStroke(1.dp, colors.potentialRiskBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("analyze_ocr_secret_warning")
                            ) {
                                Text(
                                    text = "Exposed secret or credential pattern detected (${ocrResult.exposedSecretTypes.joinToString(", ")}). Masked automatically in extracted preview.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.potentialRiskFg,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                        ocrResult.previewBitmap?.let { bmp ->
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "Selected screenshot preview",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(160.dp)
                            )
                        }
                        if (ocrResult.qrPayloads.isNotEmpty()) {
                            val safeQr = SensitiveDataRedactor.redactForPolicy(
                                input = ocrResult.qrPayloads.first(),
                                policy = SanitizationPolicy.LOCAL_PERSISTENCE
                            ).sanitizedText
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = colors.secondaryBackground,
                                border = BorderStroke(1.dp, colors.border),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(
                                        text = "QR code found inside screenshot:",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = colors.primaryText
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = safeQr,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.secondaryText
                                    )
                                }
                            }
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = colors.secondaryBackground,
                    border = BorderStroke(1.dp, colors.border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = null,
                            tint = colors.primaryText
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = when {
                                    preferences.localOnlyProcessing -> "Local-only mode active."
                                    preferences.aiAssistedAnalysis && preferences.externalAiConsentGranted ->
                                        "Hybrid mode: Local checks + external AI-assisted safety review (masked before sending)."
                                    else -> "Running local safety checks. Optional external AI explanation requires consent."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.secondaryText
                            )
                            if (!preferences.localOnlyProcessing && (!preferences.aiAssistedAnalysis || !preferences.externalAiConsentGranted)) {
                                Spacer(modifier = Modifier.height(6.dp))
                                LrSecondaryButton(
                                    text = "Enable AI assistance",
                                    onClick = { showAiConsentDialog = true }
                                )
                            }
                        }
                    }
                }

                Text(
                    text = strings.reviewBeforeAnalyze,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.mutedText
                )

                if (validationError != null) {
                    LrErrorState(
                        title = "Input needed",
                        message = validationError.orEmpty()
                    )
                }

                when (analysisState) {
                    is AnalysisUiState.Loading -> {
                        LrLoadingState(
                            message = "Analyzing safely…",
                            onCancel = onCancelAnalysis
                        )
                    }
                    is AnalysisUiState.Error -> {
                        LrErrorState(
                            title = "Analysis failed",
                            message = analysisState.message,
                            retryLabel = "Retry",
                            onRetry = { handleSubmitClick() }
                        )
                    }
                    else -> {
                        LrPrimaryButton(
                            text = strings.analyzeButton,
                            onClick = { handleSubmitClick() },
                            modifier = Modifier.fillMaxWidth(),
                            testTag = "analyze_submit_button"
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}
