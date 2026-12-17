package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.core.localization.AppLanguage
import com.example.core.localization.LocalizedStrings
import com.example.features.home.HomeScreen
import com.example.features.onboarding.OnboardingScreen
import com.example.ui.theme.LrTheme
import com.example.ui.theme.ThemeMode
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LrComposeUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `onboarding advances through all four steps and completes`() {
        var completed = false
        composeRule.setContent {
            LrTheme(themeMode = ThemeMode.LIGHT) {
                OnboardingScreen(
                    initialLanguage = AppLanguage.ENGLISH,
                    initialThemeMode = ThemeMode.LIGHT,
                    onLanguagePreview = {},
                    onThemePreview = {},
                    onComplete = { _, _, _ -> completed = true }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Life & Resilience").assertIsDisplayed()
        composeRule.onNodeWithTag("onboarding_primary_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("What LR helps you protect").assertIsDisplayed()
        composeRule.onNodeWithTag("onboarding_primary_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Privacy and trust").assertIsDisplayed()
        composeRule.onNodeWithTag("onboarding_primary_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Preferences").assertIsDisplayed()
        composeRule.onNodeWithTag("onboarding_primary_button").performClick()
        composeRule.waitForIdle()
        assertTrue(completed)
    }

    @Test
    fun `home screen renders all core tools and empty state in dark mode`() {
        val strings = LocalizedStrings.get(AppLanguage.ENGLISH)
        composeRule.setContent {
            LrTheme(themeMode = ThemeMode.DARK) {
                HomeScreen(
                    strings = strings,
                    recentActivity = emptyList(),
                    onCheckSomething = {},
                    onOpenTool = {},
                    onOpenActivity = {},
                    onOpenResult = {},
                    onOpenSafetyGuidance = {},
                    onOpenReportCybercrime = {},
                    onOpenEmergency = {},
                    onOpenSettings = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Check before you trust.").assertIsDisplayed()
        composeRule.onNodeWithTag("home_check_something_button").assertIsDisplayed()
        composeRule.onNodeWithTag("home_tool_message").assertIsDisplayed()
        composeRule.onNodeWithTag("home_tool_url").assertIsDisplayed()
    }
}
