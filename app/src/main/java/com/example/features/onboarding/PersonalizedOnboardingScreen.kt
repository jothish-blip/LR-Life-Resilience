package com.example.features.onboarding

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.authentication.AuthUserSummary
import com.example.core.design.LrErrorState
import com.example.core.design.LrLoadingState
import com.example.core.design.LrPrimaryButton
import com.example.core.design.LrSecondaryButton
import com.example.core.design.LrTextInput
import com.example.core.localization.AppLanguage
import com.example.core.localization.LocalizedStrings
import com.example.data.remote.ProfilePhotoManager
import com.example.features.common.PersonalizedOnboardingDraft
import com.example.ui.theme.LocalLrColors
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PersonalizedOnboardingScreen(
    user: AuthUserSummary,
    initialLanguage: AppLanguage,
    photoManager: ProfilePhotoManager,
    isSaving: Boolean,
    errorMessage: String?,
    onLanguagePreview: (AppLanguage) -> Unit,
    onSignOut: () -> Unit,
    onComplete: (PersonalizedOnboardingDraft) -> Unit
) {
    val colors = LocalLrColors.current
    val scope = rememberCoroutineScope()

    val guessedFirst = user.displayName?.trim()?.substringBefore(' ')?.take(40).orEmpty()
    val guessedLast = user.displayName?.trim()?.substringAfter(' ', "")?.take(40).orEmpty()

    var step by rememberSaveable { mutableIntStateOf(0) } // 0..5 (6 steps)
    var firstName by rememberSaveable { mutableStateOf(guessedFirst) }
    var lastName by rememberSaveable { mutableStateOf(guessedLast) }
    var ageEligible by rememberSaveable { mutableStateOf(false) }
    var country by rememberSaveable { mutableStateOf("India") }
    var stateOrRegion by rememberSaveable { mutableStateOf("") }
    var cityOrTown by rememberSaveable { mutableStateOf("") }
    var selectedLanguage by rememberSaveable { mutableStateOf(initialLanguage) }
    var profession by rememberSaveable { mutableStateOf("") }
    var discoverySource by rememberSaveable { mutableStateOf("") }
    var privacyAcknowledged by rememberSaveable { mutableStateOf(false) }
    var aiConsentGranted by rememberSaveable { mutableStateOf(false) }
    var pendingPhotoBytes by remember { mutableStateOf<ByteArray?>(null) }
    var photoStatusError by rememberSaveable { mutableStateOf<String?>(null) }

    val strings = LocalizedStrings.get(selectedLanguage)

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                photoManager.decodeAndCompressFromUri(uri)
                    .onSuccess { bytes ->
                        pendingPhotoBytes = bytes
                        photoStatusError = null
                    }
                    .onFailure { err ->
                        photoStatusError = err.localizedMessage ?: "Unable to prepare selected photo."
                    }
            }
        }
    }

    if (step > 0 && !isSaving) {
        BackHandler { step-- }
    }

    val canAdvance = when (step) {
        0 -> firstName.trim().isNotEmpty() && lastName.trim().isNotEmpty() && ageEligible
        1 -> country.trim().isNotEmpty() && stateOrRegion.trim().isNotEmpty()
        2 -> profession.trim().isNotEmpty()
        3 -> true // Discovery source is optional
        4 -> privacyAcknowledged
        5 -> true
        else -> false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.primaryBackground)
            .safeDrawingPadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .padding(horizontal = 24.dp, vertical = 18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${strings.onboardingStepLabel} (${step + 1}/6)",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.secondaryText
                )
                TextButton(
                    onClick = onSignOut,
                    enabled = !isSaving,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(strings.logoutLabel, color = colors.secondaryText)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                repeat(6) { idx ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(3.dp)
                            .background(if (idx <= step) colors.primaryText else colors.border)
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            if (isSaving) {
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    LrLoadingState(message = "Creating your isolated LR cloud profile...")
                }
            } else {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (!errorMessage.isNullOrBlank()) {
                        LrErrorState(title = "Could not complete setup", message = errorMessage)
                    }

                    when (step) {
                        0 -> {
                            Text(
                                text = "Tell us who you are",
                                style = MaterialTheme.typography.headlineMedium,
                                color = colors.primaryText
                            )
                            Text(
                                text = "Used only to personalize your LR profile and safety experience.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.secondaryText
                            )

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                val previewBmp = remember(pendingPhotoBytes) {
                                    pendingPhotoBytes?.let { bytes ->
                                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                                    }
                                }
                                Surface(
                                    shape = CircleShape,
                                    color = colors.secondaryBackground,
                                    border = BorderStroke(1.dp, colors.border),
                                    modifier = Modifier.size(68.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        if (previewBmp != null) {
                                            Image(
                                                bitmap = previewBmp,
                                                contentDescription = "Selected profile photo",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .clip(CircleShape)
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Outlined.PersonOutline,
                                                contentDescription = null,
                                                tint = colors.primaryText,
                                                modifier = Modifier.size(28.dp)
                                            )
                                        }
                                    }
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    LrSecondaryButton(
                                        text = if (pendingPhotoBytes == null) "Add profile photo (optional)" else "Change photo",
                                        icon = Icons.Outlined.PhotoCamera,
                                        onClick = {
                                            photoPicker.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                            )
                                        },
                                        testTag = "onboarding_photo_picker_button"
                                    )
                                    if (pendingPhotoBytes != null) {
                                        TextButton(
                                            onClick = { pendingPhotoBytes = null },
                                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                                        ) {
                                            Text("Remove photo", color = colors.mutedText)
                                        }
                                    }
                                }
                            }
                            if (!photoStatusError.isNullOrBlank()) {
                                Text(photoStatusError!!, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                            }

                            LrTextInput(
                                value = firstName,
                                onValueChange = { firstName = it.take(80) },
                                label = "First name *",
                                testTag = "onboarding_first_name_input"
                            )
                            LrTextInput(
                                value = lastName,
                                onValueChange = { lastName = it.take(80) },
                                label = "Last name *",
                                testTag = "onboarding_last_name_input"
                            )

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 52.dp)
                                    .clickable { ageEligible = !ageEligible },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = ageEligible,
                                    onCheckedChange = { ageEligible = it },
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = colors.primaryButton,
                                        checkmarkColor = colors.primaryButtonText
                                    ),
                                    modifier = Modifier.testTag("onboarding_age_checkbox")
                                )
                                Text(
                                    text = "I confirm I am 18+ years old (or using LR under parent/guardian guidance) *",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.primaryText
                                )
                            }
                        }

                        1 -> {
                            Text(
                                text = "Region & Language",
                                style = MaterialTheme.typography.headlineMedium,
                                color = colors.primaryText
                            )
                            Text(
                                text = "Entered manually to tailor regional helpline guidance. LR never accesses GPS location.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.secondaryText
                            )
                            LrTextInput(
                                value = country,
                                onValueChange = { country = it.take(80) },
                                label = "Country *",
                                testTag = "onboarding_country_input"
                            )
                            LrTextInput(
                                value = stateOrRegion,
                                onValueChange = { stateOrRegion = it.take(80) },
                                label = "State / Region *",
                                placeholder = "e.g., Telangana, Maharashtra, Karnataka",
                                testTag = "onboarding_state_input"
                            )
                            LrTextInput(
                                value = cityOrTown,
                                onValueChange = { cityOrTown = it.take(80) },
                                label = "City / Town / Village (optional)",
                                testTag = "onboarding_city_input"
                            )

                            HorizontalDivider(thickness = 1.dp, color = colors.border)
                            Text(
                                text = strings.languageSection,
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.primaryText
                            )
                            AppLanguage.entries.forEach { lang ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 48.dp)
                                        .clickable {
                                            selectedLanguage = lang
                                            onLanguagePreview(lang)
                                        },
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RadioButton(
                                        selected = selectedLanguage == lang,
                                        onClick = {
                                            selectedLanguage = lang
                                            onLanguagePreview(lang)
                                        },
                                        colors = RadioButtonDefaults.colors(selectedColor = colors.primaryText)
                                    )
                                    Text("${lang.nativeName} (${lang.displayName})", color = colors.primaryText)
                                }
                            }
                        }

                        2 -> {
                            Text(
                                text = "What best describes your role?",
                                style = MaterialTheme.typography.headlineMedium,
                                color = colors.primaryText
                            )
                            Text(
                                text = "Helps tailor examples for work, student life, small business, or family digital safety.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.secondaryText
                            )
                            val presets = listOf(
                                "Student", "Salaried Professional", "Small Business / Merchant",
                                "Educator", "Homemaker", "Senior Citizen", "Healthcare / Public Service"
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                presets.forEach { role ->
                                    val selected = profession.equals(role, ignoreCase = true)
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = if (selected) colors.primaryButton else colors.secondaryBackground,
                                        border = BorderStroke(1.dp, if (selected) colors.primaryButton else colors.border),
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 48.dp)
                                            .clickable { profession = role }
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                        ) {
                                            Text(
                                                text = role,
                                                style = MaterialTheme.typography.labelLarge,
                                                color = if (selected) colors.primaryButtonText else colors.primaryText
                                            )
                                        }
                                    }
                                }
                            }
                            LrTextInput(
                                value = profession,
                                onValueChange = { profession = it.take(80) },
                                label = "Or enter custom profession *",
                                testTag = "onboarding_profession_input"
                            )
                        }

                        3 -> {
                            Text(
                                text = "How did you hear about LR?",
                                style = MaterialTheme.typography.headlineMedium,
                                color = colors.primaryText
                            )
                            Text(
                                text = "Optional — you can skip or pick an option below.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.secondaryText
                            )
                            val sources = listOf(
                                "Friend or Family",
                                "Cyber Awareness Program",
                                "College / Workplace",
                                "Search",
                                "Social Media",
                                "Other"
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                sources.forEach { src ->
                                    val selected = discoverySource == src
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = if (selected) colors.primaryButton else colors.secondaryBackground,
                                        border = BorderStroke(1.dp, if (selected) colors.primaryButton else colors.border),
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 48.dp)
                                            .clickable { discoverySource = if (selected) "" else src }
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                        ) {
                                            Text(
                                                text = src,
                                                style = MaterialTheme.typography.labelLarge,
                                                color = if (selected) colors.primaryButtonText else colors.primaryText
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        4 -> {
                            Text(
                                text = "Privacy, Security & AI Consent",
                                style = MaterialTheme.typography.headlineMedium,
                                color = colors.primaryText
                            )
                            listOf(
                                "Your profile, sanitized analyses, contacts, and settings are isolated strictly under your Firebase UID.",
                                "LR never stores passwords, OTPs, banking PINs, or CVVs in any database.",
                                "App caches exist only in volatile memory and clear immediately upon sign-out.",
                                "You can permanently delete your cloud data and account anytime from Settings."
                            ).forEach { note ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = colors.secondaryBackground,
                                    border = BorderStroke(1.dp, colors.border),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = note,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.primaryText,
                                        modifier = Modifier.padding(12.dp)
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 52.dp)
                                    .clickable { privacyAcknowledged = !privacyAcknowledged },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = privacyAcknowledged,
                                    onCheckedChange = { privacyAcknowledged = it },
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = colors.primaryButton,
                                        checkmarkColor = colors.primaryButtonText
                                    ),
                                    modifier = Modifier.testTag("onboarding_privacy_checkbox")
                                )
                                Text(
                                    text = "I acknowledge the privacy & cloud isolation disclosures *",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.primaryText
                                )
                            }

                            HorizontalDivider(thickness = 1.dp, color = colors.border)

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 56.dp)
                                    .clickable { aiConsentGranted = !aiConsentGranted },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Optional Gemini AI-assisted explanations",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = colors.primaryText
                                    )
                                    Text(
                                        text = "Separate consent: only masked, redacted text is sent when enabled. You can toggle anytime.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.secondaryText
                                    )
                                }
                                Switch(
                                    checked = aiConsentGranted,
                                    onCheckedChange = { aiConsentGranted = it },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = colors.primaryButtonText,
                                        checkedTrackColor = colors.primaryButton
                                    )
                                )
                            }
                        }

                        5 -> {
                            Text(
                                text = "Review your profile",
                                style = MaterialTheme.typography.headlineMedium,
                                color = colors.primaryText
                            )
                            Text(
                                text = "Tap Edit on any row to make changes before saving to your cloud account.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.secondaryText
                            )
                            ReviewRow("Identity", "$firstName $lastName", onEdit = { step = 0 })
                            ReviewRow("Location", listOf(cityOrTown, stateOrRegion, country).filter { it.isNotBlank() }.joinToString(", "), onEdit = { step = 1 })
                            ReviewRow("Language", "${selectedLanguage.nativeName} (${selectedLanguage.displayName})", onEdit = { step = 1 })
                            ReviewRow("Profession", profession, onEdit = { step = 2 })
                            ReviewRow("Discovery source", discoverySource.ifBlank { "Skipped" }, onEdit = { step = 3 })
                            ReviewRow("Optional AI consent", if (aiConsentGranted) "Granted" else "Local deterministic only", onEdit = { step = 4 })
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (step > 0) {
                    LrSecondaryButton(
                        text = strings.backLabel,
                        onClick = { step-- },
                        enabled = !isSaving,
                        modifier = Modifier.weight(1f),
                        testTag = "onboarding_back_button"
                    )
                }
                LrPrimaryButton(
                    text = when {
                        step == 3 && discoverySource.isBlank() -> "Skip"
                        step == 5 -> "Complete Setup & Save"
                        else -> strings.nextLabel
                    },
                    enabled = canAdvance && !isSaving,
                    onClick = {
                        if (step < 5) {
                            step++
                        } else {
                            onComplete(
                                PersonalizedOnboardingDraft(
                                    firstName = firstName,
                                    lastName = lastName,
                                    ageEligible = ageEligible,
                                    country = country,
                                    stateOrRegion = stateOrRegion,
                                    cityOrTown = cityOrTown,
                                    preferredLanguage = selectedLanguage,
                                    profession = profession,
                                    discoverySource = discoverySource,
                                    privacyAcknowledged = privacyAcknowledged,
                                    aiConsentGranted = aiConsentGranted,
                                    pendingPhotoBytes = pendingPhotoBytes
                                )
                            )
                        }
                    },
                    modifier = Modifier.weight(if (step > 0) 2f else 1f),
                    testTag = "onboarding_primary_button"
                )
            }
        }
    }
}

@Composable
private fun ReviewRow(
    label: String,
    value: String,
    onEdit: () -> Unit
) {
    val colors = LocalLrColors.current
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = colors.secondaryBackground,
        border = BorderStroke(1.dp, colors.border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = colors.mutedText)
                Text(value, style = MaterialTheme.typography.bodyLarge, color = colors.primaryText)
            }
            IconButton(onClick = onEdit) {
                Icon(Icons.Outlined.Edit, contentDescription = "Edit $label", tint = colors.primaryText)
            }
        }
    }
}
