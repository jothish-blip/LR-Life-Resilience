package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.core.authentication.AuthRepository
import com.example.core.authentication.AuthSessionState
import com.example.core.authentication.AuthUserSummary
import com.example.core.localization.AppLanguage
import com.example.core.localization.LocalizedStrings
import com.example.data.model.CloudSyncStatusBanner
import com.example.data.model.CloudUserProfile
import com.example.data.remote.AvatarUploadState
import com.example.data.remote.ProfilePhotoManager
import com.example.features.account.AccountDeletionScreen
import com.example.features.authentication.AuthFlowRoot
import com.example.features.common.AccountDeletionStatus
import com.example.features.common.PersonalizedOnboardingDraft
import com.example.features.home.HomeScreen
import com.example.features.onboarding.PersonalizedOnboardingScreen
import com.example.features.profile.ProfileScreen
import com.example.ui.theme.LrTheme
import com.example.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class LrComposeUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `auth welcome screen shows all three sign in options and emergency helpline`() {
        val strings = LocalizedStrings.get(AppLanguage.ENGLISH)
        composeRule.setContent {
            LrTheme(themeMode = ThemeMode.LIGHT) {
                AuthFlowRoot(
                    strings = strings,
                    currentLanguage = AppLanguage.ENGLISH,
                    sessionState = AuthSessionState.Unauthenticated(),
                    authError = null,
                    authInfoMessage = null,
                    requiresConsoleSetup = false,
                    onSelectLanguage = {},
                    onClearMessages = {},
                    onGoogleSignIn = {},
                    onSendPhoneOtp = { _, _ -> },
                    onVerifyPhoneOtp = {},
                    onCancelPhoneVerification = {},
                    onEmailSignIn = { _, _ -> },
                    onEmailRegister = { _, _ -> },
                    onSendPasswordReset = {},
                    onResendEmailVerification = {},
                    onCheckEmailVerified = {},
                    onSignOut = {},
                    onOpenEmergencyHelpline = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("auth_google_signin_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_phone_signin_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_email_signin_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_emergency_button").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `personalized onboarding completes all six steps and produces draft`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val photoManager = ProfilePhotoManager(context)
        var capturedDraft: PersonalizedOnboardingDraft? = null

        composeRule.setContent {
            LrTheme(themeMode = ThemeMode.LIGHT) {
                PersonalizedOnboardingScreen(
                    user = AuthUserSummary(uid = "uid-test-1", email = "user@example.com"),
                    initialLanguage = AppLanguage.ENGLISH,
                    photoManager = photoManager,
                    isSaving = false,
                    errorMessage = null,
                    onLanguagePreview = {},
                    onSignOut = {},
                    onComplete = { capturedDraft = it }
                )
            }
        }

        // Step 1: Identity & age eligibility
        composeRule.onNodeWithTag("onboarding_primary_button").assertIsNotEnabled()
        composeRule.onNodeWithTag("onboarding_first_name_input").performScrollTo().performTextInput("Asha")
        composeRule.onNodeWithTag("onboarding_last_name_input").performScrollTo().performTextInput("Rao")
        composeRule.onNodeWithTag("onboarding_age_checkbox").performScrollTo().performClick()
        composeRule.onNodeWithTag("onboarding_primary_button").assertIsEnabled().performClick()

        // Step 2: Location & language
        composeRule.onNodeWithTag("onboarding_state_input").performScrollTo().performTextInput("Telangana")
        composeRule.onNodeWithTag("onboarding_primary_button").assertIsEnabled().performClick()

        // Step 3: Profession
        composeRule.onNodeWithTag("onboarding_profession_input").performScrollTo().performTextInput("Educator")
        composeRule.onNodeWithTag("onboarding_primary_button").assertIsEnabled().performClick()

        // Step 4: Discovery source (optional -> Skip)
        composeRule.onNodeWithTag("onboarding_primary_button").assertIsEnabled().performClick()

        // Step 5: Privacy acknowledgement
        composeRule.onNodeWithTag("onboarding_primary_button").assertIsNotEnabled()
        composeRule.onNodeWithTag("onboarding_privacy_checkbox").performScrollTo().performClick()
        composeRule.onNodeWithTag("onboarding_primary_button").assertIsEnabled().performClick()

        // Step 6: Review & complete
        composeRule.onNodeWithText("Review your profile").assertIsDisplayed()
        composeRule.onNodeWithTag("onboarding_primary_button").performClick()
        composeRule.waitForIdle()

        assertNotNull(capturedDraft)
        assertEquals("Asha", capturedDraft?.firstName)
        assertEquals("Telangana", capturedDraft?.stateOrRegion)
        assertEquals("Educator", capturedDraft?.profession)
    }

    @Test
    fun `home screen renders all core tools profile chip and sync indicator in dark mode`() {
        val strings = LocalizedStrings.get(AppLanguage.ENGLISH)
        val profile = CloudUserProfile(
            uid = "uid-1",
            firstName = "Asha",
            lastName = "Rao",
            stateOrRegion = "Telangana",
            profession = "Educator",
            onboardingCompleted = true
        )
        composeRule.setContent {
            LrTheme(themeMode = ThemeMode.DARK) {
                HomeScreen(
                    strings = strings,
                    recentActivity = emptyList(),
                    profile = profile,
                    syncBanner = CloudSyncStatusBanner.SYNCED,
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
        composeRule.onNodeWithTag("home_profile_shortcut").assertIsDisplayed()
        composeRule.onNodeWithTag("home_check_something_button").assertIsDisplayed()
        composeRule.onNodeWithTag("home_tool_message").assertIsDisplayed()
        composeRule.onNodeWithTag("home_tool_url").assertIsDisplayed()
    }

    @Test
    fun `profile screen and account deletion screen require DELETE keyword confirmation`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val strings = LocalizedStrings.get(AppLanguage.ENGLISH)
        val user = AuthUserSummary(uid = "uid-del-1", email = "user@example.com", linkedProviderIds = listOf("password"))
        val profile = CloudUserProfile(
            uid = "uid-del-1",
            firstName = "Asha",
            lastName = "Rao",
            stateOrRegion = "Telangana",
            profession = "Educator",
            onboardingCompleted = true
        )
        var executedDelete = false

        composeRule.setContent {
            val showDeleteState = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
            LrTheme(themeMode = ThemeMode.LIGHT) {
                if (!showDeleteState.value) {
                    ProfileScreen(
                        strings = strings,
                        user = user,
                        profile = profile,
                        memoryAvatar = null,
                        avatarUploadState = AvatarUploadState.Idle,
                        syncBanner = CloudSyncStatusBanner.SYNCED,
                        photoManager = ProfilePhotoManager(context),
                        saveNotice = null,
                        onClearSaveNotice = {},
                        onSaveProfile = { _, _, _, _, _, _, _, _ -> },
                        onUploadAvatarBytes = {},
                        onRemoveAvatar = {},
                        onOpenAccountSecurity = {},
                        onSignOut = {},
                        onOpenDeleteAccount = { showDeleteState.value = true },
                        onBack = {}
                    )
                } else {
                    AccountDeletionScreen(
                        strings = strings,
                        user = user,
                        authRepository = AuthRepository(context),
                        deletionStatus = AccountDeletionStatus.Idle,
                        onExecuteDelete = { executedDelete = true },
                        onResetStatus = {},
                        onBack = {}
                    )
                }
            }
        }
        composeRule.onNodeWithTag("profile_save_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("profile_delete_account_row").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("account_delete_execute_button").performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithTag("account_delete_confirm_input").performScrollTo().performTextInput("DELETE")
        composeRule.onNodeWithTag("account_delete_execute_button").performScrollTo().assertIsEnabled().performClick()
        assertEquals(true, executedDelete)
    }
}
