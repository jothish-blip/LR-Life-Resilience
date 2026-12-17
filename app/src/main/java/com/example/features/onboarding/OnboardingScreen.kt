package com.example.features.onboarding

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
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.design.LrPrimaryButton
import com.example.core.design.LrSecondaryButton
import com.example.core.design.LrWordmark
import com.example.core.localization.AppLanguage
import com.example.core.localization.LocalizedStrings
import com.example.ui.theme.LocalLrColors
import com.example.ui.theme.ThemeMode

@Composable
fun OnboardingScreen(
    initialLanguage: AppLanguage,
    initialThemeMode: ThemeMode,
    onLanguagePreview: (AppLanguage) -> Unit,
    onThemePreview: (ThemeMode) -> Unit,
    onComplete: (AppLanguage, ThemeMode, Boolean) -> Unit
) {
    val colors = LocalLrColors.current
    var step by rememberSaveable { mutableIntStateOf(0) }
    var selectedLanguage by rememberSaveable { mutableStateOf(initialLanguage) }
    var selectedTheme by rememberSaveable { mutableStateOf(initialThemeMode) }
    var notificationsOptIn by rememberSaveable { mutableStateOf(false) }

    val strings = LocalizedStrings.get(selectedLanguage)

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
                .padding(horizontal = 24.dp, vertical = 20.dp)
        ) {
            // Step indicator
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                repeat(4) { index ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(3.dp)
                            .background(if (index <= step) colors.primaryText else colors.border)
                    )
                }
            }

            Spacer(modifier = Modifier.height(28.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
            ) {
                when (step) {
                    0 -> {
                        Spacer(modifier = Modifier.height(32.dp))
                        LrWordmark(large = true)
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = strings.onboarding1Title,
                            style = MaterialTheme.typography.headlineLarge,
                            color = colors.primaryText
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = strings.onboarding1Desc,
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.secondaryText
                        )
                        Spacer(modifier = Modifier.height(24.dp))
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = colors.secondaryBackground,
                            border = BorderStroke(1.dp, colors.border),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = strings.tagline,
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.primaryText,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }

                    1 -> {
                        Text(
                            text = strings.onboarding2Title,
                            style = MaterialTheme.typography.headlineMedium,
                            color = colors.primaryText
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                        strings.onboarding2Items.forEach { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Check,
                                    contentDescription = null,
                                    tint = colors.primaryText,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = item,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = colors.primaryText
                                )
                            }
                            HorizontalDivider(thickness = 1.dp, color = colors.border)
                        }
                    }

                    2 -> {
                        Text(
                            text = strings.onboarding3Title,
                            style = MaterialTheme.typography.headlineMedium,
                            color = colors.primaryText
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                        strings.onboarding3Items.forEach { item ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = colors.secondaryBackground,
                                border = BorderStroke(1.dp, colors.border),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp)
                            ) {
                                Text(
                                    text = item,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.primaryText,
                                    modifier = Modifier.padding(14.dp)
                                )
                            }
                        }
                    }

                    3 -> {
                        Text(
                            text = strings.onboarding4Title,
                            style = MaterialTheme.typography.headlineMedium,
                            color = colors.primaryText
                        )
                        Spacer(modifier = Modifier.height(20.dp))

                        Text(
                            text = strings.languageSection,
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.primaryText
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        AppLanguage.entries.forEach { lang ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clickable {
                                        selectedLanguage = lang
                                        onLanguagePreview(lang)
                                    }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = selectedLanguage == lang,
                                    onClick = {
                                        selectedLanguage = lang
                                        onLanguagePreview(lang)
                                    },
                                    colors = RadioButtonDefaults.colors(
                                        selectedColor = colors.primaryText,
                                        unselectedColor = colors.mutedText
                                    )
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "${lang.nativeName} (${lang.displayName})",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = colors.primaryText
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))
                        HorizontalDivider(thickness = 1.dp, color = colors.border)
                        Spacer(modifier = Modifier.height(16.dp))

                        Text(
                            text = strings.appearanceSection,
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.primaryText
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        listOf(
                            ThemeMode.SYSTEM to "System default",
                            ThemeMode.LIGHT to "Light",
                            ThemeMode.DARK to "Dark"
                        ).forEach { (mode, label) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clickable {
                                        selectedTheme = mode
                                        onThemePreview(mode)
                                    }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = selectedTheme == mode,
                                    onClick = {
                                        selectedTheme = mode
                                        onThemePreview(mode)
                                    },
                                    colors = RadioButtonDefaults.colors(
                                        selectedColor = colors.primaryText,
                                        unselectedColor = colors.mutedText
                                    )
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = colors.primaryText
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))
                        HorizontalDivider(thickness = 1.dp, color = colors.border)
                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 52.dp)
                                .clickable { notificationsOptIn = !notificationsOptIn },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = strings.notificationsSection,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.primaryText
                                )
                                Text(
                                    text = "Optional periodic safety reminders only.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.secondaryText
                                )
                            }
                            Switch(
                                checked = notificationsOptIn,
                                onCheckedChange = { notificationsOptIn = it },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = colors.primaryButtonText,
                                    checkedTrackColor = colors.primaryButton,
                                    uncheckedThumbColor = colors.primaryText,
                                    uncheckedTrackColor = colors.secondaryBackground
                                )
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (step > 0) {
                    LrSecondaryButton(
                        text = strings.backLabel,
                        onClick = { step-- },
                        modifier = Modifier.weight(1f),
                        testTag = "onboarding_back_button"
                    )
                }
                LrPrimaryButton(
                    text = when (step) {
                        0 -> strings.getStarted
                        3 -> strings.continueLabel
                        else -> strings.nextLabel
                    },
                    onClick = {
                        if (step < 3) {
                            step++
                        } else {
                            onComplete(selectedLanguage, selectedTheme, notificationsOptIn)
                        }
                    },
                    modifier = Modifier.weight(if (step > 0) 2f else 1f),
                    testTag = "onboarding_primary_button"
                )
            }
        }
    }
}
