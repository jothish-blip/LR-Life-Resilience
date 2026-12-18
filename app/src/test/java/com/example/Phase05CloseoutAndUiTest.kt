package com.example

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.core.authentication.AuthRepository
import com.example.core.authentication.AuthSessionState
import com.example.core.authentication.AuthUserSummary
import com.example.core.authentication.AuthVerificationPolicy
import com.example.core.design.LrNotificationsSheet
import com.example.core.firebase.FirebaseProvider
import com.example.core.localization.AppLanguage
import com.example.core.localization.LocalizedStrings
import com.example.data.model.CloudAnalysisRecord
import com.example.data.model.CloudNotificationRecord
import com.example.data.model.CloudSyncMetadataResolver
import com.example.data.model.CloudSyncStatusBanner
import com.example.data.model.CloudUserProfile
import com.example.domain.analysis.MessageAnalyzer
import com.example.features.authentication.AuthFlowRoot
import com.example.features.common.LrMainViewModel
import com.example.features.home.HomeScreen
import com.example.features.onboarding.PersonalizedOnboardingScreen
import com.example.features.profile.AccountSecurityScreen
import com.example.features.profile.ProfileScreen
import com.example.ui.theme.LrTheme
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.TimeoutException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class Phase05CloseoutAndUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `executeTerminateAndClear reports termination timeout, clearPersistence failure, and success accurately`() = runBlocking {
        // Success case
        val okRes = FirebaseProvider.executeTerminateAndClear(
            terminateBlock = {},
            clearBlock = {},
            timeoutMs = 500L
        )
        assertTrue(okRes.isSuccess)

        // Terminate timeout failure
        val termTimeout = FirebaseProvider.executeTerminateAndClear(
            terminateBlock = { delay(300L) },
            clearBlock = {},
            timeoutMs = 50L
        )
        assertTrue(termTimeout.isFailure)
        assertTrue(termTimeout.exceptionOrNull() is TimeoutException)

        // Clear persistence timeout failure
        val clearTimeout = FirebaseProvider.executeTerminateAndClear(
            terminateBlock = {},
            clearBlock = { delay(300L) },
            timeoutMs = 50L
        )
        assertTrue(clearTimeout.isFailure)
        assertTrue(clearTimeout.exceptionOrNull() is TimeoutException)

        // Clear persistence error failure
        val clearErr = FirebaseProvider.executeTerminateAndClear(
            terminateBlock = {},
            clearBlock = { throw IllegalStateException("Persistence store locked") },
            timeoutMs = 500L
        )
        assertTrue(clearErr.isFailure)
        assertEquals("Persistence store locked", clearErr.exceptionOrNull()?.message)

        // CancellationException must propagate rather than turning into Result.failure
        var cancellationPropagated = false
        try {
            FirebaseProvider.executeTerminateAndClear(
                terminateBlock = { throw CancellationException("cancelled") },
                clearBlock = {},
                timeoutMs = 500L
            )
        } catch (_: CancellationException) {
            cancellationPropagated = true
        }
        assertTrue(cancellationPropagated)
    }

    @Test
    fun `CloudSyncMetadataResolver distinguishes syncing, offline memory cache, and synced states accurately`() {
        assertEquals(
            CloudSyncStatusBanner.SYNCING,
            CloudSyncMetadataResolver.resolveSnapshotBanner(
                hasPendingWrites = true,
                isFromCache = false,
                isOnline = true
            )
        )
        assertEquals(
            CloudSyncStatusBanner.OFFLINE_MEMORY_ONLY,
            CloudSyncMetadataResolver.resolveSnapshotBanner(
                hasPendingWrites = true,
                isFromCache = false,
                isOnline = false
            )
        )
        assertEquals(
            CloudSyncStatusBanner.OFFLINE_MEMORY_ONLY,
            CloudSyncMetadataResolver.resolveSnapshotBanner(
                hasPendingWrites = false,
                isFromCache = true,
                isOnline = true
            )
        )
        assertEquals(
            CloudSyncStatusBanner.OFFLINE_MEMORY_ONLY,
            CloudSyncMetadataResolver.resolveSnapshotBanner(
                hasPendingWrites = false,
                isFromCache = true,
                isOnline = false
            )
        )
        assertEquals(
            CloudSyncStatusBanner.SYNCED,
            CloudSyncMetadataResolver.resolveSnapshotBanner(
                hasPendingWrites = false,
                isFromCache = false,
                isOnline = true
            )
        )
    }

    @Test
    fun `CloudAnalysisRecord toUpdateMap omits immutable timestamps while preserving validated fields`() {
        val sampleResult = MessageAnalyzer.analyze(
            rawMessage = "URGENT: Your KYC is blocked. Share OTP 998877 immediately.",
            isOffline = true
        ).copy(isSaved = true)

        val createMap = CloudAnalysisRecord.toCreateMap(sampleResult)
        val updateMap = CloudAnalysisRecord.toUpdateMap(sampleResult)

        assertTrue(createMap.containsKey("createdAt"))
        assertTrue(createMap.containsKey("analysisTimestamp"))
        assertFalse(updateMap.containsKey("createdAt"))
        assertFalse(updateMap.containsKey("analysisTimestamp"))
        assertTrue(updateMap.containsKey("updatedAt"))
        assertEquals(true, updateMap["saved"])
        assertEquals("MESSAGE", updateMap["contentType"])
        assertFalse(updateMap["summary"].toString().contains("998877"))
    }

    @Test
    fun `AuthVerificationPolicy enables temporary dev testing access for unverified password users without faking emailVerified`() {
        assertFalse(AuthVerificationPolicy.REQUIRE_EMAIL_VERIFICATION_FOR_ACCESS)

        val unverifiedPasswordUser = AuthUserSummary(
            uid = "uid-pass-1",
            email = "tester@example.com",
            emailVerified = false,
            linkedProviderIds = listOf("password")
        )
        assertFalse(AuthVerificationPolicy.shouldBlockUnverifiedPasswordUser(unverifiedPasswordUser))
        assertTrue(AuthVerificationPolicy.shouldAllowUnverifiedPasswordAccess(unverifiedPasswordUser))
        assertFalse(unverifiedPasswordUser.emailVerified)

        val verifiedPasswordUser = unverifiedPasswordUser.copy(emailVerified = true)
        assertFalse(AuthVerificationPolicy.shouldBlockUnverifiedPasswordUser(verifiedPasswordUser))
        assertFalse(AuthVerificationPolicy.shouldAllowUnverifiedPasswordAccess(verifiedPasswordUser))
    }

    @Test
    fun `LrMainViewModel exposes cloudNotifications and handles markRead or delete gracefully`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = LrMainViewModel(app)
        assertTrue(vm.cloudNotifications.value.isEmpty())
        vm.markNotificationRead("notif-missing")
        vm.deleteNotification("notif-missing")
    }

    @Test
    fun `AuthWelcome renders single compact language dropdown and switches EN to HI cleanly`() {
        var selectedLang = AppLanguage.ENGLISH
        composeRule.setContent {
            val langState = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(AppLanguage.ENGLISH) }
            val strings = LocalizedStrings.get(langState.value)
            LrTheme(themeMode = ThemeMode.LIGHT) {
                AuthFlowRoot(
                    strings = strings,
                    currentLanguage = langState.value,
                    sessionState = AuthSessionState.Unauthenticated(),
                    authError = null,
                    authInfoMessage = null,
                    requiresConsoleSetup = false,
                    onSelectLanguage = {
                        langState.value = it
                        selectedLang = it
                    },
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

        // Single compact dropdown replaces the 3 side-by-side EN/TE/HI boxes
        composeRule.onNodeWithTag("auth_language_dropdown").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("auth_language_option_hi").performClick()
        composeRule.waitForIdle()

        assertEquals(AppLanguage.HINDI, selectedLang)
        composeRule.onNodeWithText("LR में साइन इन करें").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [36], qualifiers = "w320dp-h640dp")
    fun `HomeScreen renders grouped tools and Notifications inbox sheet works on narrow 320dp viewport`() {
        val strings = LocalizedStrings.get(AppLanguage.ENGLISH)
        val profile = CloudUserProfile(
            uid = "uid-home-1",
            firstName = "Asha",
            lastName = "Rao",
            age = 28,
            ageEligible = true,
            stateOrRegion = "Telangana",
            profession = "Educator",
            onboardingCompleted = true
        )
        val sampleNotification = CloudNotificationRecord(
            id = "notif-1",
            title = "LR Account Configured",
            body = "Cloud profile and UID-isolated security sync are active.",
            category = "ACCOUNT",
            read = false
        )
        var markedId: String? = null
        var deletedId: String? = null

        composeRule.setContent {
            val showSheet = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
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
                    onOpenSettings = {},
                    unreadNotificationsCount = 1,
                    onOpenNotifications = { showSheet.value = true }
                )
                if (showSheet.value) {
                    LrNotificationsSheet(
                        title = strings.notificationsSection,
                        emptyTitle = strings.notificationsEmptyTitle,
                        emptyDescription = strings.notificationsEmptyDesc,
                        markReadLabel = strings.notificationsMarkRead,
                        deleteLabel = strings.notificationsDelete,
                        notifications = listOf(sampleNotification),
                        onMarkRead = { markedId = it },
                        onDelete = { deletedId = it },
                        onDismiss = { showSheet.value = false }
                    )
                }
            }
        }

        composeRule.onNodeWithTag("home_notifications_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("notifications_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("notification_mark_read_notif-1").performClick()
        assertEquals("notif-1", markedId)
        composeRule.onNodeWithTag("notification_delete_notif-1").performClick()
        assertEquals("notif-1", deletedId)
    }

    @Test
    fun `ProfileScreen and AccountSecurityScreen surface non-blocking email verification actions when unverified`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val strings = LocalizedStrings.get(AppLanguage.ENGLISH)
        val unverifiedUser = AuthUserSummary(
            uid = "uid-unverified-1",
            email = "unverified@example.com",
            emailVerified = false,
            linkedProviderIds = listOf("password")
        )
        val profile = CloudUserProfile(
            uid = "uid-unverified-1",
            firstName = "Asha",
            lastName = "Rao",
            age = 28,
            ageEligible = true,
            stateOrRegion = "Telangana",
            profession = "Educator",
            onboardingCompleted = true
        )
        var resendClicked = false
        var checkClicked = false

        composeRule.setContent {
            val showSecurity = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
            LrTheme(themeMode = ThemeMode.LIGHT) {
                if (!showSecurity.value) {
                    ProfileScreen(
                        strings = strings,
                        user = unverifiedUser,
                        profile = profile,
                        memoryAvatar = null,
                        syncBanner = CloudSyncStatusBanner.SYNCED,
                        saveNotice = null,
                        onClearSaveNotice = {},
                        onSaveProfile = { _, _, _, _, _, _, _, _, _ -> },
                        onRemoveAvatar = {},
                        onOpenAccountSecurity = { showSecurity.value = true },
                        onSignOut = {},
                        onOpenDeleteAccount = {},
                        onBack = {},
                        onResendVerificationEmail = { resendClicked = true },
                        onCheckEmailVerified = { checkClicked = true }
                    )
                } else {
                    AccountSecurityScreen(
                        strings = strings,
                        user = unverifiedUser,
                        authRepository = AuthRepository(context),
                        onRefreshUserSession = {},
                        onBack = {}
                    )
                }
            }
        }

        composeRule.onNodeWithTag("profile_verification_pending_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("profile_resend_verification_button").performClick()
        composeRule.onNodeWithTag("profile_check_verified_button").performClick()
        assertTrue(resendClicked)
        assertTrue(checkClicked)

        composeRule.onNodeWithTag("profile_language_dropdown").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("profile_security_row").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("security_verification_pending_card").assertIsDisplayed()
        composeRule.onNodeWithTag("security_resend_verification_button").assertIsDisplayed()
        composeRule.onNodeWithTag("security_check_verified_button").assertIsDisplayed()
    }

    @Test
    fun `Onboarding step 2 replaces language radio list with compact LrLanguageDropdown`() {
        composeRule.setContent {
            LrTheme(themeMode = ThemeMode.LIGHT) {
                PersonalizedOnboardingScreen(
                    user = AuthUserSummary(uid = "uid-onb-lang", email = "user@example.com"),
                    initialLanguage = AppLanguage.ENGLISH,
                    isSaving = false,
                    errorMessage = null,
                    onLanguagePreview = {},
                    onSignOut = {},
                    onComplete = {}
                )
            }
        }

        composeRule.onNodeWithTag("onboarding_first_name_input").performScrollTo().performTextInput("Asha")
        composeRule.onNodeWithTag("onboarding_last_name_input").performScrollTo().performTextInput("Rao")
        composeRule.onNodeWithTag("onboarding_age_input").performScrollTo().performTextInput("28")
        composeRule.onNodeWithTag("onboarding_primary_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("onboarding_language_dropdown").performScrollTo().assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("onboarding_language_option_te").performClick()
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("onboarding_language_option_te").fetchSemanticsNodes().size)
    }
}
